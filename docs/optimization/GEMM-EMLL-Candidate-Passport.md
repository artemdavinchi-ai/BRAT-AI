# GEMM candidate passport — EMLL

**Date:** 2026-12-26  
**Workstream:** MATH-10 / GEMM — first active technology after the Gate-Up stage  
**Status:** first guarded source integration added on `experiment/gemm-emll-arm64-inference-2026-12-26`; Android build, runtime activation, numerical correctness and device performance remain unverified.

## 1. Primary source

- Project: [EMLL — Edge Machine Learning Library](https://github.com/netease-youdao/EMLL)
- Original usage documentation: [Usage_EN.md at v1.0](https://github.com/netease-youdao/EMLL/blob/v1.0/doc/Usage_EN.md)
- License: Apache-2.0.
- The project is archived (reported archive date: 2026-02-12); v1.0 dates to 2021-06-08. Treat maintenance and compatibility risk as material.

EMLL is the concrete GEMM candidate to evaluate first. Selecting it for a benchmark does not imply that it should be linked into the app.

## 2. Relevant capabilities and limitations

- C API / static-library integration model.
- ARMv8-A / AArch64 Linux and Android build path.
- FP32 SGEMM plus FP16 and int8 paths.
- Android NDK / CMake support and an upstream GEMM test program.
- NEON/AArch64 assembly, blocked kernels and skinny-matrix paths.
- The documented SGEMM computes C = A × B + beta × C. Its output C is column-major.
- The upstream implementation includes OpenMP when the toolchain/configuration enables it; otherwise its build can select a serial-only path. BRAT currently uses GGML_OPENMP=OFF, so the first EMLL benchmark must explicitly prove which EMLL threading mode was compiled. Do not introduce nested thread pools.

Compatibility caution: upstream dispatch includes older ARM core families / general A7x handling, but no demonstrated Dimensity 8400 / Cortex-A725-specific tuning. The project is old and archived. No performance claim for the target POCO X7 Pro is justified before device measurements.

## 3. BRAT integration constraints

BRAT's pinned runtime is:
- qwentts.cpp: `f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`
- GGML submodule: `9b044a1dabb929ba14444fab3fdff5ddebe067ee9`
- `GGML_CPU=ON`, `GGML_OPENMP=OFF`, `GGML_CPU_KLEIDIAI=ON`.

The GGML CPU `ggml_compute_forward_mul_mat` path is the relevant general operator location. Existing `simd-gemm.h` calls in `ggml/src/ggml-cpu/ops.cpp` are used by particular tiled attention computations; they are not proof that EMLL is already a general MUL_MAT backend and must not be conflated with this workstream.

Qwen graph source contains large projection MUL_MAT operations in Talker and Code Predictor, including QKV, O, Gate/Up, Down, and codec/LM heads. Attention score/context operations are a separate workload class. The exact runtime tensor types and shapes must be inventoried before choosing a benchmark target.

## 4. Critical dtype gate

The installed model is Qwen3-TTS 0.6B CustomVoice Q4_K_M. EMLL's FP32/FP16/int8 interfaces are not a direct implementation of GGML Q4_K/Q5_K/Q6_K block-quantized GEMM.

The pinned loader preserves GGUF tensor types when creating GGML tensors; do not assume hot projection weights are converted globally to F32. Therefore:

1. First collect a runtime inventory of the actual Talker and Code Predictor projection tensor types, dimensions, and call counts.
2. If a hot projection is F16/F32, benchmark EMLL only for that compatible dtype and shape.
3. If hot weights are Q4_K/Q5_K/Q6_K, do not insert per-call dequantization. A one-time dequantized shadow copy is only a separate hypothesis, requiring memory/load-cost accounting, numerical/voice equivalence and end-to-end amortization.
4. Do not treat EMLL int8 as a drop-in replacement for Q4_K_M. Quantization/conversion is a distinct precision experiment with its own quality gate.

## 5. GGML ↔ EMLL layout mapping — direct mapping implemented, validation pending

The first adapter uses the native GGML tensor layout directly; it does not physically transpose either input.

For a contiguous GGML `ggml_mul_mat(src0, src1)`:
- `src0` has logical tensor dimensions `[K, M]`; its memory order is `k + m*K`, which is row-major storage for matrix A[M,K].
- `src1` has logical tensor dimensions `[K, N]`; its memory order is `k + n*K`, which is column-major storage for matrix B[K,N].
- `dst` has dimensions `[M, N]` and memory order `m + n*M`, which is column-major output C[M,N].

The adapter therefore calls:

```c
sgemm(1, 0, src0, src1, dst, M, N, K, 0.0f, num_threads);
```

Here `a_rowmajor=1`, `b_rowmajor=0`; EMLL's fixed column-major C layout matches GGML's contiguous destination byte order. No physical transpose, scratch transpose or extra matrix copy is performed by this adapter.

The implementation is guarded to contiguous F32×F32 tensors with matching output dimensions and valid batch broadcasting. Other types/layouts fall through to stock GGML. The source-level mapping is mathematically consistent with the GGML dimension convention, but it is **not accepted as correct until numerical/layout tests and on-device synthesis confirm it**.

The current implementation partitions output columns across the existing GGML worker pool. Each worker calls EMLL with `num_threads=1`; this avoids a nested thread pool while retaining the app's normal worker count. EMLL's SGEMM scratch buffers are thread-local (`__thread`), so worker calls have independent packing storage.

Before enabling the route, a one-time 2×2×3 numerical self-test uses row-major A, column-major B and column-major C; expected output is `[58, 139, 64, 154]`. A failed self-test marks the EMLL route unavailable and leaves the original GGML implementation active. This self-test and worker split still require a successful Android build and device validation.


## 6. Required isolated benchmark sequence

1. **Recover exact runtime inventory:** log actual tensor type, dimensions/strides, operation count and relevant batch/sequence dimensions for Talker and Code Predictor. Keep the existing clean F32 + FULL/SUMMARY journal foundation; do not add an ARM runtime switch or alter the playback threshold.
2. **Build EMLL standalone for Android arm64:** record NDK/CMake/compiler flags, ABI, enabled kernels, and whether the result is serial-only or OpenMP. Confirm no nested threading.
3. **Correctness first:** compare EMLL against a trusted GGML/reference implementation for representative supported shapes, layouts, strides, tails and beta modes. Verify output layout and tolerances.
4. **Microbenchmark second:** compare identical inputs, dtype, shape, warmup and thread count; record latency distribution and kernel route. Include conversion/copy overhead if any.
5. **Device integration only if justified:** one compatible operator/dtype path, separate branch, single change. Keep a safe fallback to stock GGML.
6. **End-to-end A/B:** at least 10 valid alternating runs per side, fixed model/speaker/text/seed/settings, 4 threads, FULL/SUMMARY policy held constant, same thermal/charging/cooler conditions. Record native/app RTF, TTFA, first chunk, stage timings, PCM length/integrity, voice quality, crashes and fallback.
7. Only call it an improvement if the end-to-end gain is repeatable and does not regress voice, streaming or stability.

## 7. Decision

**A narrow source integration is now present on the dedicated experiment branch.** EMLL is statically linked and the pinned GGML CPU MUL_MAT path can route eligible contiguous F32×F32 operations to EMLL SGEMM. The runtime marker is `[BRAT_EMLL_GEMM]`. This does not yet replace quantized Q4_K/Q5_K/Q6_K projection operations, and it is not a performance result. Build, OpenMP/serial mode, actual runtime hits, numerical equivalence, PCM integrity and POCO X7 Pro A/B remain mandatory gates.

The next separate workstream remains MUL_MAT / GGML MatMul, and it starts only after the GEMM candidate has been independently evaluated. KleidiAI and ARM DotProd/SDOT remain later in the approved order.
