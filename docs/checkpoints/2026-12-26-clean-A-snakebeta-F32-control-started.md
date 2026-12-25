# Checkpoint — clean A / SnakeBeta F32 control measurement started (2026-12-26)

## Decision and active task

Work is beginning on a fresh control measurement using the clean configuration A build, with SnakeBeta explicitly confirmed as F32. The purpose is to obtain a trustworthy clean-A RTF reference and archive it, then close the current SnakeBeta precision detour rather than continue debating F16.

## Frozen configuration

- Configuration A only: original DAC F32 weights and F32 calculations.
- DAC activations, intermediates and outputs remain F32.
- SnakeBeta must be explicitly F32 and verified by a runtime marker.
- Fixed 4 threads.
- No F16 switches, no SBON/SBOFF comparison, and no unrelated optimizations in this measurement.
- Keep model, speaker, fixed text, seed, generation settings and logging mode identical.
- Use the phone cooler; stabilize thermals and record temperature/available clock or thermal state.
- Target: 10 valid syntheses.

## Required evidence

Before accepting results, record the exact source SHA, CI/build/artifact and APK identity. Preserve every raw log. Report all runs, native/app RTF, mean, median, spread, output duration, first-chunk latency, relevant DAC/Codec timings, quality/stability and thermal conditions. A crash, fallback, missing F32 marker or mismatched condition invalidates that run; it is not a performance result.

## Existing archive

The user already maintains a phone-side experimental archive with prior SnakeBeta-related folders and logs. The user is creating a separate folder for this clean build and its report. Do not create a competing folder tree, rename existing folders, or assume the physical archive has been inspected beyond the information the user supplied.

## Historical context — keep distinct

The prior configuration C log recorded SnakeBeta F32 mean RTF 3.072 and F16 mean RTF 3.380. This was inside the F16 tunnel, not clean configuration A. It suggests F16 was worse in that configuration, but it does not isolate conversion cost and must not be used as A's baseline. The immediate task is a clean F32 control measurement, not a new ON/OFF test.

The earlier proposed SBON/SBOFF experiment passport remains historical/planned context; its immediate priority is superseded by this control measurement. No runtime source change is part of this checkpoint.

## Next step

Prepare/verify the clean A build, confirm SnakeBeta F32 at runtime, then run the 10-synthesis control series and store the raw log in the user's new clean-build folder.
