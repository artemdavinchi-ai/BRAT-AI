# BRAT Voice — current operating state (2026-12-26)

This file is the current operating supplement to the historical `state.md`. The authoritative full technology map is `docs/optimization/BRAT-Voice-Optimization-Atlas.md`.

## Control and scope

- Control: configuration A, original DAC F32 weights + F32 calculations.
- Candidate source SHA: `78fd4dbc32362285a06e9f43ac4b229369c0423e`; exact historical session-to-binary mapping remains unproven because the JSONL does not embed build identity.
- Best recorded A session: `6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d`, RTF approximately 1.96–1.98.
- Four CPU threads default.
- Primary objective: improve mathematical PCM production, starting with DAC. Playback starvation is measured separately and does not redefine the bottleneck.
- F32 is the active control arithmetic. F16 experiments are parked; no speculative hidden-F16 investigation is part of the active plan without concrete evidence.

## ACTIVE EXPERIMENT — MATH-04: SnakeBeta ON/OFF on A

- **Question:** isolated end-to-end effect of custom SnakeBeta ON versus stock SnakeBeta OFF.
- **Control:** verified configuration A; F32 DAC weights, activations, intermediates, outputs and calculations.
- **Threads:** fixed 4.
- **Only changed variable:** SnakeBeta implementation toggle.
- **Thermals:** phone cooler; stabilize before measurement; record temperature and available thermal/clock state.
- **Runs:** alternate/randomize OFF and ON blocks; minimum 10 valid syntheses per arm, target 15–20 if variance remains high.
- **Validity:** runtime marker must prove the selected implementation for every run. Crashes, fallback, missing marker or mismatched conditions invalidate that run.
- **Metrics:** native/app RTF, total time, output duration, DAC/Codec time, SnakeBeta kernel time/call count, first-chunk latency, quality, stability and thermal state.
- **Previous attempt:** invalid; synthesis failed around `ggml_compute_forward_mul_mat` / `ggml_compute_forward_conv_2d`. No valid A/B conclusion exists.
- **Detailed passport:** `docs/optimization/experiments/SB-ON-OFF-F32-Control-2026-12-26.md`.
- **No runtime implementation change has been made by the documentation update.**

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
