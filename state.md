

## Permanent build invariant — diagnostic journal (2026-12-26)

**Every BRAT Voice build must include the diagnostic journal infrastructure.** It is part of the permanent build baseline, not an optional experiment-only feature.

Required behavior in every build:
- A runtime/user-selectable diagnostics detail mode: **DETAILED** and **SUMMARY/NON-DETAILED**.
- The detailed journal capability must remain present even when SUMMARY is selected; SUMMARY is a mode, not a separate stripped build.
- Event accumulation must not trigger repeated full journal dumps during synthesis. The full/final dump is emitted **once, at the end of the run/session**, after the relevant work has completed.
- Preserve the final-dump boundary and mode switch across branches, rebases, cherry-picks, version bumps, and new experiment builds.
- Benchmark reports must record which diagnostics mode was used. Compare performance only across matched modes; do not silently mix DETAILED and SUMMARY runs.
- Any deliberate change to journal behavior requires explicit user approval, a documented reason, and a controlled comparison. Never remove the journal or its detail switch as incidental cleanup.

**Build gate:** before declaring any new APK ready, verify in source and in the produced artifact that (1) the detail selector exists, (2) both modes work, (3) the final dump occurs only at the end, and (4) no per-event/per-chunk full dump has reappeared. If any check is unverified, report it as unverified; do not claim the journal is present/restored.
