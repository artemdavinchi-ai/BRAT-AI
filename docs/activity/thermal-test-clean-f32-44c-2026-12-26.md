# Clean F32 thermal test — 2026-12-26

## Result and user observation

The user confirms a performance regression when the POCO X7 Pro is hot. During this test the user-reported device temperature was approximately **44 °C**. The user also reports that the whole phone feels significantly worse at this temperature, not only BRAT Voice. This is recorded as a device-level thermal observation. The user's interpretation is a continuous temperature-dependent performance regression: as device temperature rises, performance degrades progressively and RTF rises; the effect is not expected to begin at one universal trigger temperature. System thermal management / frequency reduction is a plausible mechanism, but this JSONL does not contain thermal sensor readings, CPU frequencies, or throttle-state events. The exact curve and whether it is linear have not yet been measured.

The user further confirms that **there was no additional SnakeBeta-related regression at the elevated temperature** in their interpretation of the test. Preserve that as the user's observed conclusion, with the measurement caveat below.

## Build and test identity

- Device: Xiaomi POCO X7 Pro Global, model `2412DPC0AG`, device `rodin`, MT6899, Android 17 / API 37, arm64-v8a.
- App: BRAT Voice versionCode **1148**, versionName **0.3.5.10.6**, package `com.bratai.assistant`.
- Build branch: `experiment/sb-cross-baseline-clean-1145-2026-12-26`.
- Successful Voice CI: **#481**, run ID `51868999792`.
- CI run: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51868999792
- Artifact ID: `17881475077` (`brat-voice-release-apk`); ZIP SHA-256: `2db76b39d450fa42c2439e702c3549f91cb1fe66e7efe4c127217aa4ee7cb48c`.
- Successful build head: `14e9336043fadc1efbae29e6ba75e3e934060348`.
- Intended source change for the clean-base rebuild: version metadata only; no math/kernel/scheduling/model changes.
- Runtime model: `qwen3-tts-0.6b-customvoice-q4-k-m` (Q4_K_M).
- Requested CPU threads: **4**.
- Speaker: `ryan`; fixed seed **42**.
- Text: `Привет! Это проверка локального голоса БРАТ.`
- Streaming mode; experimental ARM F16F32 switch disabled.
- 20 completed syntheses: 5 per each of four blocks.
- Raw journal: [scrin/Claer build thermic.jsonl](https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/Claer%20build%20thermic.jsonl).

## Raw app RTF results

Values below are the 20 `STREAM_SYNTHESIS_COMPLETED` records in the linked journal. They are **app RTF**, not a cold-vs-hot delta.

| Journal mode | SnakeBeta | n | Mean app RTF | Median app RTF | Range | Mean first chunk |
|---|---:|---:|---:|---:|---:|---:|
| FULL | OFF | 5 | 2.3050 | 2.289 | 2.227–2.392 | 510 ms |
| FULL | ON | 5 | 2.5522 | 2.609 | 2.383–2.674 | 634 ms |
| SUMMARY | ON | 5 | 2.7868 | 2.748 | 2.586–3.030 | 690 ms |
| SUMMARY | OFF | 5 | 2.9506 | 2.965 | 2.693–3.098 | 746 ms |

The four blocks ran in this order: FULL/SB OFF → FULL/SB ON → SUMMARY/SB ON → SUMMARY/SB OFF. Therefore SB and journal mode are not fully counterbalanced, and temperature progression during the sequence is not instrumented in the file. The FULL block shows SB ON slower than OFF, while the SUMMARY block shows SB ON faster than OFF. Across all ten runs per SB state, mean app RTF is 2.6695 (ON) versus 2.6278 (OFF), only about 1.6% apart, but this pooled comparison is confounded by journal mode and block order. The raw file alone therefore does **not** isolate a causal SB effect or prove that SB is thermally neutral. Record the user's operational conclusion ("no additional SB regression observed at high temperature") separately from this limitation; do not silently turn it into a statistically proven result.

## Playback / continuity observations

- All 20 playback sessions reached `STREAM_PLAYBACK_COMPLETED`.
- The journal records 100 `PCM_QUEUE_STARVATION` events in total.
- Each of the 20 final playback records reports 5 queue-starvation events and 5 AudioTrack underruns.
- These are playback-continuity observations; they do not by themselves identify the PCM production bottleneck or explain the thermal RTF regression.

## Interpretation and decision

1. **Thermal regression:** accepted as a user-confirmed device observation. Interpret it as continuous temperature-dependent performance degradation, not a threshold event: there is no assumed universal temperature at which regression suddenly starts. Higher temperature is expected to progressively worsen performance and increase RTF. The user's illustrative estimates (about 26 °C / RTF below 2.0, 27 °C / ~2.01, 30 °C / ~2.1) are a hypothesis/example, not measurements recovered from this JSONL; do not fit or claim a linear coefficient from them.
2. **Scope:** the user's observation that the entire phone degrades at this temperature suggests a system-level thermal condition rather than a BRAT-only issue. The journal lacks thermal sensors / CPU frequency telemetry, so the exact mechanism is not proven by this file.
3. **SnakeBeta:** user reports no additional SB regression at high temperature. Keep this as the observed conclusion, but preserve the mixed per-mode RTF data and the confounding caveat above.
4. **Baseline integrity:** do not use this hot run as the normal-temperature clean F32 baseline. Keep the clean F32 configuration identity separate from Config A (F16 DAC weights + F32 compute).
5. **Next comparison:** characterize the continuous temperature-response curve using the same APK/configuration at several stabilized temperature points (not merely cool vs. hot), with repeated runs at each point and temperature/charging/cooler state recorded; CPU frequency/thermal status telemetry is desirable. Keep SB state and journal mode fixed. Do not search for a single 'throttling threshold'; estimate the RTF-versus-temperature relationship from measurements.

