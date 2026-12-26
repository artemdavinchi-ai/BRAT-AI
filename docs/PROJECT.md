# BRAT AI — project status

Last updated: 2026-12-01

## Verified capabilities

Based on the development history and device checks available at the time of this update:

- Voice input through Android SpeechRecognizer, initiated from the app's "Говорить" control, and spoken responses through Android TextToSpeech.
- Voice-command app launching for Telegram, Spotify, and TikTok through the shared OpenApp mechanism. TikTok launch was added and manually verified on device in build 120.
- Basic media transport controls: play/resume, pause, next, previous, and stop, dispatched through Android media key events. Compatibility depends on the active media application; Spotify has been used for verification.
- Long-term user facts stored locally using SharedPreferences, with extraction and query components. Persistence across an app restart was tested in build 103.
- Simple time queries, repeat-previous-phrase handling, and clarification for ambiguous music intent are implemented in the command parser.
- GitHub Actions workflow for Android unit tests and signed Release APK assembly.
- Telegram build notifications routed to the project's progress forum topic.
- Per-branch activity journaling and GitHub PR/issue event journaling workflows are implemented; PR/issue event behavior still requires a real event test.
- Telegram editorial publication workflow supports a repository-stored image and text file while preserving paragraph breaks.
- A release publication workflow is implemented to validate a successful Android build, retrieve its APK artifact, create a GitHub Release, and send the APK plus full release notes to a Telegram forum topic. This release workflow has not yet been executed end-to-end.

## Important implementation milestones

- Build 103: long-term memory was tested across an app restart.
- Build 111: build reports were successfully delivered to the Telegram progress topic.
- Build 120: TikTok voice-launch support was added; the user confirmed successful on-device launch tests.
- 2026-12-01: first release notes and the GitHub Release + Telegram APK publication workflow were added. End-to-end release publication is pending.

## Current boundaries

- Command understanding is currently rule-based; the app is not yet a general-purpose conversational LLM.
- Voice recognition is user-initiated through the app UI; always-on wake-word activation is not implemented.
- Long-term memory currently focuses on extracting, storing, and querying simple facts. Pronoun resolution and richer relationships between facts remain development priorities.
- Reading notifications, sending messages, phone-call actions, YouTube search/playback, weather, and full wearable integrations are future directions, not capabilities of this release.

## Next development priorities

1. Test the release workflow end-to-end using the successful build 120 artifact and the dedicated Telegram release topic.
2. Improve memory relations, pronoun resolution, and contextual follow-up questions.
3. Expand automated tests around command parsing and memory behavior.
4. Test the GitHub PR/issue event workflow with real events.
5. Keep architecture and technical decisions documented alongside code changes.

## Documentation integrity

This file distinguishes implemented behavior from tested behavior and future plans. A feature must not be described as newly verified unless it has actually been checked. Do not store API tokens, signing keys, passwords, or other secrets here.


---

# BRAT Voice — canonical working checkpoint

Last updated: 2026-12-26

> **This section is the single canonical cross-branch checkpoint for BRAT Voice.**
> It lives on the repository default branch, `main`, in `docs/PROJECT.md`.
> Update this section after every meaningful BRAT Voice session, regardless of which feature or experiment branch was used. Never create the only copy of the current project state in an experiment branch. Branch journals and experiment passports are supporting evidence only; they do not supersede this checkpoint.

## Current working position

- The next device test must start from the **clean F32 DAC-weight baseline**.
- Do not confuse that baseline with **Config A**, which used F16 DAC convolution weights and F32 computation/activations. F16 weights were converted to F32 for computation; the conversion overhead made the memory saving not worthwhile for the speed-focused path.
- The attempted fully-F16 tunnel was not achieved: GGML matrix multiplication remained on the F32 path.
- Decision: F16 DAC weights are rejected for the speed-focused configuration. Preserve Config A code, logs and reports as historical evidence; do not silently relabel or delete them.
- The recent Config A temperature-contaminated run reached approximately 42 °C after the USB-powered cooler was disconnected for charging. Its RTF regression is not a clean comparison and must not be used as the clean-F32 baseline.
- SnakeBeta ON/OFF on Config A showed a small, variable difference of roughly 1–3%; this does not establish a stable speedup. Compatibility/audio-quality conclusions remain inconclusive.
- Permanent diagnostics requirement: every build retains the FULL/SUMMARY journal selector and detailed journal capability; emit one final dump at session end only. Do not remove or redesign this infrastructure as an optimization shortcut.

## Latest build / thermal-check preparation

- Working branch: `experiment/sb-cross-baseline-clean-1145-2026-12-26`.
- Version-only commit: `148f95cc126a1930123ffe180d4d2b1f74da8ac5`.
- Parent: `a25cde9ebd73ab75eaef83bb2d9cdff193757121`.
- Intended change in that commit: only `app/build.gradle.kts`, versionCode 1146 → **1148**, versionName `0.3.5.10.4` → **`0.3.5.10.6`**. No compute/kernel/runtime configuration changes were intended.
- User requested this rebuild to install over the currently installed version 1146 and rerun a thermal-impact check on the clean F32 baseline.
- Voice CI run #477, ID `51868456480`: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51868456480
- Attempt 1 was cancelled before the assemble/upload step. The cancelled job was explicitly re-run; attempt 2 was queued when last checked. **Do not claim the APK exists until CI succeeds and the artifact is verified.**
- The Config A + SnakeBeta test APK was version 1147 and is a separate experiment build. Do not mistake it for the clean F32 rebuild.

## Thermal test protocol

Keep fixed: APK/commit, model files, speaker, text, seed, four CPU threads, diagnostic mode, and SnakeBeta state. Record device temperature before/after each run, cooler connection, charging state, native/app RTF, total synthesis time, audio duration, first-chunk latency, Talker/CodePredictor/CodecDecode/DAC timings, FULL/SUMMARY mode, underruns/starvation and dropped journal events.

Do not infer a SnakeBeta effect from runs where temperature or charging/cooler conditions differ. Save the raw JSONL log and report per-run values, median and spread. Keep the clean F32 thermal series separate from Config A.

## Optimization plan after the thermal baseline

Proceed one technology at a time, with repeated matched runs and a fixed baseline:

1. **MATH track:** profile and optimize Talker, CodePredictor, Codec/DAC and heavy GGML operations (including the operations shown by profiling to dominate).
2. **CPU track:** investigate thread placement across CPU clusters, core contention, scheduling and thermal behavior.

Four threads remain the default. Do not introduce unrelated changes into a test series. Preserve exact commit, APK/version, model, text/seed, runtime settings, temperatures and raw logs for every comparison.

## Cross-branch documentation rules

1. `docs/PROJECT.md` on `main` is the canonical current state for the whole BRAT Voice project.
2. At the start of a new session, read this canonical section first, then inspect the active branch and its experiment passport/journal.
3. At the end of a session, update this canonical section on `main` with verified decisions, current branch/commit/build status, unresolved questions and next action.
4. Experiment branches may contain their own experiment passports, raw logs and implementation notes. They must not be treated as the only or authoritative current project checkpoint.
5. If an experiment changes the accepted baseline or a project-wide decision, update this canonical section immediately; do not wait for the experiment branch to become the next working branch.
6. Never merge an experiment branch into `main` merely to move documentation. Update the canonical documentation independently, without importing unreviewed experiment code.
7. Clearly distinguish verified facts, user-reported observations, hypotheses and pending CI/artifact/device verification.
