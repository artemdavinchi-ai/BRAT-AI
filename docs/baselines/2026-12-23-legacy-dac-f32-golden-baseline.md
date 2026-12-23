# BRAT Voice — Golden Baseline: legacy DAC F32

**Status:** frozen known-good reference configuration  
**Recorded:** 2026-12-23  
**Do not overwrite or retarget this baseline branch.** New work must branch from its source commit or compare against it.

## Immutable source checkpoint

- Repository: `artemdavinchi-ai/BRAT-AI`
- Source commit: `83933af97dfc08cbf531f17e2226d507cbb2df2f`
- Source branch at build time: `diagnostics/qwen-current-max-journal-1140`
- Preservation branch: `baseline/dac-f32-known-good-2026-12-23`
- GitHub Actions workflow: **BRAT Voice System CI**
- Workflow run: [#429](https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51177239524)
- Run ID: `51177239524`
- CI result: `completed / success`
- Release APK artifact: [brat-voice-release-apk](https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51177239524/artifacts/17598201029)
- Artifact ID: `17598201029`
- Artifact ZIP size: `2,945,044` bytes
- Artifact ZIP SHA-256: `53022cd37e8a4049a732138f75ec5b92ff631a58ce6bfaf7b5aabd4ef023430d`
- Extracted APK: `app-release.apk`, `4,787,427` bytes
- APK SHA-256: `4df7434a81638ca62f362d67708269632eba52dade65338c87d2e72fa35988ac`
- Artifact retention expires: **2027-01-05 21:44:52 UTC**. The APK has also been downloaded and separately preserved in the active ChatGPT session as `/mnt/data/brat_f32_baseline/app-release.apk`; see the companion ZIP `/mnt/data/BRAT-F32-baseline-build-429.zip`.

## Build identity and environment

- Application ID: `com.bratai.assistant`
- Version name: `0.3.5.10.0`
- Version code: `1142`
- ABI: `arm64-v8a`
- Build type: signed Release APK
- Device used for the benchmark: Xiaomi POCO X7 Pro (rodin), MediaTek Dimensity 8400-Ultra, Android 17 / API 37
- Model: Qwen3-TTS 0.6B
- CPU threads: **4**
- Input: fixed text, fixed seed `42`
- Diagnostic mode: full diagnostics

## Frozen mathematical path

This is the **legacy DAC F32 path** from the source commit above. It is the known-good mathematical baseline for future BRAT Voice optimization work.

- Do not silently replace it with the newer DAC F16 conversion/tunnel implementation.
- Do not reinterpret `snakeBetaPrecision=F32` as proof of DAC Conv2D F32 in later builds; those are separate precision controls.
- Preserve the exact source commit and binary hashes above. Any new implementation must be tested as a separate configuration against this baseline.
- This baseline is a reference point, not a claim that F32 is universally optimal for every future subsystem.

## Recorded benchmark result

The original JSONL run contains 10 synthesis runs under the conditions above.

- Mean app RTF: **2.699**
- Mean sum of DAC Conv2D profiler times per synthesis: **~5,283 ms**
- DAC Conv2D calls per synthesis: **208**
- DAC MUL_MAT calls per synthesis: **32**
- DAC COL2IM_1D calls per synthesis: **32**

These values are retained as the recorded reference measurements. They are not a guarantee of identical timing across thermal state, OS load, device temperature, or future builds.

## Interpretation and known limitations

- The source checkpoint and CI artifact provenance are verified.
- CI successfully ran the unit-test gate and assembled/uploaded the signed Release APK.
- The APK was extracted from the workflow artifact and its SHA-256 was calculated.
- The 10-run benchmark values are taken from the supplied historical JSONL analysis.
- Do not claim a fresh install/runtime test of this recovered APK unless separately performed.
- GitHub Actions artifacts expire; their links are not the sole preservation mechanism. Keep the APK and ZIP copies, hashes, source commit, and this document together.

## Rules for future optimization work

1. Treat this exact source commit and APK as the golden baseline.
2. Keep the baseline immutable. Never amend, force-move, or repurpose the preservation branch.
3. Evaluate new technologies and configurations independently against the baseline.
4. Save each successful configuration with its own source commit, binary, complete test log, environment, settings, and hashes.
5. If an optimization conflicts with the baseline math, isolate that conflict and test alternatives only for that optimization. Do not destabilize the baseline to accommodate it.
6. A configuration becomes a new candidate only after measured performance, playback integrity, stability, and audio quality are recorded.


## Archived original benchmark log

- The original `scrin/DAC 16 in 32 4×8.jsonl` was copied into this baseline branch.
- Original Git blob SHA-1: `6efcd0a52816d3c4658566aa9978179250128ea0`.
- Size: 3,825,494 UTF-8 characters / 7,368 lines.
- To keep each GitHub contents upload safely below size limits, the log is stored as nine newline-boundary chunks under `baselines/2026-12-23-legacy-dac-f32/`.
- See [benchmark-log.index.md](../../baselines/2026-12-23-legacy-dac-f32/benchmark-log.index.md) for exact reconstruction order and provenance.

## Binary preservation status

- Original signed APK was recovered from Actions artifact 17598201029 and its SHA-256 verified locally.
- The first branch-scoped Actions attempt downloaded the original artifact and passed SHA-256 verification, but its final commit step failed; the APK is **not yet present in the Git branch**.
- The workflow was corrected to force-add the APK (repository ignore rules may exclude APK files), but a successful retry and committed file have not yet been verified.
- The original Actions artifact remains available until 2027-01-05 21:44:52 UTC. Do not call the binary permanently archived in Git until the APK exists at the branch path and its hash is rechecked.
