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
