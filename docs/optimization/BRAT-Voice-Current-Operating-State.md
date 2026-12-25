# BRAT Voice — current operating state (2026-12-26)

This file is the current operating supplement to the historical `state.md`. The authoritative full technology map is `docs/optimization/BRAT-Voice-Optimization-Atlas.md`.

## Control and scope

- Control: configuration A, original DAC F32 weights + F32 calculations.
- Candidate source SHA: `78fd4dbc32362285a06e9f43ac4b229369c0423e`; exact historical session-to-binary mapping remains unproven because the JSONL does not embed build identity.
- Best recorded A session: `6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d`, RTF approximately 1.96–1.98.
- Four CPU threads default.
- Primary objective: improve mathematical PCM production, starting with DAC. Playback starvation is measured separately and does not redefine the bottleneck.
- F32 is the active control arithmetic. F16 experiments are parked; no speculative hidden-F16 investigation is part of the active plan without concrete evidence.

## ACTIVE EXPERIMENT — MATH-04: clean configuration A / SnakeBeta F32 control RTF

- **Question:** establish a fresh, repeatable RTF reference on the clean A baseline with SnakeBeta explicitly confirmed F32, so this control result can be archived and the SnakeBeta precision detour closed.
- **Control:** clean configuration A; DAC weights, activations, intermediates, outputs and calculations all F32; SnakeBeta explicitly F32.
- **Threads:** fixed 4.
- **Only purpose of this run:** measure the clean control; no SBON/SBOFF comparison and no experimental precision switches.
- **Thermals:** use the phone cooler and stabilize before measurement; record temperature and available thermal/clock state.
- **Runs:** target 10 valid syntheses under identical fixed conditions.
- **Validity:** verify source SHA, APK/build identity, F32 SnakeBeta runtime marker and all frozen F32 conditions before accepting results.
- **Metrics:** native/app RTF, total time, output duration, first-chunk latency, DAC/Codec timing, quality, stability and thermal state.
- **Previous C result:** SnakeBeta F32 mean RTF 3.072 versus F16 3.380 in the F16 tunnel configuration C. That comparison is not the clean A control and does not isolate conversion cost; it is retained as historical context only.
- **Current preparation:** user is creating a separate phone archive folder for the clean build and its log. Do not create a duplicate folder structure or rename the user's existing archive.
- **Detailed prior ON/OFF passport:** `docs/optimization/experiments/SB-ON-OFF-F32-Control-2026-12-26.md` is historical/planned context; its proposed ON/OFF matrix is superseded for the immediate next action by this clean F32 control measurement.
- **No runtime implementation change has been made.**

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
