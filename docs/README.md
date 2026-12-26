# BRAT AI documentation

This directory is the project knowledge base.

## Sections

- [Project status and canonical BRAT Voice checkpoint](PROJECT.md) — single cross-branch source of truth for current project state, decisions and next actions.
- [Activity journals](activity/) — automatically generated, separate Markdown journal for each Git branch.
- [GitHub events](activity/events.md) — pull request and issue lifecycle events recorded on `main`.
- [Architecture decisions](decisions/) — accepted and proposed technical decisions.
- [ADR template](decisions/ADR-TEMPLATE.md) — format for recording a decision.
- [Telegram publication workflow](../.github/workflows/telegram-publication.yml) — manually triggered publication of a repository-stored photo and formatted text to a selected forum topic.
- [Release publication workflow](../.github/workflows/publish-release.yml) — publishes a selected successful Android build as a GitHub Release and sends its APK plus full release notes to a Telegram forum topic.
- [Release 0.2.120 notes](publications/posts/release-v0.2.120.txt) — first complete release description and installation instructions.

## Documentation rules

1. Record verified behavior as implemented; keep proposals and future work separate.
2. Link entries to their source commits and pull requests whenever possible.
3. Keep branch activity in its own journal. Do not treat a branch journal as a substitute for the Git history.
4. Record PR and issue events in the central `main` event journal; never execute code from an external PR in this workflow.
5. Write meaningful architecture choices as ADRs, including alternatives, trade-offs, and verification criteria.
6. Update the project status when a meaningful feature is verified, not merely when code is proposed.
7. Never include secrets, tokens, signing credentials, or personal data in documentation.
8. Publish Telegram announcements only for meaningful milestones. Use the Telegram publication workflow for editorial posts and the release publication workflow for verified APK releases. The release workflow checks that the selected Android build succeeded, downloads its APK artifact, creates a GitHub Release, attaches the APK in Telegram, and sends the full description as one or more text messages to avoid Telegram's 1024-character document-caption limit. Store publication images under `docs/assets/publications/` and plain-text post bodies under `docs/publications/posts/`.
