# Checkpoint — BRAT Voice chronology correction

**Date:** 2026-12-26  
**Branch:** `docs/voice-optimization-atlas-2026-12-26`  
**Purpose:** correct the chronology and configuration labels for the pre-DAC base, DAC weight experiment, and failed full-F16 tunnel.

## Corrected chronology

### Stage 0 — clean pre-DAC base
- This was the clean working build after the decision to abandon the experimental ARM runtime switch and return to stock GGML, and before the DAC convolution/weight/tunnel experiments.
- The user recalls this build as the best RTF result, below 2.0.
- Its exact commit, APK/build identity, and matching raw measurement have **not yet been recovered**. Do not assign it the 2.087 result, H-6d, or commit 78fd without evidence.
- This is the original performance starting point from which the later DAC experiments grew. It is not configuration A.

### Stage 1 — configuration A: F16 DAC weights, F32 computation
- The user's corrected recollection defines A as **F16 DAC weights with F32 mathematics/computation** (F32 activations/intermediates/compute path).
- The F16 weights were converted for F32 computation; this conversion cost time.
- Compared with the clean pre-DAC build, the user's recollection is that end-to-end RTF rose into roughly the 2.2–2.5 range. This range is recollection, not a verified exact benchmark.
- A also reduced memory use. The precise reason it was retained as the working configuration is not confirmed; memory savings are a possible reason, not an established decision record.
- Existing documentation that labels A as original all-F32 DAC is superseded and must not be used.

### Stage 2 — attempted full-F16 tunnel
- The next attempt was to move the wider DAC tunnel to F16.
- GGML MatMul continued to use an F32 computation path / F32 conversion boundary, so the intended native-F16 tunnel was not achieved.
- The full-F16 tunnel was abandoned. The DAC format experiments were considered complete and archived; do not reopen or repeat them unless explicitly requested.
- The user's recollection is that the working configuration was rolled back to A after the failed tunnel. The exact final checkpoint/commit for that rollback still needs confirmation from the DAC archive and Git history.

## Results and identities that must remain distinct

- **Pre-DAC clean base:** recalled best RTF below 2.0; exact identity unresolved.
- **2.087 run:** explicitly belongs to an older build that still contained the ARM runtime switch and had no detailed journal. It predates the later full-math DAC testing. It is not proven to be the clean post-switch-removal base.
- **78fd4dbc32362285a06e9f43ac4b229369c0423e / CI #200:** previously accepted reference with native RTF 2.217 / app RTF 2.235 / first chunk 509 ms. Do not relabel it as the verified pre-DAC below-2 build.
- **H-6d session:** session 6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d has whole-session native RTF 2.481 / app RTF 2.532 for 3.76 s output. The often-cited 1.96–1.98 was chunk cadence versus production interval, not whole-session RTF. Do not use H-6d as proof of the pre-DAC below-2 build.
- **Existing B/C labels and commit associations:** retain as historical labels only where their underlying reports support them. They do not override the user's corrected A definition.

## Operating consequences

1. Treat the clean pre-DAC build as the original performance reference, but mark its exact source/build identity unresolved.
2. Treat A as F16 DAC weights + F32 computation. Do not describe A as all-F32 DAC.
3. Treat the full-F16 tunnel as a completed, failed experiment, not an open task.
4. Do not ask the user to repeat completed DAC format experiments.
5. Before assigning exact SHAs or changing build-source recommendations, reconcile the DAC archive, experiment reports, and Git history.
6. Keep the current active experiment separate from this historical correction; this checkpoint changes documentation/labels only, not runtime code.



## Added checkpoint — SB-CROSS-BASELINE

On 2026-12-26 the user approved a new two-phase SnakeBeta comparison. The clean best-RTF build from the latest successful run is currently installed. Configuration A (F16 DAC weights + F32 computation) was the previous installed build and is to be restored independently for Phase 2.

- Phase 1: instrument the clean base with only the SB ON/OFF switch and runtime path proof; test OFF/ON; save a separate report.
- Phase 2: start from the exact A source/build, port the same isolated switch, test OFF/ON; save a separate report.
- Phase 3: compare each base's SB delta, then compare deltas across bases.
- Keep user-side folders, raw logs and reports separate for the two bases.
- Verify exact SHA/CI/artifact/APK provenance before patching. Four threads default. No unrelated changes. This checkpoint is a plan, not a record of completed SB measurements.

Full protocol and proposed folder tree: [SB-CROSS-BASELINE-2026-12-26.md](../experiments/SB-CROSS-BASELINE-2026-12-26.md).
