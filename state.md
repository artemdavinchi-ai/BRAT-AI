# BRAT Voice — current state

**Updated:** 2026-12-23  
**Working implementation branch:** `optimization/dac-f16-implementation-2026-12-23`  
**Parent experiment branch:** `optimization/dac-f16-full-v2-2026-12-23`  
**Built source commit:** `96c1ee597a5970106601824a91e1bcf50e2474eb`  
**Current task:** DAC F16 convolution path; F32 matmul unchanged; SnakeBeta F32/F16 matched switch.

## Active implementation — DAC F16 / F32 matmul

### Precision contract

- DAC convolution activations, convolution weights, biases, residual/skip tensors, Conv2D im2col scratch, outputs and streaming contexts/carries/state are F16.
- Regular Conv2D uses F16 activation and weight operands plus F16 im2col. Its internal contraction accumulates in F32 and writes the result back to F16. Never describe this as F16 accumulation.
- `GGML_OP_MUL_MAT` remains unchanged and F32. ConvTranspose widens F16 activations at the matmul boundary, performs F32 matmul and F32 col2im accumulation, then narrows to F16 before convolution-side bias/carry/residual operations.
- DAC entry is F32→F16; final waveform output is F16→F32.
- Streaming DAC state is F16. Reset zeroing is byte-size/type-safe.
- No general matmul implementation was converted to F16.

### SnakeBeta switch

- Added `QwenSnakeBetaPrecision.F32/F16` to runtime configuration.
- Added a F32/F16 toggle to the Qwen runtime smoke-test panel. The selection is frozen while the model is loaded; release and reload to change.
- JNI passes the selection to native loading through `BRAT_DAC_SNAKEBETA`.
- `SYNTHESIS_STARTED` diagnostics include `snakeBetaPrecision`; native load emits `[BRAT_DAC_PRECISION]`.
- F32 is the reference mode. The F16 activation is widened and narrowed around each of the 29 SnakeBeta sites: 58 explicit casts per complete graph.
- F16 mode stores SnakeBeta parameters as F16 and keeps tensor I/O F16. Generic CPU primitives still use F32 internal intermediates and round back to F16 per operation. This is not a claim of native hardware-F16 arithmetic.
- SnakeBeta comparison is part of the same DAC convolution experiment, not a separate workstream.

### Implementation files

- `app/src/main/cpp/apply_dac_f16.cmake` — configure-time patch for pinned Qwen/GGML sources.
- `app/src/main/cpp/CMakeLists.txt` — enables the DAC patch after the existing diagnostics patch.
- `app/src/main/java/com/bratai/assistant/Qwen3TtsRuntimeConfiguration.kt` — precision selector.
- `app/src/main/java/com/bratai/assistant/QwenNativeApi.kt`, `Qwen3TtsRuntime.kt`, `qwen_jni.cpp` — mode propagation.
- `app/src/main/java/com/bratai/assistant/QwenRuntimeSmokeTestPanel.kt` — test switch and per-synthesis mode record.

Pinned sources:
- Qwen: `ServeurpersoCom/qwentts.cpp@f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`
- GGML: `ServeurpersoCom/ggml@9b044a1dabb929ba14444fab3fdff5ddebe067ee`

## Verified build — APK 1142

- CI workflow run **#456**, run ID `51196711020`: **SUCCESS**.
- Built source commit: `96c1ee597a5970106601824a91e1bcf50e2474eb`.
- VersionName `0.3.5.10.0`, versionCode `1142`.
- Artifact `brat-voice-release-apk`, ID `17606366270`, 2,948,513 bytes.
- Artifact ZIP SHA-256: `20ea8c4506fb3538f5284f6408421aa77fa906b12229bf3f3bdddfbb2a84ea95`.
- APK size: 4,791,107 bytes.
- APK SHA-256: `38cf1c966ccb1a6b8144d07b70fdd38227b4a0f8adb7a6503bd3e7b5b29a8d70`.
- APK embeds the exact revision in `META-INF/version-control-info.textproto`, contains `lib/arm64-v8a/libbrat_qwen.so`, and has an Android APK signing block.
- Run: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51196711020
- Artifact: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51196711020/artifacts/17606366270
- Checkpoint: `docs/checkpoints/2026-12-23-dac-f16-convolution-build-checkpoint.md`

## Not yet proven

- APK 1142 has not yet been installed and tested on the POCO.
- No on-device log has yet confirmed every expected tensor type and conversion count.
- No matched SnakeBeta F32/F16 RTF, first-chunk, DAC timing or audio-quality results exist yet.
- CI success proves build/test/artifact provenance, not runtime correctness or performance.

## Next actions

1. Install APK 1142 on POCO.
2. Confirm `[BRAT_DAC_PRECISION]`, the selected `snakeBetaPrecision` on each `SYNTHESIS_STARTED`, and actual F16/F32 operation boundaries.
3. Run matched F32/F16 SnakeBeta tests at the established 4-thread setting with identical model, text, voice, seed, sampling, diagnostics and playback settings.
4. Record RTF, first chunk, DAC/Codec timing, conversion counts, NaN/Inf/clipping, playback integrity and audio-quality observations.
5. Update the checkpoint with device evidence before deciding whether to retain the optimization.

## Operating rules and documentation

- Four CPU threads remain the default for BRAT Voice optimization work. Test 8 threads only where thread count is a meaningful variable.
- Preserve the accepted B checkpoint branch `diagnostics/qwen-current-max-journal-1140` and commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`; do not rewrite it.
- `state.md` is the single current source of project state, active rules and next actions.
- For each optimization, record what changed, measured result, actual benefit, limitations and next possible action. Distinguish implemented, built, device-tested and performance-proven states.
- Do not infer native F16 arithmetic from F16 tensor storage. Record real operand, scratch, output and accumulator types.
- Keep SnakeBeta F32/F16 as a simple switch and matched comparison inside the DAC convolution campaign.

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
