# BRAT Voice — current state

Updated: 2026-12-23
Working branch: `diagnostics/qwen-current-max-journal-1140`
Implementation branch: `optimization/dac-f16-full-2026-12-23`

## Current task
Move every DAC convolution kernel weight to F16 and remove the experimental ARM F16×F32 switch and its custom GGML override. Keep the existing Qwen engine, model, runtime, CPU policy and playback path unchanged.

## Changes made
- Replaced the DAC-wide F32 weight override with checked F16 loading for all regular DAC convolution kernels.
- Changed the DAC transposed-convolution matrix loader to permute source weights and store the result as F16.
- Added one `[BRAT_DAC_WEIGHT]` load record per DAC convolution weight, including source/runtime type; regular and transposed convolution weights must report runtime F16.
- Added a configure-time migration path for an already-populated FetchContent tree that still contains the previous DAC F32 override.
- Removed the ARM F16×F32 switch from the diagnostic UI, Kotlin runtime/API, JNI and CMake instrumentation.
- Added cleanup for an existing native build tree containing the old ARM override, so the upstream GGML dot implementation is restored rather than merely left disabled.
- Kept the standard CPU thread policy at 4 threads.

## Current source-level evidence
- The pinned upstream DAC has 26 regular convolution weight loads (entry, residual conv1/conv2, final) and 4 transposed-convolution weight loads across its four upsample blocks.
- Regular DAC convolution weights now pass through `gf_load_conv`, which stores them as F16, with a runtime type assertion.
- Transposed-convolution weights are converted to F16 after the required `(IC, OC, K) → [IC, K*OC]` permutation.
- The implementation emits `[BRAT_DAC_WEIGHT]` records for these 30 convolution weight tensors.
- The ARM custom switch, JNI parameter, UI control and injected dot-kernel implementation have been removed from the active source patch.

## Important precision boundary
This change makes **all DAC convolution kernel weights F16**. It does not convert the entire DAC graph to F16: activations, convolution biases, graph outputs and GGML accumulation remain F32 where the pinned Qwen/GGML operations require them. Do not claim that every DAC tensor or every arithmetic accumulator is F16.

## Not yet proven
- The new native patch has not yet been compiled in CI or on-device.
- No APK containing this change has been verified.
- No runtime log has yet confirmed all 30 `[BRAT_DAC_WEIGHT]` records report `runtime_type=F16`.
- Audio quality and synthesis performance after the DAC F16 conversion are untested.
- The docs workflow ran successfully for the pushed commit, but that is not the Voice CI build.

## Next actions
1. Obtain a successful Voice CI build for the exact implementation commit.
2. Install the resulting APK on POCO and run one load/synthesis smoke test.
3. Confirm 30 DAC convolution weight records, all with `runtime_type=F16`; confirm no DAC convolution weight is loaded through the old F32 loader.
4. Confirm the ARM toggle and custom ARM patch are absent from the built native runtime.
5. Run 5–10 controlled syntheses at 4 CPU threads, keeping the journal mode and all other settings unchanged.
6. Compare DAC/Codec timing, app/native RTF, playback integrity and voice quality; then record the measured result before deciding whether to keep the optimization.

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

## 2026-12-26 — Configuration A SnakeBeta cross-test setup

- Experiment branch: experiment/sb-config-a-f16weights-2026-12-26
- Base checkpoint: 83933af97dfc08cbf531f17e2226d507cbb2df2f (checkpoint/dac-f16-weights-2026-12-23).
- DAC configuration: F16 convolution weights with F32 activations/computation; do not replace this with the all-F32 DAC baseline or the failed full-F16 tunnel.
- SnakeBeta: selectable ON (F32 NEON polynomial path) / OFF (scalar sinf reference); capture native execution markers for both.
- ARM: no ARM selector in the diagnostic UI or Kotlin API. The experimental ARM route is not requested; keep its runtime selection disabled so stock GGML arithmetic remains active.
- Journal: retain FULL/SUMMARY selection, detailed event capture, one final JSONL dump at session close, and final dump marker/overhead summary.
- Test controls: 4 CPU threads, same model/speaker/text/seed and AudioTrack path as the clean-base SB runs; only the DAC configuration changes.
- Build: versionCode 1147 / versionName 0.3.5.10.5. Voice CI is enabled for this branch.
- Pending: successful CI build, artifact verification, install/smoke test, then matched SB OFF/ON measurements on configuration A. No performance result is claimed yet.

## 2026-12-26 — Configuration A SnakeBeta cross-test setup

- Experiment branch: experiment/sb-config-a-f16weights-2026-12-26
- Base checkpoint: 83933af97dfc08cbf531f17e2226d507cbb2df2f (checkpoint/dac-f16-weights-2026-12-23).
- DAC configuration: F16 convolution weights with F32 activations/computation; do not replace this with the all-F32 DAC baseline or the failed full-F16 tunnel.
- SnakeBeta: selectable ON (F32 NEON polynomial path) / OFF (scalar sinf reference); capture native execution markers for both.
- ARM: no ARM selector in the diagnostic UI or Kotlin API. The experimental ARM route is not requested; keep its runtime selection disabled so stock GGML arithmetic remains active.
- Journal: retain FULL/SUMMARY selection, detailed event capture, one final JSONL dump at session close, and final dump marker/overhead summary.
- Test controls: 4 CPU threads, same model/speaker/text/seed and AudioTrack path as the clean-base SB runs; only the DAC configuration changes.
- Build: versionCode 1147 / versionName 0.3.5.10.5. Voice CI is enabled for this branch.
- Pending: successful CI build, artifact verification, install/smoke test, then matched SB OFF/ON measurements on configuration A. No performance result is claimed yet.
