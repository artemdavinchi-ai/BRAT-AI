

## Mandatory inherited build infrastructure — diagnostic journal

Both Phase 1 and Phase 2 builds must retain the permanent BRAT Voice diagnostic journal system. This is not an optional part of the SB experiment and must not be removed while adding the SB switch.

- Keep the runtime/user-selectable **DETAILED / SUMMARY (non-detailed)** journal mode in both builds.
- Keep the detailed-journal implementation present in both modes; SUMMARY is only a logging-detail selection.
- Preserve the behavior where the full/final dump is emitted **only once at the end of the run/session**, not repeatedly during synthesis or after each chunk/event.
- Record the selected journal mode in every run and report. ON/OFF comparisons must use matched journal modes; do not compare a DETAILED SB-ON run against a SUMMARY SB-OFF run as if logging overhead were controlled.
- Before installing either SB build, verify the selector, both mode behaviors, and end-only final dump in source and artifact. If the existing implementation cannot be proven to survive the patch, stop and restore it before benchmarking.
