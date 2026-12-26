# BRAT Voice — current working state

**Updated:** 2026-12-26  
**Purpose:** compact entry point. The full record lives in the linked Atlas and Engineering History; do not turn this file into a competing long checkpoint.

## Read first after a break

1. [Assistant Work Protocol](docs/ASSISTANT_WORK_PROTOCOL.md)
2. [Optimization Atlas](docs/optimization/BRAT-Voice-Optimization-Atlas.md)
3. [Engineering History](docs/history/BRAT-Voice-Engineering-History.md), especially its final dated entries
4. The passport and activity report for the active experiment branch

## Current technical target

- Streaming Qwen3-TTS 0.6B CustomVoice Q4_K_M.
- Device: POCO X7 Pro / rodin / MT6899 Dimensity 8400-Ultra / Android 17 API 37.
- Objective: reduce mathematical PCM-production time, not blindly optimize playback.
- Default: 4 CPU threads.
- AudioTrack threshold: 400 ms, frozen during compute tests.
- Permanent build invariant: DETAILED/SUMMARY journal selector, detailed capability retained in both modes, one final dump at end of session only.

## Current verified decisions

- ARM F16F32 runtime switch: no stable end-to-end gain; removed. Do not reintroduce without a new kernel hypothesis.
- DAC F16 weights + F32 compute: no proven speed win; do not label commit 83933af as legacy DAC F32.
- F16 convolution tunnel: MatMul remained F32; full native-F16 tunnel not achieved. In the recorded C build, SB F16 RTF 3.380 vs SB F32 3.072.
- Q8 Conv2D: loader loaded 0 of 26 expected weights; test did not reach a performance measurement.
- Config-A SnakeBeta 5 OFF / 5 ON: about 1–3% variable difference; no robust winner.
- 78fd reference: native RTF 2.217 / app RTF 2.235 / first chunk 509 ms. Separate from the user's remembered pre-DAC <2.0 build, whose exact identity remains unresolved.
- RTF 2.087 belongs to an older build with ARM runtime switch and no detailed journal.
- H-6d session: native 2.481 / app 2.532; F16F32 and NEON SnakeBeta were active; 1.96–1.98 was chunk cadence, not whole-session RTF.
- CI #477 / run 51868456480 for version 1148 was cancelled; successful APK is not confirmed.

## Documentation rules

- The Atlas is the one technology/result catalogue.
- Engineering History is append-only chronology across branches.
- Assistant Work Protocol is the session-resume and build/test contract.
- Keep experiment-specific passports and raw logs in their source branches; link them from the consolidated records.
- No main-only rule. Do not copy a global checkpoint into every branch.
- Correct old errors explicitly; never silently erase history.
