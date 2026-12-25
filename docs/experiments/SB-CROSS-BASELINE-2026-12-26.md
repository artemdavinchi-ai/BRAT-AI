# SB-CROSS-BASELINE — SnakeBeta on two reference configurations

**Created:** 2026-12-26  
**Status:** approved plan; device measurements not yet started/recorded by this document.  
**Scope:** compare the same isolated SnakeBeta runtime switch on two distinct BRAT Voice bases.

## Why this series exists

The user currently has the clean best-RTF build installed, taken from the latest successful run. Configuration A (F16 DAC weights + F32 computation) was the previous installed configuration. The clean build is now the active installed base; A is a separate base to be tested afterward.

This is a new experiment series. It does not reopen the completed DAC weight/tunnel experiments. It asks whether the same SnakeBeta (SB) implementation has an effect on each base, and whether that effect changes between bases.

## Fixed definitions

- **Base 1 — clean best-RTF build:** the clean build currently installed on the phone, selected from the latest successful run. Capture exact source commit, CI run, artifact/build/version and APK SHA-256 before making the SB change. Do not infer these identifiers from a remembered RTF.
- **Base 2 — configuration A:** F16 DAC weights + F32 computation/math (including the F32 compute/tunnel path described in the corrected chronology). Capture its exact source commit and artifact/build identity from the archived records before making the SB change.
- **SB OFF:** the control path for SnakeBeta.
- **SB ON:** the alternate SnakeBeta implementation enabled by the isolated runtime switch. The exact implementation and switch must be identical across the two bases; verify actual runtime path markers rather than relying on a UI setting or requested flag.
- Four CPU threads remain the default. Keep model, text, seed, synthesis settings, device conditions, diagnostics mode and all unrelated code/configuration fixed within each paired comparison.

## Execution order

### Phase 1 — clean best-RTF base (currently installed)

1. Record the untouched installed build provenance and its latest valid baseline run.
2. Create an isolated experiment branch from that exact clean source.
3. Add only the SB ON/OFF switch and the minimum diagnostics needed to prove which SB path actually ran. Do not alter DAC, GGML dispatch, thread policy, AudioTrack, or unrelated code.
4. Build and verify CI/artifact provenance. Install this instrumented build.
5. Run matched SB OFF and SB ON measurements with repeated valid runs and controlled/cool device conditions. Keep raw logs.
6. Produce and freeze a separate report for Base 1 before moving to Base 2.

### Phase 2 — configuration A (F16 weights + F32 math)

1. Return to the exact archived configuration-A source/build; verify its provenance. Do not use the Phase 1 clean-base APK as the starting point.
2. Port the same SB switch/implementation and the same minimal diagnostics as a single isolated change.
3. Verify CI/artifact provenance and actual runtime path markers.
4. Repeat the same matched SB OFF/ON protocol, preserving the same device, model, text, seed, thread count and test conditions as far as practical.
5. Produce and freeze a separate report for Base 2.

### Phase 3 — cross-base comparison

Compare the SB ON-vs-OFF delta within each base first. Then compare those deltas between bases. Do not compare raw RTF values across different bases as if they were the same baseline, and do not assume a benefit on Base 1 transfers to A.

## Measurement and acceptance record

For every run record: base label; source SHA; branch; commit; CI run/status; artifact ID; APK SHA-256; app version; device/OS; model and quantization; text and seed; CPU threads; SB requested state; actual SB path marker; diagnostics mode; thermal/battery/clock context where available; native and app RTF; TTFA/first-chunk timing; SnakeBeta timing; DAC/Codec/stage timings; playback continuity separately; audio quality and stability.

Use repeated matched runs, retain raw logs, and report count, mean, median and spread. Reject runs with crashes, incomplete synthesis, wrong/missing SB path proof, or materially mismatched conditions; document exclusions rather than silently dropping them.

## User-side folder layout

The user is creating a separate local folder for this series. Suggested structure:

```text
SB-CROSS-BASELINE/
  00-plan-and-provenance/
  01-clean-best-RTF/
    raw-logs/
    SB-OFF/
    SB-ON/
    report/
  02-config-A-F16-weights-F32-math/
    raw-logs/
    SB-OFF/
    SB-ON/
    report/
  03-cross-base-comparison/
```

Keep each base's raw logs and report separate. Store the exact APK/build provenance and the untouched baseline reference alongside each phase. Do not overwrite or mix reports.

## Guardrails

- This document records the approved plan, not completed tests. No SB performance result is claimed here.
- Do not start Phase 2 until Phase 1 report is saved.
- Do not bundle the switch with an optimization or unrelated cleanup.
- Do not merge the experiment switch into either reference baseline by default. Keep experiment branches/artifacts identifiable and preserve the original bases.
- If the exact source/artifact identity for either base cannot be established, stop and resolve provenance before patching it.


## Phase 1 implementation record — clean best-RTF base

**Recorded:** 2026-12-26  
**Status:** source changes pushed; CI #469 was running at the time of this record; no APK or on-device SB result is claimed yet.

### Reference build provenance

- Base source commit: `ebfc6b9062f7bb9176903bc775d8dc531bfb71e0` (restored from the `78fd4dbc32362285a06e9f43ac4b229369c0423e` clean-reference source).
- Base branch used for recovery: `recovery/rtf-2.235-baseline-1144-2026-12-26`.
- Base Voice CI run: #468, run ID `51853234845`, completed successfully.
- Base artifact: `brat-voice-release-apk`, artifact ID `17875181080`, SHA-256 digest of artifact ZIP `22aaec6c443e7a80d5c7a7ce4d70eab11c6ca7210d5e0f54ed4d2de8cf745436`.
- Base app version: versionCode 1144, versionName `0.3.5.10.2`.
- Recorded reference performance for source `78fd4dbc`: native RTF 2.217 / app RTF 2.235 / first chunk 509 ms. This is the current chosen working base for Phase 1; it is not proof of the separately recalled historical pre-DAC result below 2.0.

### SB implementation branch

- Branch: `experiment/sb-cross-baseline-clean-1145-2026-12-26`.
- SB source change is based directly on `ebfc6b9062f7bb9176903bc775d8dc531bfb71e0`; baseline branch/main was not modified.
- App version bumped to versionCode 1145 / versionName `0.3.5.10.3`.
- Added an explicit SnakeBeta NEON ON/OFF control in the Qwen runtime smoke-test panel. Default is **OFF**, selecting the scalar `sinf` reference. ON selects the experimental F32 NEON polynomial implementation.
- Select the mode before loading Qwen. The toggle is locked while the model is resident; release and reload to switch modes between test groups.
- Runtime request marker: `[BRAT_SNAKE_NEON_REQUEST]`. Actual path proof: `[BRAT_SNAKE_NEON_HIT]` for NEON execution and `[BRAT_SNAKE_NEON_OFF]` for scalar reference execution. The diagnostic journal records requested state, hit counts, and whether the requested path was actually observed.
- The streaming-lane dimension support required by the fused SnakeBeta kernel is included as part of this SB implementation so the marker can prove execution in the streaming codec graph. It is common to ON and OFF runs; ON/OFF selects the arithmetic path inside the same fused operation.
- The legacy ARM F16×F32 control is still present in the recovered 1144 source/UI, although OFF is its default. Keep it OFF throughout this SB series; do not change it during either ON/OFF pair. It was not modified by this SB patch.

### CI and test status

- SB build commit: `de32ec43c44b79fe9d431f2a64b27146ea7aa068`.
- Voice CI run: #469, run ID `51858743807`; it was in progress when this record was written.
- Do not install or benchmark until CI #469 is completed successfully and its signed APK artifact is verified.
- No POCO synthesis, performance result, audio-quality result, or thermal result is claimed yet.
