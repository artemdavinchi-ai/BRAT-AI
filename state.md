# BRAT Voice — current state

**Corrected:** 2026-12-25  
**Checkpoint/documentation branch:** `checkpoint/voice-f32-baseline-2026-12-23`  
**Performance reference A (original DAC F32):** candidate source `78fd4dbc32362285a06e9f43ac4b229369c0423e`  
**Weight-only experiment B:** `83933af97dfc08cbf531f17e2226d507cbb2df2f`  
**F16 tunnel experiment C:** `a3556d5ef58c4d16784ab067fec7a86496a3f3d8`

> **Correction:** the previous checkpoint incorrectly called commit `83933af` the legacy DAC F32 baseline. That commit is configuration B (F16 DAC convolution weights with F32 activations/intermediates). It is not the original F32 baseline. The previous “golden baseline” passport and preservation branch therefore archive B, not A. See the chronology correction checkpoint and corrected passport before using any branch or artifact as a source reference.

## Current operating decision

**Performance reference A is the original all-F32 DAC path.** Preserve it as the reference for future optimization comparisons. The best recorded user run is session `6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d`, run #7 / epoch `1797787884`: about 1,255–1,310 ms to produce 640 ms of audio (RTF approximately 1.96–1.98), with 4 threads, `arm_dotprod=1`, `experimentalArmF16F32=true`, and four Codec threads. The profiler summary identifies all 26 DAC Conv2D operations as F32.

The candidate source recorded for the best-build line is `78fd4dbc32362285a06e9f43ac4b229369c0423e` on `feature/brat-resource-orchestrator`; CI #200 / run `50558694738` succeeded for that exact SHA. **Provenance caveat:** the historical `6d9ef5ac` JSONL does not embed Git SHA, app version or CI run ID. The session's exact binary-to-commit mapping is therefore not cryptographically proven. Keep the measured session and the candidate source association distinct.

## DAC precision chronology

### A — original DAC F32 performance reference
- Candidate source: `78fd4dbc32362285a06e9f43ac4b229369c0423e`; CI #200 / run `50558694738`, success.
- Branch at build: `feature/brat-resource-orchestrator`; installable release line was later preserved in `release/qwen-best-rtf-installable-1138`.
- Best recorded run: session `6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d`, run #7, approximately 1.96–1.98 RTF for 640 ms audio.
- 4 threads; `arm_dotprod=1`; `experimentalArmF16F32=true`; Codec thread count 4.
- All 26 DAC Conv2D operations reported F32 in the contemporaneous analysis.
- Do not claim exact APK provenance for the 6d9 session: the JSONL does not contain a Git SHA/build identity.
- This is the performance reference the user meant by the “golden middle”, not the later 2.699 RTF weight-only build.

### B — DAC F16 weights / F32 activations (weight-storage experiment)
- Source commit: `83933af97dfc08cbf531f17e2226d507cbb2df2f`; CI #429 / run `51177239524`, success.
- All 30 expected DAC convolution kernel weights were targeted for F16 storage; activations/intermediates and outputs/accumulation remained F32 where required.
- 4-thread series: 10 syntheses, mean app RTF **2.699**, median 2.695, mean duration 10.150 s.
- 8-thread series: 10 syntheses, mean app RTF **3.111**, median 3.029, mean duration 11.697 s.
- This is a within-B 4T/8T comparison, not a clean A-vs-B test. Do not claim B improved performance over A.
- The logs did not contain the expected 30/30 `[BRAT_DAC_WEIGHT]` markers. Operation-level F16×F32→F32 evidence exists, but do not claim all weight loads were runtime-marker verified.
- Keep B as a separate weight-storage experiment, not the golden performance reference.

### C — F16 DAC tunnel / activation-intermediate experiment
- Tested source commit: `a3556d5ef58c4d16784ab067fec7a86496a3f3d8`; CI #463 / run `51211801883`, success.
- The attempted F16 path used F16 operands/scratch with F32 accumulation/widening regions and explicit F32 matmul boundaries; it was not a uniformly native-F16 arithmetic graph.
- DAC F16 + SnakeBeta F32: mean app RTF **3.072**; mean duration 11,551 ms; first chunk 691 ms; summed Conv2D profile ~6,408 ms.
- DAC F16 + SnakeBeta F16: mean app RTF **3.380**; mean duration 12,711 ms; first chunk 704 ms; summed Conv2D profile ~6,991 ms.
- SnakeBeta F16 was about 10% slower than SnakeBeta F32 within the same build.
- Do not attribute all A-to-C differences solely to the tunnel: the commits differ materially. The experiment is not promoted; pause further full-F16 DAC work.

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
