# BRAT Voice — current operating state (2026-12-26)

This file is the current operating supplement to the historical `state.md`. The authoritative full technology map is `docs/optimization/BRAT-Voice-Optimization-Atlas.md`.

## Corrected historical baseline and active scope

**This section supersedes the earlier clean-A/F32 control plan in this file and the 2026-12-26 clean-A-started checkpoint.** That plan was based on an incorrect reading of the historical log.

- **Historical best stack H-6d:** session 6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d ran with 4 threads, CPU backend, arm_dotprod=1 capability, native ggml_vec_dot_f16_f32 (BRAT_ARM_F16F32_HIT), and custom NEON SnakeBeta (BRAT_SNAKE_NEON_HIT, F32_polynomial_sin2). SnakeBeta was already active.
- **Best-supported source/build association:** commit d5822c2cdd9e1267f3c24feff758f1aa654f528c on feature/brat-resource-orchestrator; Voice CI #283 / run 50656592613 succeeded. Artifact 17377958167 (brat-voice-release-apk), SHA-256 74a814866a7bba3331f84568dcd24e3f48cf7680d04eed674630573f6367ba33, was created at 17:29:24Z. The session began at 17:31:24Z. Strong time/build association, but not cryptographic APK-to-log proof because the JSONL does not embed the APK SHA.
- Commit d5822c2 contains both F16F32 and F32 NEON SnakeBeta. It also removes the custom runtime K-quant SDOT wrapper before restoring GGML calls; do not confuse arm_dotprod=1 capability with a dedicated Q8 SDOT performance result.
- The session's actual end-to-end metrics are native RTF 2.481 and app RTF 2.532 for 3.76 s of audio. The often-repeated 1.96–1.98 figure came from 640 ms chunk cadence versus 1.255–1.310 s production intervals; it is not whole-session RTF.
- A-F32 remains a distinct strict all-F32 DAC control definition. It was not the configuration used by session 6d9 and is not the right base for the immediate SnakeBeta A/B.
- **Decision:** use H-6d / d5822c2 as the experiment base. Preserve F16F32, the existing GGML/CPU path, 4 threads, same streaming pipeline and all other settings. Change only SnakeBeta: ON = NEON polynomial; OFF = scalar sinf reference.
- Active code branch: experiment/snakebeta-runtime-switch-2026-12-26. Runtime toggle and Kotlin forwarding have been added; CI and on-device functional verification are pending. No performance conclusion exists yet.
- Keep the user's existing phone archive structure unchanged. The clean A-F32-only run is no longer the immediate next action.

## Other technology statuses

- ARM NEON FP16×F32 custom vector dot: tested; no stable end-to-end benefit; stock GGML retained; app toggle removed.
- Q8_0 SDOT: not tested in a dedicated isolated experiment.
- DAC Q8 ConvTranspose: historical attempt; clean A-based retest required.
- DAC Q8 Conv2D: not performance-tested; prior loader loaded 0/26 weights.
- Q8 pointwise matrices: not independently tested.
- F32 GEMM: not independently tested.
- F32 MatMul: not independently tested; keep separate from GEMM.
- F16 MatMul: attempted but GGML conversion/fallback to F32 defeated the intended path; parked.
- Talker math: untouched.
- CPU affinity/cluster: redo cleanly; historical records insufficient.
- PIPE chunk order and first-output sensor: historical bundled test, result unverified.
- Pure C Engine, Piper, Supertonic: removed from active plan.
- Vulkan: old Mali-G720 implementation regressed severely (reported RTF ~23); re-test later from clean A with per-node backend proof.
- AudioTrack threshold: freeze at 400 ms.
- FULL/SUMMARY journal modes: no stable meaningful performance difference found.
- DIAG instrumentation-overhead reductions: still to test.
- Unimplemented ideas: parked.

## Next sequence after SB

1. Map per-op DAC timings: 26 Conv2D, 4 ConvTranspose, SnakeBeta, pointwise/matrix operations.
2. Test Q8_0 SDOT, Q8 ConvTranspose, Q8 Conv2D and Q8 pointwise separately.
3. Test F32 GEMM and F32 MatMul separately; test combination only afterward.
4. Re-run CPU affinity/cluster experiments separately.
5. Recover PIPE history; test individual mechanisms only if still relevant.
6. Clean A-based Vulkan integration/performance test.
7. Defer AUDIO; AudioTrack stays at 400 ms.
8. Revisit DIAG overhead reductions after math protocol stabilizes.

Every experiment updates this file, its detailed experiment report, a dated checkpoint and the Atlas. Failed setup is not a negative performance result. Dispatch proof is not acceleration proof. The branch `docs/voice-optimization-atlas-2026-12-26` is documentation-only, not an app build source.
