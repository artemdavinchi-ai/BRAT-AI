# BRAT Voice — current operating state (2026-12-26)

This file is the current operating supplement to the historical `state.md`. The authoritative full technology map is `docs/optimization/BRAT-Voice-Optimization-Atlas.md`.

## Corrected historical chronology

The chronology below supersedes previous statements in this file that treated H-6d or the all-F32 DAC path as the original clean performance base.

- **Stage 0 — clean pre-DAC base:** after abandoning the experimental ARM runtime switch and returning to stock GGML, before DAC convolution/weight/tunnel experiments. The user recalls its best RTF as below 2.0. Exact SHA, APK/build identity, and matching measurement are not yet recovered.
- **Stage 1 — configuration A:** F16 DAC weights with F32 mathematics/computation. F16 weights were converted for F32 compute, costing time; memory use fell. The user's approximate recollection is RTF around 2.2–2.5. Exact paired metrics and the reason A was retained as the working base are not confirmed. Previous documentation calling A original all-F32 DAC is wrong and superseded.
- **Stage 2 — full-F16 tunnel attempt:** intended F16 tunnel was not achieved because the GGML MatMul path retained an F32 computation/conversion boundary. The experiment was abandoned and the DAC format work archived. Do not schedule these DAC format experiments again unless explicitly asked. The exact rollback checkpoint to A still needs verification.

## Do not conflate these performance references

- The recalled pre-DAC clean build (<2.0 RTF) is not yet mapped to an exact source or artifact.
- The 2.087 result came from an older build that still had the ARM runtime switch and lacked the detailed journal. It predates later full-math DAC testing; it is not proven to be the clean post-switch-removal build.
- Commit 78fd4dbc32362285a06e9f43ac4b229369c0423e / CI #200 has a recorded native RTF 2.217, app RTF 2.235, and first chunk 509 ms. It is not proof of the recalled pre-DAC <2.0 build.
- H-6d / session 6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d measured whole-session native RTF 2.481 / app RTF 2.532 for 3.76 s output. The often-cited 1.96–1.98 was chunk cadence versus production interval, not whole-session RTF. It is not the pre-DAC <2.0 reference.
- Do not infer the original pre-DAC build identity from any of these results.

## Current technical guardrails

- Main objective: accelerate PCM production by reducing the cost of mathematical computations that generate PCM. PCM starvation / AudioTrack underruns are separate continuity symptoms, not proof playback is the root bottleneck.
- Four CPU threads remain the default. Do not run 8-thread tests unless the specific hypothesis makes thread count a meaningful variable.
- AudioTrack threshold remains frozen at 400 ms.
- The experimental ARM runtime switch was abandoned; stock GGML dispatch is the retained direction. The later ARM ON/OFF diagnostic experiment showed no consistent end-to-end benefit; do not treat it as the original baseline.
- The full-F16 DAC tunnel is parked as a completed failed attempt. Its GGML MatMul F32 boundary is the recorded limitation.
- Preserve one technology/change per experiment, matched repeated runs, fixed baseline, exact SHA/build/device/model/text/seed/settings, raw logs, mean/median/spread, TTFA/first chunk, native/app RTF, stage timings, quality/stability, and thermal state.
- Historical DAC configuration A means F16 weights + F32 computation. Never silently redefine it as all-F32.

## Active experiment scope

The active task must be taken from the latest user-approved experiment/checkpoint, not inferred from stale historical next-action lists in this file. Keep SnakeBeta, DAC, CPU, PIPE, GPU, AUDIO, and DIAG changes isolated. Do not restart the archived DAC weight/tunnel experiments as routine next steps.

## Provenance work still open

1. Inspect the user's DAC archive and experiment reports to identify the exact Stage 0 clean pre-DAC build and its <2.0 RTF measurement.
2. Verify the precise commit/build for configuration A and the final rollback from the failed full-F16 tunnel.
3. Reconcile all branch labels and historical passports only after those identities are supported by evidence.

This branch is documentation-only; it is not an app build source. No runtime source changes are made by this chronology correction.


## Newly approved next work — SB-CROSS-BASELINE

The user has approved a two-base SnakeBeta test series, documented in [SB-CROSS-BASELINE-2026-12-26.md](docs/experiments/SB-CROSS-BASELINE-2026-12-26.md).

- **Current phone state:** clean best-RTF build from the latest successful run is installed now. Configuration A was installed before this clean build; A is not the currently installed base.
- **Phase 1:** establish exact provenance for the installed clean base, add only the isolated SB ON/OFF switch and path-proof diagnostics, then run matched repeated tests and freeze a separate report.
- **Phase 2:** independently restore the exact configuration-A source/build (F16 DAC weights + F32 compute), port the same SB implementation, and run the same OFF/ON tests with a separate report.
- **Phase 3:** compare within-base ON/OFF deltas and then cross-base deltas. Do not compare unlike base RTFs as a single baseline.

The user is also creating a separate local folder with clean-base and configuration-A results kept apart. No SB tests/results are claimed yet. Provenance must be verified before either patch; no unrelated changes are allowed.


## Active work — SB Phase 1

The current active code branch is `experiment/sb-cross-baseline-clean-1145-2026-12-26`, based on source commit `ebfc6b9062f7bb9176903bc775d8dc531bfb71e0` (base 1144 / CI #468 / artifact `17875181080`). It adds the SnakeBeta NEON ON/OFF switch to the Qwen runtime diagnostics panel, with OFF as default and native path markers for execution proof. Target app version: 1145 / `0.3.5.10.3`; Voice CI #469 is the required gate before installation. Keep the existing ARM F16×F32 switch OFF, set CPU threads explicitly to 4, and keep the Phase 1 logs separate from the future configuration-A phase. This is implementation progress only; no phone measurement is claimed.
