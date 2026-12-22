# BRAT Voice — current state

Updated: 2026-12-23
Working branch: `diagnostics/qwen-current-max-journal-1140`
Implementation branch: `optimization/dac-f16-full-2026-12-23`

## Current task
**Completed baseline B:** DAC convolution weights F16 with activations/intermediates F32; 4 CPU threads retained as default after 4T/8T comparison. The ARM F16×F32 switch and custom GGML override remain removed.

**Next task:** implement and validate DAC F16 activations/intermediates (configuration C) on isolated branch `experiment/dac-f16-activations-2026-12-23`, starting from checkpoint commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`. Preserve the B checkpoint unchanged.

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

## Verification status after DAC B test — 2026-12-23
- Voice CI #429, run ID `51177239524`, completed successfully for exact commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`.
- Signed Release APK artifact `brat-voice-release-apk` exists: artifact ID `17598201029`, size 2,945,044 bytes, SHA-256 `53022cd37e8a4049a732138f75ec5b92ff631a58ce6bfaf7b5aabd4ef023430d`.
- Two controlled runtime logs were analyzed: 10 completed syntheses at 4 threads and 10 at 8 threads.
- The logs show DAC convolution execution with F16 inputs/weights and F32 outputs for the instrumented operations. However, neither log contains `[BRAT_DAC_WEIGHT]` records, so 30/30 runtime weight-load marker confirmation remains outstanding.
- Playback completed for all 20 syntheses; 5 PCM queue-starvation/AudioTrack-underrun events per synthesis remain a separate playback issue.
- Full audio-quality comparison against the original F32-weight baseline has not been completed.
- The test establishes the 4T/8T choice within configuration B; it does not establish a performance gain versus configuration A.

## Next actions — DAC C: F16 activations/intermediates
1. Work only on `experiment/dac-f16-activations-2026-12-23`; preserve `checkpoint/dac-f16-weights-2026-12-23` unchanged.
2. Trace the full DAC graph: every activation/intermediate edge, input/output type, weights, biases, accumulation, conversions, tensor lifetime and actual kernel/backend.
3. Convert eligible activation/intermediate buffers to F16 while retaining F32 accumulation and other F32 tensors wherever the pinned GGML/Qwen contract requires them.
4. Instrument runtime dispatch and type evidence for every DAC op; hidden F32 fallbacks or repeated F16↔F32 conversions must be visible.
5. Build the exact change in Voice CI, verify the signed APK and run a controlled 10-run series at 4 threads with all other settings unchanged.
6. Compare against configuration B using RTF, first chunk, DAC/Codec timing, memory/traffic where measurable, playback integrity and voice quality.
7. Record results in the experiment log and update this state only after the measured run is complete.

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


## DAC B benchmark result — 2026-12-23
- Experiment record: `experiments/DAC-F16-weights-F32-activations-2026-12-23.md`.
- Checkpoint branch: `checkpoint/dac-f16-weights-2026-12-23`, exact code commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`.
- Voice CI #429 / run ID `51177239524`: success. Signed APK artifact ID `17598201029`, 2,945,044 bytes, SHA-256 `53022cd37e8a4049a732138f75ec5b92ff631a58ce6bfaf7b5aabd4ef023430d`.
- Device: Xiaomi 2412DPC0AG (rodin), MT6899, Android 17 / SDK 37. App 1142 / 0.3.5.10.0.
- 4T: 10/10 syntheses; mean RTF 2.699, median 2.695; mean duration 10.150 s, median 10.134 s.
- 8T: 10/10 syntheses; mean RTF 3.111, median 3.029; mean duration 11.697 s, median 11.388 s.
- 8T mean synthesis duration was approximately 15.2% longer than 4T. Keep 4T as the default. This is a within-B thread comparison, not A-vs-B.
- 1,200/1,600 gate records per log show DAC F16×F32→F32 convolution operations. No `BRAT_DAC_WEIGHT` markers were captured; do not claim all 30 weight tensors were verified by these logs.
- All playback sessions completed; 50 starvation/underrun events per 10-run series (5/run), tracked separately from compute performance.
- Next implementation branch: `experiment/dac-f16-activations-2026-12-23`, created from the exact B checkpoint commit.

## DAC C implementation mapping — 2026-12-23
- Isolated branch created: `experiment/dac-f16-activations-2026-12-23`, based on B checkpoint commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`.
- Implementation map: `experiments/DAC-F16-activations-implementation-plan.md` (commit `4a9e0a9a8f55bc425b8030b91d295ec7b9c1ae53` on the isolated branch).
- Critical finding: the current CPU `CONV_2D` path hardcodes F32 activation reads, F32 im2col and F32 output stores. F16 activations therefore require a real F16 CPU convolution path, not only graph-level casts.
- ConvTranspose uses `ggml_mul_mat` (F32 result) followed by `col2im_1d`; the planned path is F16 activation/weights, F32 matmul accumulation, cast columns to F16, then F16 col2im output.
- Both one-shot and streaming DAC graphs must be changed. DAC stream contexts must become F16 while pre-DAC and upsample state remain F32. Stream reset currently writes `sizeof(float)` bytes for every state tensor and must become type-safe before F16 state is enabled.
- Final waveform output must be converted back to F32 at the DAC boundary.
- **No DAC C activation implementation has been committed yet.** The next code change is the native GGML F16-activation convolution path plus graph/stream-state changes and runtime proof.


## DAC C precision contract clarified — 2026-12-23
- User explicitly requires full F16 DAC tensor/configuration precision: activations, convolution inputs/weights, biases, SnakeBeta parameters, residual/skip tensors, intermediate maps, im2col/columns/scratch activation buffers and streaming state all F16.
- No F32 bias/configuration tensor or F32 activation/intermediate/state fallback is allowed inside DAC.
- Exactly one F32→F16 conversion at DAC entry and one F16→F32 waveform conversion at DAC exit are allowed; the latter is outside DAC.
- Accumulator precision is tracked separately. Do not silently call F32 accumulation "F16 arithmetic"; inspect actual kernel behavior. If true F16 accumulation is unavailable/unsafe, report the exact limitation rather than weakening the full-F16 tensor contract.
- Updated detailed contract: `experiments/DAC-F16-activations-implementation-plan.md` on branch `experiment/dac-f16-activations-2026-12-23`, commit `347f88bfb50e21965d096ad1564e03191cb748a8`.
