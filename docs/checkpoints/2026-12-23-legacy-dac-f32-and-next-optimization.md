# Checkpoint — legacy DAC F32 baseline and next optimization direction

**Date:** 2026-12-23  
**Checkpoint branch:** `checkpoint/voice-f32-baseline-2026-12-23`  
**Checkpoint source:** `a3556d5ef58c4d16784ab067fec7a86496a3f3d8`  
**State update commit:** `4b6e3e2761b406493c60d69e8a4402486ef1da49`  
**Optimization inventory update:** `2528e25ba98e90531bb39a702f45947ffa22f44c` on `docs/comprehensive-audit-2026-12-22`

## Decision

The legacy DAC F32 path is the active known-good mathematical baseline. The DAC F16/tunnel experiment is not promoted. Do not keep changing DAC math to rescue that implementation. The follow-on full-F16 DAC activation/intermediate workstream is paused.

## Baseline A

- Source commit: `83933af97dfc08cbf531f17e2226d507cbb2df2f`
- CI #429 / run ID `51177239524`, success
- Signed APK artifact ID `17598201029`
- APK SHA-256: `4df7434a81638ca62f362d67708269632eba52dade65338c87d2e72fa35988ac`
- 4 CPU threads; 10 syntheses; mean app RTF 2.699; mean summed DAC Conv2D profiler time ~5,283 ms
- Original log is archived in nine newline-boundary chunks on `baseline/dac-f32-known-good-2026-12-23`.

## Experimental B — DAC F16/tunnel

- Source commit: `a3556d5ef58c4d16784ab067fec7a86496a3f3d8`
- CI #463 / run ID `51211801883`
- Log: `scrin/DAC 16 SB F32×F16 4×8.jsonl`
- Five runs each, both with DAC F16 path:
  - SnakeBeta F32: mean RTF 3.072; mean duration 11,551 ms; first chunk 691 ms; summed Conv2D profile ~6,408 ms.
  - SnakeBeta F16: mean RTF 3.380; mean duration 12,711 ms; first chunk 704 ms; summed Conv2D profile ~6,991 ms.
- SnakeBeta F16 is ~10.0% worse in mean RTF and ~9.1% worse in summed Conv2D profile time than SnakeBeta F32 within the same experimental build.
- The old/new source commits are 69 commits apart, so the baseline-to-experiment difference is a configuration-level regression, not a clean causal measurement of the tunnel alone.
- Five PCM starvation/underrun events per synthesis in all ten experimental runs.

## Next direction

The 55-item inventory is a catalogue, not a fixed sequence. The next practical candidate is to locate the repeated PCM queue starvation / AudioTrack underruns. Trace the existing bounded PCM queue, producer/handoff, AudioTrack startup/buffer thresholds and Codec/Talker overlap; select one isolated mechanism after the source is known. Keep DAC math and the F32 baseline unchanged during this work.

## References

- Current state: `state.md` in this checkpoint branch.
- Full inventory update: [docs/audits/2026-12-22-voice-optimization-inventory.md](https://github.com/artemdavinchi-ai/BRAT-AI/blob/docs/comprehensive-audit-2026-12-22/docs/audits/2026-12-22-voice-optimization-inventory.md)
- Golden baseline passport: [legacy DAC F32 baseline](https://github.com/artemdavinchi-ai/BRAT-AI/blob/baseline/dac-f32-known-good-2026-12-23/docs/baselines/2026-12-23-legacy-dac-f32-golden-baseline.md)
