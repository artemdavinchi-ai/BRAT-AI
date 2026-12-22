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
