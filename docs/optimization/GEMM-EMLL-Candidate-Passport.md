# GEMM candidate passport — EMLL

**Date:** 2026-12-26  
**Workstream:** MATH-10 / GEMM — first active technology after the Gate-Up stage  
**Status:** candidate selected for isolated benchmark preparation; NOT approved for BRAT integration and NOT performance-proven.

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

## 5. Output-layout bridge hypothesis — not yet validated

EMLL returns column-major output, while GGML's conventional contiguous M×N result is row-major with the first dimension contiguous.

Potential no-physical-transpose mapping:
- Use the identity C^T = B^T × A^T as an address/layout interpretation.
- Pass GGML src1 as EMLL A' = B^T and GGML src0 as EMLL B' = A^T.
- Swap logical M and N and describe the input layouts as column-major so the EMLL column-major result may share the same linear byte order as the GGML row-major M×N result.

This is only a layout-mapping hypothesis. It is not extra mathematical work and it is not yet a proven zero-copy adapter. Validate it against a GGML reference using non-square and square matrices, varied M/N/K, tails, beta=0 and beta=1, nontrivial strides, and batch/broadcast cases where relevant. Check numerical tolerances and memory layout directly. Do not claim zero overhead until verified.

## 6. Required isolated benchmark sequence

1. **Recover exact runtime inventory:** log actual tensor type, dimensions/strides, operation count and relevant batch/sequence dimensions for Talker and Code Predictor. Keep the existing clean F32 + FULL/SUMMARY journal foundation; do not add an ARM runtime switch or alter the playback threshold.
2. **Build EMLL standalone for Android arm64:** record NDK/CMake/compiler flags, ABI, enabled kernels, and whether the result is serial-only or OpenMP. Confirm no nested threading.
3. **Correctness first:** compare EMLL against a trusted GGML/reference implementation for representative supported shapes, layouts, strides, tails and beta modes. Verify output layout and tolerances.
4. **Microbenchmark second:** compare identical inputs, dtype, shape, warmup and thread count; record latency distribution and kernel route. Include conversion/copy overhead if any.
5. **Device integration only if justified:** one compatible operator/dtype path, separate branch, single change. Keep a safe fallback to stock GGML.
6. **End-to-end A/B:** at least 10 valid alternating runs per side, fixed model/speaker/text/seed/settings, 4 threads, FULL/SUMMARY policy held constant, same thermal/charging/cooler conditions. Record native/app RTF, TTFA, first chunk, stage timings, PCM length/integrity, voice quality, crashes and fallback.
7. Only call it an improvement if the end-to-end gain is repeatable and does not regress voice, streaming or stability.

## 7. Decision

**Proceed with source-level and standalone benchmark preparation only.** Do not modify the main app runtime yet. EMLL is a plausible FP32/FP16/int8 GEMM candidate, but model dtype coverage, layout mapping, serial build mode, A725 performance and end-to-end benefit remain unverified.

The next separate workstream remains MUL_MAT / GGML MatMul, and it starts only after the GEMM candidate has been independently evaluated. KleidiAI and ARM DotProd/SDOT remain later in the approved order.
