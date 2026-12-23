# BRAT Voice — current state

**Updated:** 2026-12-23  
**Checkpoint branch:** `checkpoint/voice-f32-baseline-2026-12-23`  
**Checkpoint source commit:** `a3556d5ef58c4d16784ab067fec7a86496a3f3d8`  
**Known-good DAC baseline:** legacy F32 at `83933af97dfc08cbf531f17e2226d507cbb2df2f`  
**Baseline preservation branch:** `baseline/dac-f32-known-good-2026-12-23`

## Current operating decision

**Return to the legacy DAC F32 mathematical path as the active known-good baseline.** The experimental DAC F16/tunnel path is not promoted and must not replace the baseline. Do not continue changing DAC convolution mathematics merely to make the F16 path win.

The F32 baseline is the reference configuration for the next optimization work. New technologies are evaluated independently against it. A later optimization may use another precision or math path only within its own isolated experiment if evidence shows that is useful.

## DAC experiment result — 2026-12-23

### Known-good baseline A: legacy DAC F32
- Source commit: `83933af97dfc08cbf531f17e2226d507cbb2df2f`.
- Voice CI #429 / run ID `51177239524`: success; signed Release APK artifact ID `17598201029`.
- Device: POCO X7 Pro / rodin, MT6899, Android 17 / API 37.
- CPU threads: 4; Qwen3-TTS 0.6B; fixed text and seed 42.
- 10 syntheses; mean app RTF **2.699**; mean total DAC Conv2D profiler time **~5,283 ms** per synthesis.
- APK SHA-256: `4df7434a81638ca62f362d67708269632eba52dade65338c87d2e72fa35988ac`.
- Full preservation details and original log archive are in the baseline branch and its golden-baseline document.

### Experimental DAC F16/tunnel configuration
- Tested source commit: `a3556d5ef58c4d16784ab067fec7a86496a3f3d8`; CI run #463 / ID `51211801883`.
- Same device family, app version 1142, model, 4 CPU threads, fixed text and seed.
- The log contains two groups of five syntheses. Both groups use the experimental DAC F16 path; `snakeBetaPrecision` is a separate setting and does **not** mean DAC Conv2D precision.
- DAC F16 path + SnakeBeta F32: mean app RTF **3.072**; mean synthesis duration **11,551 ms**; mean first chunk **691 ms**; mean summed Conv2D profiler time **~6,408 ms**.
- DAC F16 path + SnakeBeta F16: mean app RTF **3.380**; mean synthesis duration **12,711 ms**; mean first chunk **704 ms**; mean summed Conv2D profiler time **~6,991 ms**.
- Within this same build, SnakeBeta F16 is slower than SnakeBeta F32: app RTF is about 10.0% higher and summed Conv2D profile time about 9.1% higher. Keep SnakeBeta F32 as the reference setting.
- Compared with the legacy F32 baseline, the experimental F16/tunnel configurations are slower in the recorded runs. This is an observed configuration-level regression, not a clean causal estimate of the F16 tunnel alone: the tested source commits are 69 commits apart and contain other changes.
- All 10 runs recorded PCM queue starvation / AudioTrack underrun events (5 per run). Track playback continuity separately from neural compute timing.

### Decision
- Legacy DAC F32 remains the active baseline.
- Experimental DAC F16/tunnel is classified **tested; slower in recorded comparison; not promoted**.
- Do not continue the DAC F16 activations (configuration C) workstream now. Keep it paused/isolated; do not merge it into the active baseline.
- Do not infer that F16 is universally bad. The result applies to this implementation/configuration and device/test conditions.

## Next optimization direction

The 55-item inventory is a catalogue, not a strict execution order. The primary objective is **accelerating PCM production by reducing the cost of the mathematical computations that generate PCM**. PCM starvation / AudioTrack underruns are symptoms to track separately; they do not establish that playback is the root bottleneck.

The next candidate must be selected from **MATH-01–11**, after checking the current source implementation, candidate status, and latest evidence. Do not pick a candidate by name alone. Keep DAC math and the legacy F32 baseline unchanged. CPU-01–07 is a separate category: consider thread count/affinity only when relevant to the selected math candidate. Do not redirect to PIPE/AUDIO based only on underruns.

See [the assistant operating memo](docs/checkpoints/assistant-operating-memo-voice-optimization.md) for the mandatory preflight, category boundaries, candidate-selection rules, matched-test requirements and measurement contract. The inventory remains a catalogue, not a fixed sequence.

## Operating rules and documentation

- Treat legacy DAC F32 at commit `83933af97dfc08cbf531f17e2226d507cbb2df2f` as the immutable mathematical reference.
- Preserve the baseline branch and binary; do not rewrite or repurpose it.
- One technology/change per experiment, with repeated matched tests against the baseline.
- Keep compute metrics (native/app RTF, kernel/stage time) separate from playback metrics (first chunk, queue wait, starvation, underrun, AudioTrack continuity).
- Record exact source commit, APK/artifact identity, device, model, text/seed, thread count, diagnostics mode, repeated-run statistics, quality and stability.
- Distinguish implemented, compiled, device-tested and performance-proven states.
- If an optimization conflicts with baseline math, isolate that conflict; do not alter the baseline to accommodate it.
- `state.md` is the current state and next-action source. Follow the [assistant operating memo](docs/checkpoints/assistant-operating-memo-voice-optimization.md); keep chronological inventory/audit separate. Add a checkpoint after meaningful work and every 2–4 hours of active work.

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


## Checkpoint — DAC F32 baseline restored as operating reference (2026-12-23)

- The previous next-action list for DAC C is superseded and paused.
- The old DAC F32 result is now the reference for future optimization comparisons.
- The experimental F16/tunnel result and its limitations are recorded above and in the optimization inventory.
- Next work must select and validate an independent MATH candidate to reduce PCM-generation compute cost. Do not change DAC F32. Keep PCM starvation/AudioTrack underruns as separately reported playback metrics; they do not redirect the primary objective to PIPE/AUDIO.
- The detailed working contract is in [assistant-operating-memo-voice-optimization.md](docs/checkpoints/assistant-operating-memo-voice-optimization.md).
