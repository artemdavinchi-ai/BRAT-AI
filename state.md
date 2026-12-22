# BRAT Voice — current state

Updated: 2026-12-22
Working branch: `diagnostics/qwen-current-max-journal-1140`

## Current task
Fix and validate the two existing Qwen diagnostic controls before the optimization test matrix:
1. ARM F16×F32 kernel ON/OFF.
2. Journal FULL/SUMMARY.

## Changes made
- Removed a UI guard that silently ignored FULL/SUMMARY taps whenever the synthesize button was disabled.
- Added explicit journal events for FULL/SUMMARY and ARM F16×F32 setting changes.
- Changed ARM kernel hit reporting from once per worker lifetime to once per synthesis generation. This makes each ON run independently auditable without adding an atomic increment inside the GEMM inner loop.
- Added a journal test for FULL → SUMMARY → FULL transitions.
- Preserved the existing engine/model/runtime, CPU policy, sampling, and AudioTrack threshold (400).

## Current evidence
- Source path: panel captures the selected modes at synthesis start.
- FULL/SUMMARY flows through runtime and JNI; SUMMARY skips detailed PCM scans and per-chunk JNI callback diagnostics while retaining PCM delivery and counters.
- ARM F16×F32 flows through runtime and JNI; native code enables the GGML switch for the synthesis and resets it afterward.
- Kernel-hit marker is now per synthesis generation, not a one-time thread-lifetime marker.

## Not yet proven
- Neither switch has been validated on the user's POCO using the latest build.
- CI success, if obtained, does not prove device behavior.
- Do not treat requested=ON as proof of a kernel hit.
- Do not start optimization A/B measurements until both switches are verified on-device and a clean baseline is captured.

## Next actions
1. Verify the latest Voice CI unit-test/build result and artifact provenance.
2. Install the resulting APK on POCO.
3. Confirm SUMMARY run records `fullDiagnostics=false`, suppresses per-chunk details, and retains numeric timing/counters.
4. Confirm FULL run records `fullDiagnostics=true` and detailed events.
5. Confirm ARM OFF produces stock GGML path; ARM ON produces a fresh per-run `BRAT_ARM_F16F32_HIT` marker (or explicit HWCAP fallback).
6. Only then freeze the clean baseline and proceed with the user's ordered single-optimization tests.

## Documentation rules
- Keep this file as the current state; update it with exact commits, tests, results, limitations, and next actions.
- Keep the chronological repository audit separate.
- Append a checkpoint after meaningful work and every 2–4 hours of active work.


## ARM F16×F32 per-run path proof — 2026-12-22
- Commit: `af0763d33b9af27042502686903d61df5ffea9bb`.
- Every native diagnostic synthesis now advances a GGML path generation, whether ARM mode is ON or OFF.
- Each worker that reaches `ggml_vec_dot_f16_f32` reports exactly one path marker for that generation: `BRAT_ARM_F16F32_HIT`, `BRAT_ARM_F16F32_STOCK_PATH`, or an explicit fallback reason.
- The custom vector path is restricted to `nrc == 1`; unsupported multi-result layouts use upstream GGML math.
- This distinguishes requested mode from actual kernel execution. A synthesis with no path marker has not proven that its workload reached this dot function.
- Version bumped to 1142 / 0.3.5.10.0 in commit `17d8d2ebcae3261b5ef68d77d52dd6e1a00b9b63`.
- Pending: latest CI build, artifact verification, then on-device OFF→ON→OFF→ON and controlled performance A/B. No POCO result is claimed.


## CI verification — APK 1142, 2026-12-22
- GitHub Actions run #421, ID `51158659341`: `completed / success`.
- Workflow: `BRAT Voice System CI`; branch: `diagnostics/qwen-current-max-journal-1140`.
- Exact head commit: `2c2caac9a65eeb92d3107235c554009fa24419ed` (matches requested commit).
- Signed Release APK artifact exists: `brat-voice-release-apk`, artifact ID `17589674064`, size 2,947,818 bytes, not expired at verification time.
- Downloaded artifact ZIP contains exactly `app-release.apk`, 4,790,747 bytes. ZIP SHA-256: `e7af2cc050802fdd8551f0c604dbec842eaa513a519becc3c4618b00e2414511`.
- Artifact URL: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51158659341/artifacts/17589674064
- Run URL: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51158659341
- CI success and artifact provenance are verified. This is not a POCO runtime test and does not establish that the ARM path markers or performance benefit have been validated on-device.
- Next: install APK 1142 and verify repeated OFF/ON transitions, actual per-synthesis stock/custom/fallback markers, workload coverage, then controlled A/B performance and audio quality.
