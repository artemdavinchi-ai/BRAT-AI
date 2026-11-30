# BRAT AI — project status

Last updated: 2026-11-30

## Verified capabilities

Based on the development history available at the time this document was created:

- Voice input through Android SpeechRecognizer and spoken responses through Android TextToSpeech.
- Opening Telegram and Spotify through recognized voice commands.
- Basic media transport controls: play/pause, next, previous, and stop.
- Long-term user facts stored locally using SharedPreferences, with extraction and query components.
- GitHub Actions workflow for Android unit tests and signed Release APK assembly.
- Telegram notification from the Android build workflow, routed to the project's progress forum topic.

## Important implementation milestones

- Build 103: long-term memory was tested across an app restart.
- Build 111: build reports were successfully delivered to the Telegram progress topic.

## Next development priorities

1. Improve memory relations, pronoun resolution, and contextual follow-up questions.
2. Expand automated tests around command parsing and memory behavior.
3. Keep architecture and technical decisions documented alongside code changes.
4. Extend automation to document pull requests, issues, and verified release milestones.

## Documentation integrity

This file distinguishes reported and previously tested capabilities from future plans. A feature must be re-tested before being marked as newly verified. Do not store API tokens, signing keys, passwords, or other secrets here.
