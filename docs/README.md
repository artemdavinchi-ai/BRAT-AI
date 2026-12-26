# BRAT AI documentation

This directory is the project knowledge base. BRAT Voice engineering records are consolidated across development branches; no single branch name is treated as a mandatory home for all project history.

## BRAT Voice engineering documentation

- [Optimization Atlas](optimization/BRAT-Voice-Optimization-Atlas.md) — one catalogue of optimization technologies, experiments, results, evidence levels, decisions and next candidates.
- [Engineering History](history/BRAT-Voice-Engineering-History.md) — continuous chronological record. Append after every meaningful code change, build or test; never replace old entries.
- [Assistant Work Protocol](checkpoints/assistant-operating-memo-voice-optimization.md) — session recovery, experiment discipline, build invariants and documentation update procedure.
- [Project status](PROJECT.md) — concise overall project status and links to the engineering records.
- [Activity journals](activity/) — automatically generated per-branch source history; supporting evidence, not a substitute for the consolidated engineering history.
- [Checkpoints](checkpoints/) — preserved historical snapshots and handoffs. They remain source material; do not create competing copies of the global history.
- [Baselines](baselines/) — immutable source/build/benchmark passports where provenance is verified.
- [Experiments](experiments/) — experiment-specific protocols and reports.

## Documentation architecture

1. The **Atlas** answers: what technologies have we considered or tested, what happened, what is the current status, and what should not be repeated.
2. The **Engineering History** answers: what happened, in what order, with which source/build/logs, what we concluded and why.
3. The **Assistant Work Protocol** answers: how to resume work after a break and how to keep the first two documents correct.
4. Experiment branches retain code and their own raw reports. The consolidated Atlas and History are updated from evidence across all branches.
5. No requirement exists that all documentation must be committed to `main`. Use the documentation work branch and repository workflow appropriate to the task. Do not copy the full global checkpoint into every experiment branch.
6. Preserve original activity logs, raw benchmark logs, old checkpoints and experiment passports. Correct mistakes by adding explicit corrections; never silently erase the provenance.
7. Distinguish proposed, implemented, compiled, CI-passed, artifact-created, device-tested, runtime-path-verified and performance-proven.
8. Every BRAT Voice build must preserve the DETAILED/SUMMARY diagnostic journal and one final dump at session end only.
9. Never include secrets, tokens, signing credentials or personal data in documentation.
