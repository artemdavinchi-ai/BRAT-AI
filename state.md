# BRAT Voice — current state

**Corrected:** 2026-12-26  
**Documentation branch:** `docs/voice-optimization-atlas-2026-12-26`

## Corrected historical chronology

### Stage 0 — clean pre-DAC base
After the experimental ARM runtime switch was abandoned and stock GGML retained, there was a clean working build before DAC convolution/weight/tunnel experiments. The user recalls its best RTF as below 2.0. Exact SHA, APK/build identity, and matching raw measurement are not yet recovered. Do not assign this identity to 2.087, 78fd, or H-6d without evidence.

### Stage 1 — configuration A: F16 DAC weights + F32 computation
The user's corrected definition of A is F16 DAC weights with F32 mathematics/computation. The F16 weights were converted for F32 compute, adding time; memory use decreased. The user's approximate recollection is that RTF rose to around 2.2–2.5 versus the clean pre-DAC build. Exact paired metrics and the reason A was retained as the working configuration are not confirmed. Previous statements in this file calling A original all-F32 DAC are superseded.

### Stage 2 — attempted full-F16 tunnel
The subsequent full-F16 tunnel attempt did not achieve native F16 computation because the GGML MatMul path retained an F32 computation/conversion boundary. The attempt was abandoned and the DAC format experiments were archived. Do not schedule these completed DAC format experiments again unless the user explicitly asks. The exact rollback checkpoint to A remains to be verified against the DAC archive and Git history.

## Performance references — keep separate
- **Pre-DAC clean base:** recalled best RTF below 2.0; exact identity unresolved.
- **2.087 result:** from an older build that still contained the ARM runtime switch and had no detailed journal; predates later full-math DAC testing. Not proven to be the clean post-switch-removal base.
- **78fd4dbc32362285a06e9f43ac4b229369c0423e / CI #200:** recorded native RTF 2.217 / app RTF 2.235 / first chunk 509 ms. Not proof of the pre-DAC <2.0 build.
- **H-6d session 6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d:** whole-session native RTF 2.481 / app RTF 2.532 for 3.76 s output. The often-cited 1.96–1.98 was chunk cadence versus production interval, not whole-session RTF. Not the pre-DAC <2.0 reference.

> Historical configuration labels in older reports may conflict with this corrected A definition. Do not use a stale A=all-F32 label as authoritative. Reconcile the DAC archive and Git history before assigning exact source identities or changing source-build recommendations.

## Current next direction

The main objective remains **accelerating PCM production by reducing the cost of the mathematical computations that generate PCM**. PCM starvation / AudioTrack underruns are separate continuity symptoms, not proof that playback is the root bottleneck.

Select the next independent candidate from **MATH-01–11** only after inspecting its actual implementation and reachability in the A reference source. Do not choose by ID/name alone. Keep the A reference math unchanged. CPU-01–07 is a separate category; four threads remain the default unless the selected math candidate makes another count a meaningful controlled variable. Do not redirect to PIPE/AUDIO based only on underruns.

## Source and branch safety

- Original F32 candidate source: `78fd4dbc32362285a06e9f43ac4b229369c0423e`.
- B weight-only source: `83933af97dfc08cbf531f17e2226d507cbb2df2f`.
- C tunnel source: `a3556d5ef58c4d16784ab067fec7a86496a3f3d8`.
- The branch `baseline/dac-f32-known-good-2026-12-23` was created from B commit `83933af`; despite its name, it is not an A/F32 source branch. Do not use its HEAD as the F32 source.
- The checkpoint branch contains documentation updates on top of the C experimental source ancestry; do not treat its HEAD as an F32 code checkout.
- One technology/change per experiment; repeated matched tests; record exact source SHA, artifact identity, device, model, text/seed, thread count, diagnostics mode, quality and stability.
- Keep the chronological audit, current state, experiment reports and assistant operating memo consistent.

## Historical baseline — ARM F16×F32 and thread policy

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


## Operating decision — CPU threads and ARM F16×F32 (2026-12-23)

### Default CPU thread policy
- **Four CPU threads are the default for BRAT Voice optimization work.**
- For each future optimization, test both 4 and 8 threads only when the technology is CPU/math-bound and thread count is a meaningful variable for that implementation.
- Do not run an unconditional 8-thread variant for technologies where thread count is irrelevant.
- Treat 8 threads as an experimental comparison, not the default runtime setting.

### ARM F16×F32 result
- Tested with APK 1142 / versionName `0.3.5.10.0`, Git SHA `2c2caac9a65eeb92d3107235c554009fa24419ed`, CI #421 / run ID `51158659341`.
- Device: Xiaomi 2412DPC0AG (rodin), Android 17 / SDK 37, MT6899, arm64-v8a.
- 8-thread log: `23.12.26 Брат тест 00.06.jsonl`; session `ae0029c5-e311-4af5-b214-20dab9bf49a4`; 14,774 records; 0 dropped events; SHA-256 `ae1d4eef68de959ad52173285c721d86f00b2431a21ada04b532373b1034f7f0`.
- All model-load records report `requestedCpuThreads=8`. Twenty syntheses: 10 ARM OFF and 10 ARM ON, split between FULL and SUMMARY diagnostics.
- The actual vector-dot path was reached: the log contains 570 `BRAT_ARM_F16F32_STOCK_PATH` markers and 570 `BRAT_ARM_F16F32_HIT` markers. This proves dispatch, not acceleration.
- 8-thread results (app RTF; lower is better):
  - FULL / ARM OFF: mean 2.7586, median 2.619 (5 runs).
  - FULL / ARM ON: mean 2.8268, median 2.589 (5 runs).
  - SUMMARY / ARM OFF: mean 2.7040, median 2.738 (5 runs).
  - SUMMARY / ARM ON: mean 2.7310, median 2.618 (5 runs).
- Earlier 4-thread comparison:
  - FULL / ARM OFF: mean 2.228.
  - FULL / ARM ON: mean 2.218.
  - SUMMARY / ARM OFF: mean 2.131.
  - SUMMARY / ARM ON: mean 2.327.
- Across these test series, 4 threads are the better operating choice; the 8-thread series is materially slower overall. Keep 4 threads as the standard.
- ARM F16×F32 produces no demonstrated end-to-end acceleration: ON is not consistently faster than OFF, and in the 8-thread series its mean RTF is slightly worse in both journal modes.
- FULL versus SUMMARY does not show a stable, meaningful performance effect. The direction varies between ARM OFF/ON and between series; do not attribute an acceleration or regression to journal mode from these runs.
- **Decision: do not use ARM F16×F32 for now.** Keep it out of the active optimization configuration. Revisit only if a distinct implementation change or a concrete new reason justifies a fresh isolated test.
- Playback completed for all 20 runs; 100 PCM queue-starvation/AudioTrack underrun events were recorded (5 per run). This is a separate playback-pipeline issue and is not evidence for or against the vector-dot kernel's compute speed.


## Superseded checkpoint note — DAC baseline classification (2026-12-23; corrected 2026-12-25)

- The previous next-action list for DAC C is superseded and paused.
- This historical note previously misclassified B as the F32 reference; see the corrected A/B/C chronology at the top of this file.
- The experimental F16/tunnel result and its limitations are recorded above and in the optimization inventory.
- Keep A as the performance reference. Do not change its DAC F32 math. B and C are separate experiments. Keep PCM starvation/AudioTrack underruns as separately reported playback metrics; they do not redirect the primary objective to PIPE/AUDIO.
- The detailed working contract is in [assistant-operating-memo-voice-optimization.md](docs/checkpoints/assistant-operating-memo-voice-optimization.md).


## New approved experiment series — SB-CROSS-BASELINE (2026-12-26)

The next approved work is a separate SnakeBeta comparison across two bases. The clean best-RTF build from the latest successful run is currently installed; configuration A (F16 DAC weights + F32 computation) was installed before it and is the second, separate base. Do not confuse these two.

1. **Phase 1: clean best-RTF base.** Capture exact source/CI/artifact/APK provenance, add only the isolated SB ON/OFF switch plus path-proof diagnostics, build/install, then run matched repeated OFF/ON tests. Save raw logs and a dedicated report.
2. **Phase 2: configuration A.** Return to its exact archived source/build, port the identical SB switch and diagnostics as the only change, then repeat the same OFF/ON protocol and save a separate report.
3. **Phase 3: compare.** Compare ON-vs-OFF deltas within each base, then compare those deltas across bases. Never merge raw RTF baselines or assume SB's effect transfers between bases.

Keep the two phases' logs/reports separate in the user's planned local folder. Suggested structure and the full measurement protocol are in [SB-CROSS-BASELINE-2026-12-26.md](docs/experiments/SB-CROSS-BASELINE-2026-12-26.md). This is a plan only: no SB device result is claimed. Verify exact source/artifact identity before patching either base; stop if provenance is uncertain. Four threads remain default; no DAC/CPU/AudioTrack or unrelated changes may be bundled.


## Active execution — SB Phase 1 clean reference (2026-12-26)

- Source branch: `experiment/sb-cross-baseline-clean-1145-2026-12-26`, based on exact clean-reference source commit `ebfc6b9062f7bb9176903bc775d8dc531bfb71e0` (the 1144 recovery build, CI #468, artifact `17875181080`).
- SB runtime switch and on-device panel control have been added. OFF is the default scalar `sinf` reference; ON selects the F32 NEON polynomial path. The diagnostic journal records requested mode and actual native path markers.
- App version is bumped to 1145 / `0.3.5.10.3`. Voice CI #469 (run `51858743807`) is the validation gate; do not install or benchmark before it is green and the signed APK artifact is verified.
- The current base source still contains the legacy ARM F16×F32 switch control; leave it OFF for all SB runs. Keep CPU threads explicitly at 4, fixed seed/text/speaker and all other settings unchanged.
- Full details and folder/report separation are in `docs/experiments/SB-CROSS-BASELINE-2026-12-26.md`. No on-device SB result is claimed yet.
