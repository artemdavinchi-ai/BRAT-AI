# AUTHORITATIVE CORRECTION — 2026-12-22

This correction supersedes the mistaken "Pure C" claims throughout the older checkpoint below. Those claims were based on stale context and are wrong for the current task.

## The actual task and baseline

- There is **one current Qwen engine** in this work. Do not split it into competing engine/model lines or propose switching to another engine.
- The target is the **best working BRAT build already being used by the user**. The only task is to add a detailed diagnostic event journal to that same build.
- Confirmed baseline candidate from repository history: branch `feature/brat-resource-orchestrator`, commit `78fd4dbc32362285a06e9f43ac4b229369c0423e`. Treat this as the current best-build baseline unless repository evidence from the user's latest test explicitly supersedes it.
- The Q4_K_M model ID recorded in the catalog at that baseline (`qwen3-tts-0.6b-customvoice-q4-k-m`) is the engine/model configuration in use. It is **not** a wrong-target configuration for this task.
- The user explicitly instructed: forget the Pure branch and all alternate-engine framing. Do not inspect, build from, merge, or recommend `experiment/qwen-pure-c-engine` as part of this task.

## Diagnostic branch interpretation

- Branch `diagnostics/qwen-current-max-journal-1140` is based on the best-build/Q4_K_M line and is the branch containing the first journal implementation attempt.
- APK 1140 is therefore **not invalid because of a model mismatch**. It was built from the intended engine line. Its remaining status is: CI build succeeded, but diagnostic implementation caveats below still need code review and on-device validation before treating it as a valid FULL-vs-SUMMARY measurement tool.
- Do not tell the user that APK 1140 targets the wrong engine. Do not call it a Pure-vs-Q4 mismatch.
- Keep the diagnostic work isolated from main and from the best-build branch until the instrumentation is audited.

## Non-negotiable implementation constraints

1. Preserve the exact best-build engine, model, model assets, native source revision, compiler flags, kernels, sampling settings, thread policy and runtime behavior.
2. Add instrumentation only. No engine/model replacement or optimization changes in the same patch.
3. FULL and SUMMARY must run the same compute path and accumulate the same timing/counters. SUMMARY may suppress detailed event/text emission only.
4. Guard hot-path logging before allocating maps/strings. Do not format diagnostic text on compute threads in SUMMARY.
5. Keep JSON serialization/export and file I/O outside compute workers.
6. Measure observer cost separately: event count, dropped count, journal record time, native logging/counter overhead, serialization/export time, and total diagnostic overhead where measurable.
7. Audit the existing journal and audio pipeline before duplicating events. Cover Talker, Predictor, codec decode, convolution/operation timing, PCM production/handoff, AudioTrack writes/consumption, queue depth, TTFA, underruns/starvation, RTF, memory and device thermal/load conditions where available.
8. Do not change engine parameters between FULL and SUMMARY runs. Use the same binary/configuration and vary only diagnostic verbosity.
9. Do not claim APK 1140 has been installed or tested on the user's device; only CI success is recorded here.

## Existing evidence that remains valid

The analyzed JSONL and its four run metrics below remain useful as historical performance data. Its exact APK/source identity is not proven because the file contains no app version, Git SHA or CI run ID. Keep that provenance limitation explicit.

The previous section describing the 1140 branch's partial FULL/SUMMARY implementation and its caveats remains relevant. In particular, the suspected bug where SUMMARY gates `brat_conv_gather_us += ...` must be checked and fixed so timing accumulation is identical in both modes.

## Resume instruction

Resume from the best-build baseline `feature/brat-resource-orchestrator@78fd4dbc32362285a06e9f43ac4b229369c0423e`, inspect the current diagnostic branch against that baseline, and finish the journal implementation there. Do not create a new engine line. Do not use any Pure C branch or instructions below that say to do so.

---

# BRAT Qwen diagnostics — session checkpoint

**Checkpoint created:** 2026-12-22 (Europe/Amsterdam / repository timestamps UTC)  
**Purpose:** restore the exact technical context after the user temporarily leaves; preserve current repository state, test evidence, known mistakes, and the next safe actions.  
**Repository:** https://github.com/artemdavinchi-ai/BRAT-AI  
**Checkpoint branch:** `diagnostics/qwen-current-max-journal-1140`

> IMPORTANT: This checkpoint deliberately records a mistake made during this session. The diagnostic APK 1140 built successfully, but it was built from the Q4_K_M model line, NOT the Pure C configuration that must be used to reproduce the user's current/best test setup. Do not ask the user to install APK 1140 or use it for the intended comparison. The build is technically successful but is the wrong experimental target.

---

## 1. User's immediate request

The user wants a maximally detailed diagnostic journal for the exact Qwen build/configuration they have just tested, covering as much of the execution chain as possible:

- convolution/DAC operation timing;
- Talker and Code Predictor timing;
- production of PCM chunks;
- codec decode;
- handoff to the PCM accumulator;
- AudioTrack write/consumption and playback;
- CPU, memory, temperature/thermal state and other device conditions where available;
- queue depth, latency, starvation/underrun, dropped events;
- total RTF and stage-level timing;
- the overhead introduced by the journal itself.

The central hypothesis is that previous performance tests may have rejected real optimizations because detailed instrumentation/logging consumed enough CPU, memory bandwidth, synchronization and I/O to hide their gains. This is plausible, but **not yet proven**. We must separate measurement modes and measure the instrumentation tax rather than assume it.

The user then asked for a detailed repository checkpoint so that work can resume from this exact state after a break. This file is that checkpoint.

## 2. Most important correction: exact model/configuration mismatch

Two model lines exist and must not be conflated.

### Correct target for the user's current/best configuration

- Branch: `experiment/qwen-pure-c-engine`
- Branch tip at checkpoint: `3e879d61272c51a2f29a555dc9c98b88e9a81d5a`
- Parent immediately before the latest automated activity-documentation commit: `16100901b61a9751f52f76880cdb1516b805b78f`
- Model ID: `qwen3-tts-0.6b-customvoice-pure`
- Model version: `pure-ef339be-model-84120d348217`
- Pure C engine source pin in CMake: `ef339be58a778b062e1c14382347964552eae007`
- A second pinned dependency in CMake: `e0166008be8e466242aa76b2ff75ce3f0fbf574a` (inspect its declaration before assigning a name).
- Model package uses Qwen Safetensors files; main model SHA-256:
  `bc3c7e785eb961179c25450d1acff03f839e0002f2f3a5aeb67b5735c0fa2adb`
- Speech tokenizer SHA-256:
  `836b7b357f5ea43e889936a3709af68dfe3751881acefe4ecf0dbd30ba571258`
- Expected model sizes: main `1,811,626,576` bytes; speech tokenizer `682,293,092` bytes.
- NDK: `28.2.13676358`; minSdk 26; targetSdk 36; arm64-v8a.
- CMake contains Pure C / A725 optimized build selection, including NEON/DOTPROD/I8MM/BF16 compile path when the compiler/ABI supports it.
- This branch's existing `VoiceDiagnosticJournal.kt` is already richer than the schema-2 journal in the wrong diagnostic branch: schemaVersion 3, trace/span/parent span IDs, durationNanos, outcome, source, nativeThreadId, monotonic timing, bounded in-memory journal (100,000 events), deterministic JSONL serialization, no disk I/O in `record()`.
- Existing `QwenRuntimeSmokeTestPanel.kt` and `AndroidAudioTrackPlayback.kt` already contain substantial diagnostics, including memory snapshots, native profiler lines, PCM production/handoff, AudioTrack queue/buffer state, playback-head progress and underrun counters. Inspect them before adding duplicate instrumentation.
- Pure C branch's current Gradle versionCode is 1136 and versionName is dynamic `0.3.$buildNumber`. Since 1140 has already been consumed by the wrong-model diagnostic artifact, use a fresh, unique versionCode (1141 or higher) for the corrected build. Do not reuse 1140.

Useful GitHub links:
- https://github.com/artemdavinchi-ai/BRAT-AI/tree/experiment/qwen-pure-c-engine
- https://github.com/artemdavinchi-ai/BRAT-AI/commit/3e879d61272c51a2f29a555dc9c98b88e9a81d5a

### Wrong target used for diagnostic APK 1140

The diagnostic branch `diagnostics/qwen-current-max-journal-1140` was mistakenly created from commit:
`78fd4dbc32362285a06e9f43ac4b229369c0423e`

That commit's `Qwen3TtsModelCatalog.kt` definitively declares:
- Model ID: `qwen3-tts-0.6b-customvoice-q4-k-m`
- Model version: `serveurperso-gguf-q4-k-m-2026-12`
- Q4_K_M GGUF talker/tokenizer pair.

This is NOT the Pure C Safetensors model line. The diagnostic branch and APK 1140 must therefore be treated as a wrong-target prototype. Do not install APK 1140 for the user's requested same-configuration test. Do not merge this branch into main or the Pure C branch. Its code may be mined selectively after review, but it must be reimplemented/ported onto the Pure C baseline.

This mismatch is the most important thing to remember when resuming.

## 3. Last analyzed user test session

Log:
`scrin/brat-qwen-6d4c6941-f8c0-4d48-8502-d17b0314d6fd.jsonl`

GitHub:
https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/brat-qwen-6d4c6941-f8c0-4d48-8502-d17b0314d6fd.jsonl

- Session UUID: `6d4c6941-f8c0-4d48-8502-d17b0314d6fd`
- File blob SHA: `213d8f15768a00e6279e2cc87ac12c7170c1253e`
- 4,592 lines/events; 4,592 valid JSON records; no skipped rows.
- Start UTC: `2026-12-22T03:37:38.462Z`
- Session elapsed: 93,619 ms (~93.6 sec).
- Log did not include app version, Git SHA, or CI run ID. Therefore the exact APK/source identity for this session is not proven by the JSONL itself.

Four streaming synthesis runs:

| Run | Mode | App RTF | First chunk | Duration | Native total | Native RTF | TTFA | CodecDecode |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 1 | Normal | 2.042 | 624 ms | 7,677 ms | 7,576.8 ms | 2.015 | 539 ms | 3,858.2 ms |
| 2 | Normal | 1.923 | 451 ms | 7,231 ms | 7,214.6 ms | 1.919 | 372 ms | 3,758.8 ms |
| 3 | ARM F16×F32 enabled | 1.932 | 470 ms | 7,263 ms | 7,210.4 ms | 1.918 | 388.2 ms | 3,789.2 ms |
| 4 | ARM F16×F32 enabled | 2.255 | 480 ms | 8,477 ms | 8,456.5 ms | 2.249 | 375.2 ms | 4,415.3 ms |

Averages:
- Normal app RTF: 1.9825.
- ARM app RTF: 2.0935.
- ARM average was ~5.6% slower in this small sample.
- Normal first-chunk average: 537.5 ms.
- ARM first-chunk average: 475 ms (~11.6% faster).
- The fourth ARM run's CodecDecode was 4,415.3 ms vs 3,758.8 ms in normal run 2. This is a plausible contributor to the regression, but not proven as the sole cause.
- Native ARM F16×F32 path really activated in runs 3 and 4: logs include `[BRAT_ARM_F16F32] native GGML kernel switch enabled` and `[GGML] [BRAT_ARM_F16F32_HIT] path=ggml_vec_dot_f16_f32`.
- Normal runs reported stock GGML kernel selection.
- All four tests reported five starvation/underrun events (as parsed in the previous session); all 90,240 samples were played by AudioTrack despite those events.
- This log does not reproduce the earlier separate session's best RTF values around 2.217/2.235. Do not mix the two session datasets.

Previous candidate/provenance notes:
- Candidate commit `78fd4dbc32362285a06e9f43ac4b229369c0423e` was associated by chronology with earlier CI run #200 (run ID `50558694738`, artifact ID `17338281269`) and later release build 1138. This association was inferred from chronology; the historic JSONL lacked a build SHA, so it is not definitive proof that the tested APK was built from that commit.
- Build 1138 was versionName `0.3.5.9.6`, versionCode 1138, package `com.bratai.assistant`; it was Q4_K_M, not Pure C.
- Do not use the 1138 artifact as evidence of the Pure C test baseline.

## 4. Hypothesis and measurement rules

Working hypothesis: the detailed observer may have distorted the measured engine performance. Possible mechanisms:
- per-operation string formatting and log calls on compute workers;
- Kotlin object/map/string allocations per event;
- synchronization on the journal lock;
- JSONL serialization/copying and file I/O;
- CPU competition and memory bandwidth;
- scheduling jitter and AudioTrack starvation/underruns;
- more instrumentation events in SDVD/im2col-heavy paths, making those candidates pay a larger observation tax.

This remains a hypothesis, not a proven explanation for the last several days.

Required principle:
- Detailed diagnostics answer **what is happening / where time goes**.
- Low-overhead counters answer **how fast the system is**.
- Never decide whether an optimization wins from a FULL-detail run alone.
- Keep the same binary, model, input, speaker, sampling parameters, CPU thread count, runtime settings, and device state for FULL vs SUMMARY comparisons.
- Change only diagnostic verbosity.
- No per-operation formatted text in the hot loop in SUMMARY.
- Aggregate counters/timers during execution; serialize after completion.
- Explicitly record event counts, dropped events, and instrumentation cost.
- Do not discard prior NEON/DAC convolution, SDVD/im2col, q8_0 repack/quantization, or Predictor candidates until remeasured under low-overhead diagnostics.

Candidate revision order discussed:
1. DAC convolution paths (reported historically as a dominant stage, ~55–60% in earlier analysis; verify with the actual current engine's own stage timing rather than treating this percentage as universally true).
2. Convolution repack/quantization (q8_0 and related).
3. Predictor / static graph alternatives.
4. SDVD/im2col and other rejected convolution paths.

A/B protocol:
- establish clean SUMMARY baseline;
- compare candidate OFF/ON using paired runs;
- repeat enough times to characterize variance (previously observed noise was discussed as potentially around ±10%; measure actual spread);
- reject only when the improvement is smaller than the measured noise or causes a verified regression elsewhere;
- alternate order or cool the device between runs to reduce thermal/order bias.

## 5. What was changed on the WRONG diagnostic branch

Branch:
`diagnostics/qwen-current-max-journal-1140`

Base:
`78fd4dbc32362285a06e9f43ac4b229369c0423e` (Q4_K_M; wrong model target)

Source commit used by CI run:
`a01aaedebc01985439d56802d14d57a6be300049`

Current branch tip at checkpoint (after automatic activity-doc commits):
`b87d1a85c8503fe5b433b1c56e1e66cf5325f73c`

Changes made:
- Added FULL/SUMMARY switch to `QwenRuntimeSmokeTestPanel.kt`.
- Added `fullDiagnostics` parameter through `Qwen3TtsRuntime.kt`, `QwenNativeApi.kt`, JNI and native `qwen_jni.cpp`.
- Native environment flag `BRAT_QWEN_CODEC_VERBOSE` is set/unset around synthesis.
- Gated some native per-operation logs, DAC convolution gate lines and KleidiAI hit lines behind the verbose flag.
- Gated selected Kotlin per-chunk PCM-produced/handoff/consumed events.
- Added Kotlin journal counters: recordCalls, recordTimeNs, suppressedDebugEvents, retainedEvents, droppedEvents.
- Added a diagnostic overhead summary event.
- Added app version, versionCode, git SHA, GitHub run ID and run number to the session-start metadata.
- Added the diagnostic branch to `.github/workflows/voice-ci.yml`.
- Set app versionName `0.3.5.9.8`, versionCode 1140.
- Wrong branch's journal schema is still 2, maxEvents 100,000. It is less expressive than Pure C branch schema 3.

### Known implementation caveats in that branch

1. **SUMMARY is not yet a trustworthy zero-overhead/low-overhead baseline.** In `apply_qwen_diagnostics.cmake`, one patch changed the condition around `brat_conv_gather_us += ...` to require `BRAT_QWEN_CODEC_VERBOSE`. That means SUMMARY can suppress a timing accumulator, not merely suppress output. Fix this before any FULL-vs-SUMMARY performance conclusion. Keep all counters/timing accumulation identical in both modes; gate only text/event emission.
2. `recordTimeNs` measures time spent inside the Kotlin `VoiceDiagnosticJournal.record()` function. It does NOT include work done before entering it: building strings/maps/attributes, caller-side formatting, native log calls, JNI profiler collection, JSONL serialization, clipboard copying or file I/O. It is a partial instrumentation-cost estimate, not the total observer tax.
3. The native `getenv()` checks and the exact coverage of native verbose gates need review. Do not assume every convolution, Predictor, SDVD/im2col or codec operation is covered.
4. The UI switch suppresses selected event call sites, not every DEBUG event in every component. Journal-level filtering catches DEBUG events that still reach `record()`, but callers may already have allocated the attributes map before that point. Guard hot call sites before constructing maps.
5. The native environment flags are process-global. Synthesis is guarded by a native mutex in the existing code; verify the lifetime/cleanup on every early-return/error path before relying on this mechanism.
6. No dedicated periodic CPU frequency/load average/thermal sampler was added to this branch. Existing memory snapshots and AudioTrack metrics must not be misrepresented as full device telemetry.
7. No APK has been installed or tested on the user's POCO. CI success proves build/tests only, not runtime correctness or measurement validity.
8. The panel still records `journalSchemaVersion = 2` in session metadata on this wrong branch. The Pure C baseline's journal is schema 3; preserve and correctly report its schema when implementing on the right branch.

## 6. CI result for the wrong diagnostic artifact (keep as provenance only)

- Workflow: BRAT Voice System CI.
- Run number: 394.
- Run ID: `50968992268`.
- Source SHA: `a01aaedebc01985439d56802d14d57a6be300049`.
- Conclusion: SUCCESS.
- Job `Voice System unit-test gate`: SUCCESS.
- Step `Run JVM unit tests and assemble signed Release APK`: SUCCESS.
- Step `Upload signed Release APK`: SUCCESS.
- Artifact ID: `17510366763`.
- Artifact name: `brat-voice-release-apk`.
- Artifact size: 2,947,103 bytes.
- Artifact SHA-256 digest (GitHub artifact ZIP): `5e83b5ed873da58f39477a1675c69703d08e226632f6ac9c37a92cf8846cf569`.
- Artifact created: `2026-12-22T04:09:33Z`; expires: `2027-01-05T04:09:32Z`.
- Run URL: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/50968992268
- Artifact is a successful build of the WRONG Q4_K_M branch. Do not distribute/install it for the requested Pure C comparison.

## 7. Earlier wrong branch

`diagnostics/qwen-max-journal-1139` was also created from the release/Q4_K_M line. It contains an earlier attempt at more telemetry (CPU frequency/load average/thermal/memory/process sampler, model/build metadata, native profiler timestamps, AudioTrack metadata). It is not the correct Pure C baseline. Keep it isolated; do not merge it or treat it as the desired target.

## 8. Immediate next actions after resuming

Do these in order; do not jump directly to another APK:

1. Re-open this checkpoint first.
2. Confirm current Pure C branch tip and inspect exact files from `experiment/qwen-pure-c-engine`; do not use `78fd...`, `release/qwen-best-rtf-installable-1138`, `diagnostics/qwen-current-max-journal-1140` or `diagnostics/qwen-max-journal-1139` as the base.
3. Inspect the Pure C branch's existing diagnostics before editing:
   - `VoiceDiagnosticJournal.kt` (schema 3, tracing, nanosecond duration fields, 100k bound);
   - `QwenRuntimeSmokeTestPanel.kt` (stage/profiler events, memory snapshots, model/session metadata, export);
   - `AndroidAudioTrackPlayback.kt` (queue, buffer, PCM chunk, playback-head and underrun metrics);
   - Pure C C sources / CMake for Talker, Code Predictor, codec, convolution and any existing timers.
4. Determine the exact last-tested Pure C commit from the session/build chronology. The current JSONL lacks a SHA. Do not claim a definitive APK-source link without a matching build fingerprint or other proof.
5. Create a fresh isolated branch from the verified Pure C commit, e.g. `diagnostics/qwen-pure-max-journal-1141`. Preserve all model weights, model IDs, native pins, compiler flags, kernels, sampling defaults, CPU thread policy and runtime behavior. Instrumentation-only changes.
6. Add build provenance (Git SHA, CI run ID/number, app version/versionCode, model ID/version, device/build fingerprint) to the journal. If possible include model package checksums and runtime native revision.
7. Implement FULL/SUMMARY correctly:
   - both modes execute identical timer/counter accumulation and compute paths;
   - SUMMARY suppresses only high-frequency text/event emission;
   - guard hot call sites before building maps/strings;
   - do not remove or skip timing accumulation in SUMMARY;
   - do not perform disk I/O or JSON formatting in compute workers;
   - measure event count, dropped count, Kotlin record time, native logging time/counters, serialization/export time, and total diagnostic overhead separately.
8. Add tests for journal event filtering, sequence/drop accounting, schema version, and FULL/SUMMARY behavior where feasible.
9. Use a unique versionCode 1141+ (1140 already exists as a wrong-model artifact).
10. Add the new diagnostic branch to the correct CI trigger or use an available workflow_dispatch path. Build signed APK; verify tests, artifact ID, SHA-256, package, versionCode/versionName, model ID and native library.
11. Only then give the user the correct APK and exact test procedure.
12. Test the same phrase/speaker/seed/sampling and same Pure C build first in SUMMARY, then FULL, alternating order with thermal stabilization. Export both JSONLs.
13. Compare RTF, first chunk, TTFA, Talker, Predictor, codec decode, convolution/operation timers, PCM production/handoff, AudioTrack, underruns, CPU/thermal state, memory, and instrumentation cost. Distinguish measured facts from hypotheses.

## 9. Exact test parameters from the analyzed session

The previous session's event summary identifies these settings:
- Text: `Привет! Это проверка локального голоса БРАТ.`
- Speaker: `ryan`
- Sampling: temperature `0.9`, topK `50`, topP `1.0`, repetitionPenalty `1.05`.
- Subtalker temperature `0.9`, topK `50`, topP `1.0`.
- Max tokens: `88`.
- Fixed seed: `42`.
- Streaming playback enabled.
- CPU thread setting: inspect the session's actual `inputAttributes` before assuming auto or a fixed override.
- ARM F16×F32 was OFF for first two runs and ON for last two runs.

Do not infer missing settings. Extract the exact `SYNTHESIS_STARTED` attributes from the JSONL before reproducing.

## 10. Guardrails / things not to repeat

- Never equate a successful CI build with a correct experimental target.
- Never conflate Q4_K_M GGUF with Pure C Safetensors.
- Never use an unrelated branch merely because its build number is newer.
- Never claim the last JSONL proves the tested APK SHA; it does not.
- Never change model, engine, compiler flags, kernel, sampling, thread count or logging mode simultaneously.
- Never interpret a detailed FULL run as the true engine speed without quantifying instrumentation overhead.
- Never discard an optimization based on a single noisy run.
- Keep all work on isolated branches; do not alter main.
- Clearly label verified facts, inferred provenance and open questions.

**Resume priority:** Correct the branch/model mismatch first. The next valid diagnostic APK must be built from the Pure C baseline, not from the successful-but-wrong Q4_K_M build 1140.
