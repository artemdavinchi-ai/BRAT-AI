# EMLL GEMM integration — activity passport

**Date:** 2026-12-26  
**Branch:** `experiment/gemm-emll-arm64-inference-2026-12-26`  
**Status:** source integration committed; Android build and device validation pending.

## 1. Base and scope

- Common F32 arithmetic ancestor: `78fd4dbc32362285a06e9f43ac4b229369c0423e`.
- Practical clean F32 + FULL/SUMMARY journal foundation: `f49352468857955dcd635c5c9cff8fc7db377506`.
- The compare from `78fd` to `f493524` contains only diagnostic journal/final-dump, version metadata and CI plumbing. It does not contain Group A or Group B Gate-Up changes.
- The branch keeps the pinned Qwen runtime `f7e9ad57e01b2fb6a3f55785d683e09a19cc0153` and GGML submodule `9b044a1dabb929ba14444fab3fdff5ddebe067ee9`.
- App version: versionCode 1155 / versionName `0.3.5.11.5`.
- No ARM F16xF32 runtime switch, no Gate-Up experimental patch, no change to the 4-thread baseline or 400ms AudioTrack threshold.

## 2. Upstream EMLL source

- Repository: https://github.com/netease-youdao/EMLL
- Tag: `v1.0`
- Exact source commit: `4ceb69587acfad44ca29ebd1d5a00482f1ffd85`
- License: Apache-2.0; a copy is included in `app/src/main/assets/licenses/EMLL-LICENSE.txt`.
- EMLL is built as a static AArch64 library. Its upstream Android CMake file is adapted so it reuses the Android toolchain already configured by AGP rather than including the NDK toolchain a second time.
- Upstream OpenMP support is probed at configure time. The resulting mode and runtime link dependencies are propagated to the GGML CPU target. If OpenMP is unavailable, EMLL is built in serial-only mode and the dispatch passes one thread.

## 3. First real inference integration

The first adapter is deliberately narrow and fail-closed:

- Location: pinned GGML CPU `ggml_compute_forward_mul_mat()`.
- Eligible inputs: F32 weights/source and F32 activations, contiguous matrix storage, F32 output, valid dimensions and batch broadcasting.
- Kernel: EMLL `sgemm`.
- All other dtypes, non-contiguous layouts, unsupported dimensions and reference-mode computations remain on the original GGML implementation.
- Runtime activation marker: `[BRAT_EMLL_GEMM]`, captured by the existing profiler journal.

### Layout contract

For GGML `mul_mat`:
- `src0` storage `[K,M]` maps to logical A[M,K] in row-major order.
- `src1` storage `[K,N]` maps to logical B[K,N] in column-major order.
- GGML output `dst[M,N]` stores the first dimension contiguously, i.e. column-major.

Therefore the adapter calls EMLL with `a_rowmajor=1`, `b_rowmajor=0`; EMLL's column-major C output has the same element order as GGML's destination. This is a direct storage-layout mapping: no physical transpose, scratch transpose or extra matrix copy is performed by the adapter. The claim still requires numerical/layout validation on device before acceptance.

The EMLL route is called by worker 0 while the remaining GGML workers wait at the graph barrier. When EMLL was built with OpenMP, its call uses the graph's worker count; serial-only builds use one thread. The existing GGML output-scale stage still runs after the barrier.

## 4. Important coverage boundary

The installed model is Qwen3-TTS 0.6B CustomVoice Q4_K_M. EMLL does not directly implement GGML Q4_K/Q5_K/Q6_K dot products. This first adapter therefore does **not** replace the quantized Talker or Code Predictor projection kernels. It can only activate on eligible F32×F32 operations, such as compatible activation/attention matrix products if those occur in the graph.

The first on-device run must answer:
1. Does the marker appear during normal voice synthesis?
2. Which M/N/K shapes and batch counts actually route to EMLL?
3. Is EMLL built with OpenMP or serial-only?
4. Is output numerically equivalent and does PCM length/voice remain unchanged?
5. Does end-to-end RTF improve, remain neutral or regress?

If no useful runtime hits occur, do not claim GEMM integration has accelerated Qwen. The next step is runtime dtype/shape inventory and a separate, memory-accounted path for quantized projections (for example one-time shadow weights), not per-call dequantization.

## 5. Validation gates

1. CI configure/build and JVM tests pass.
2. Confirm the final APK contains `libbrat_qwen.so` linked with EMLL and no unresolved symbols.
3. Install on POCO X7 Pro; run normal Ryan synthesis with FULL/SUMMARY logging.
4. Verify `[BRAT_EMLL_GEMM]` markers, actual dimensions, thread mode and absence of fallback misreporting.
5. Check PCM sample count, finite values, voice identity and playback stability.
6. Compare against the same clean F32 foundation with at least 10 valid runs per side; report mean/median/spread, native/app RTF, TTFA and stage timings.
7. Keep this branch experimental until correctness and repeatable end-to-end benefit are established.

## 6. Source commits

- Initial branch base: `f49352468857955dcd635c5c9cff8fc7db377506`.
- EMLL integration patch: `cadad40a0a126f1d2b5c9898aaffcc0a9ecf5277`.
- Android static-library wiring: `1dc8ab90b73635a2ac57ec6cf82f498af3a9ae08`.
- EMLL Android/OpenMP CMake correction: `57aa86b168c4a71a76eafed05181e56e40634e30`.
- Runtime marker capture: `0b46b4fb6e0b0cb8ec67cf4fc2a193298b72ce75`.
- Exact EMLL v1.0 source pin: `3eb5882d95e79358253bb2acad055eae20e16ec9`.
- Shape guards: `5c749417cc2470d03ed8858debdfc6ee58da036f`.



## 7. Checkpoint — 2026-12-27 03:49 +03:00

### Runtime correctness finding

- EMLL run #581 (commit `49a09411`, app 1156) confirmed that EMLL was active: 3,940 SGEMM dispatches across five syntheses, 788 per synthesis.
- All five syntheses produced 124,800 PCM samples (5.20 s / 65 frames), while the known-good F32/B2 reference produces 90,240 samples (3.76 s). Voice/utterance trajectory differed. This is a correctness failure; the RTF figures from this run are not accepted as a performance result.
- Playback underruns/queue starvation are separate playback observations and do not explain the extra PCM samples. Do not truncate PCM to conceal the divergence.
- Working hypothesis remains an incorrect GGML↔EMLL layout/packing/batch/stride mapping or related adapter semantic mismatch. It is not yet proven which operation first diverges.

### Diagnostic journal correction

- The first diagnostic implementation added a full scalar F32 recomputation of every output element after each EMLL SGEMM. This was not passive logging and caused severe diagnostic overhead. It must not be used for performance or normal voice tests.
- A later intermediate version reduced this to a sampled calculation, but that is still extra computation and is not part of the agreed passive journal.
- Current intended journal is observation-only: record the executed MUL_MAT node, tensor names/types/shapes, all source/destination strides, pointers, batch mapping, M/N/K, worker partition, layout flags and EMLL thread mode. It must not calculate or modify tensor values.
- The latest passive-journal source attempt is commit `63e49dbd5559fc8ec18ca6d6267858bbd8548b3e`. Its formatting correction was committed, but CI #597 failed during native compilation. No APK artifact was produced; this commit is not installable.

### CI #597 result

- Workflow: [BRAT Voice System CI #597](https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/52022030632)
- Commit: `63e49dbd5559fc8ec18ca6d6267858bbd8548b3e`
- Result: **failure** at “Run JVM unit tests and assemble signed Release APK”; artifact upload skipped.
- Compiler reports nested function definitions at lines 1772, 1821, 1833 and 1878, plus unmatched closing braces. The first unmatched opening brace is in the injected EMLL dispatch block around generated `ggml-cpu.c:1470`. This indicates the passive-journal replacement left the generated C control-flow block unbalanced.
- The failure is a source/patch-structure error, not an Android SDK setup or signing failure. Fix the injected block boundaries before another build.

### Next session — first priorities

1. Repair the brace/control-flow structure in `apply_gemm_emll.cmake`; inspect the complete generated dispatch block, not just the log format.
2. Keep the logger strictly passive. No scalar reference, sampled dot product, tensor hashing or full-buffer scan.
3. Build once via the branch's push-triggered Voice CI; verify the signed APK artifact before asking for device testing.
4. Run one controlled synthesis and export the compact journal.
5. Add the same passive operation journal to the clean F32 baseline and compare operation sequence, shapes, strides, batch mapping and dispatch coverage to locate the first suspicious mapping.
6. Only after mathematical correctness and 90,240-sample output are restored should performance be evaluated.

No new checkpoint/document was created; this section updates the existing activity passport.
