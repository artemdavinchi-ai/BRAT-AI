# BRAT AI — project status

Last updated: 2026-12-26

## BRAT Voice — current engineering position

The active BRAT Voice optimization target is streaming PCM production with Qwen3-TTS 0.6B CustomVoice Q4_K_M on POCO X7 Pro / Dimensity 8400-Ultra / Android 17.

- Primary objective: reduce mathematical PCM-production time, measured by native/app RTF and stage/kernel timings.
- Default CPU configuration: 4 threads.
- AudioTrack start threshold: 400 ms, frozen during compute experiments.
- Every build must retain the detailed diagnostic journal, user-selectable DETAILED/SUMMARY mode, and a single final dump at the end of the session.
- ARM F16F32 runtime switch showed no stable end-to-end gain and must not be reintroduced without a new kernel hypothesis.
- DAC F16 weights + F32 compute and the attempted F16 convolution tunnel have not produced a proven speed improvement.
- Q8 Conv2D test did not reach runtime conversion of its 26 weights; it is not a negative performance result.
- Config-A SnakeBeta ON/OFF series did not establish a repeatable winner.
- The 1148 thermal rebuild CI attempt was cancelled; no successful APK is confirmed.

See the [Optimization Atlas](optimization/BRAT-Voice-Optimization-Atlas.md) for all technologies and decisions, the [Engineering History](history/BRAT-Voice-Engineering-History.md) for chronology and provenance, and the [Assistant Work Protocol](checkpoints/assistant-operating-memo-voice-optimization.md) for session recovery and mandatory rules.

## Other verified capabilities

- Voice input through Android SpeechRecognizer and spoken responses through Android TextToSpeech.
- Voice-command app launching for Telegram, Spotify and TikTok through the shared OpenApp mechanism.
- Basic media transport controls via Android media key events.
- Local long-term memory persisted across app restart in build 103.
- GitHub Actions for Android unit tests and signed Release APK assembly.
- Telegram build notifications and publication workflows are present; release publication must be distinguished from an end-to-end verified release.

## Boundaries

- Command understanding outside the Qwen voice work remains partly rule-based; do not describe the whole assistant as a finished general-purpose LLM.
- Always-on wake-word activation, full autonomous notification reading, broad messaging actions, and richer integrations remain separate roadmap work unless independently verified.
