

## Permanent build invariant — diagnostic journal

Every BRAT Voice build must carry the detailed journal system as permanent infrastructure, not as an optional diagnostic experiment. Every build must retain a selectable **DETAILED / SUMMARY (non-detailed)** mode. SUMMARY must not mean the detailed-journal implementation has been removed. The full dump must be emitted once at the final end-of-run/session boundary only; do not restore repeated dumps during synthesis or per chunk/event. Preserve this across all branches, rebases, version bumps and experiment builds. Record the selected journal mode in every benchmark report and compare matched modes. Before any APK is called ready, verify the selector, both modes, and end-only final dump in source and artifact. If not verified, explicitly say so rather than claiming the journal is present.
