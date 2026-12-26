# BRAT Qwen diagnostics — corrected session checkpoint

**Updated:** 2026-12-22  
**Repository:** `artemdavinchi-ai/BRAT-AI`  
**Purpose:** resume work on the diagnostic journal without losing the exact target, evidence, implementation state, or known caveats.

## 1. Authoritative task definition

There is **one current Qwen engine** in this work. The task is not to compare or replace engines. The task is:

> Take the existing best working BRAT build, preserve its engine and runtime exactly, and add a maximally useful event journal. Then measure whether the journal itself affects performance.

Do not introduce alternate-engine framing. Do not use or recommend `experiment/qwen-pure-c-engine`; that was stale context and is irrelevant to this task. The user explicitly corrected this.

### Best-build baseline

- Baseline branch: `feature/brat-resource-orchestrator`
- Baseline candidate commit: `78fd4dbc32362285a06e9f43ac4b229369c0423e`
- Model ID at that baseline: `qwen3-tts-0.6b-customvoice-q4-k-m`
- Model version recorded in catalog: `serveurperso-gguf-q4-k-m-2026-12`
- This is the intended current engine/model line. It is not a wrong target.
- Earlier chronology associated this candidate with CI run #200 (run ID `50558694738`, artifact ID `17338281269`) and later release build 1138. This association is not cryptographic proof of the exact APK used in the user's test; the historical JSONL lacks app version and Git SHA.

**Non-negotiable:** preserve this best-build engine, model assets, native implementation, compiler flags, kernels, sampling defaults, CPU thread policy, and runtime behavior. The diagnostic patch must be instrumentation-only.

## 2. Current diagnostic branch and APK 1140

- Diagnostic branch: `diagnostics/qwen-current-max-journal-1140`
- It was created from the best-build/Q4_K_M line associated with commit `78fd4dbc32362285a06e9f43ac4b229369c0423e`.
- CI source commit: `a01aaedebc01985439d56802d14d57a6be300049`
- CI workflow run #394, run ID `50968992268`: SUCCESS.
- Job `Voice System unit-test gate`: SUCCESS.
- Signed Release APK assembly and artifact upload: SUCCESS.
- Artifact ID: `17510366763`; name: `brat-voice-release-apk`; size: 2,947,103 bytes.
- Artifact ZIP SHA-256: `5e83b5ed873da58f39477a1675c69703d08e226632f6ac9c37a92cf8846cf569`.
- VersionName: `0.3.5.9.8`; versionCode: `1140`; package: `com.bratai.assistant`.
- Run: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/50968992268

**Correct status:** APK 1140 is built from the intended single engine/model line. It is not invalid because of a model mismatch. However, CI success does not prove that the diagnostic modes are semantically correct or that the APK has been installed and tested on the user's POCO. Do not claim on-device validation; none is recorded here.

## 3. User's requested diagnostic coverage

The journal should capture the execution chain with enough detail to explain both performance and playback behavior:

- synthesis start/end, input configuration, model/build provenance;
- Talker and Code Predictor stage durations;
- codec decode duration and throughput;
- convolution/DAC operation timing and relevant kernel-path markers;
- PCM chunk production, chunk size, timestamps and sequence;
- PCM handoff/accumulator queue depth and wait time;
- AudioTrack write duration, buffer/queue state, playback-head progress;
- TTFA / first chunk / first audible output where measurable;
- starvation, underruns, dropped chunks/events and recovery;
- total native/app duration, audio duration, RTF and stage-level breakdown;
- memory snapshots and available CPU/thermal/load signals;
- journal overhead itself: event count, dropped count, record time, native logging/counter cost, serialization/export time, and total observer tax where measurable.

Do not assume every requested signal is already implemented. Inspect the actual source and distinguish existing measurements from missing ones.

## 4. Changes already made on the diagnostic branch

- Added FULL/SUMMARY switch to `QwenRuntimeSmokeTestPanel.kt`.
- Passed `fullDiagnostics` through `Qwen3TtsRuntime.kt`, `QwenNativeApi.kt`, JNI and native `qwen_jni.cpp`.
- Added native environment flag `BRAT_QWEN_CODEC_VERBOSE` around synthesis to gate selected high-volume diagnostic output.
- Gated selected Kotlin per-chunk PCM-produced/handoff/consumed events.
- Added journal counters: `recordCalls`, `recordTimeNs`, `suppressedDebugEvents`, `retainedEvents`, `droppedEvents`.
- Added a diagnostic overhead summary event.
- Added app version, versionCode, Git SHA, GitHub run ID and run number to session metadata.
- Added the diagnostic branch to `.github/workflows/voice-ci.yml`.
- Set versionName `0.3.5.9.8`, versionCode `1140`.

This is a first implementation pass, not yet a validated measurement instrument.

## 5. Critical implementation caveats to fix/audit

1. **Possible SUMMARY timing bug:** in `app/src/main/cpp/apply_qwen_diagnostics.cmake`, a prior patch appears to gate `brat_conv_gather_us += ...` on `BRAT_QWEN_CODEC_VERBOSE`. If so, SUMMARY suppresses timing accumulation rather than only suppressing verbose output. FULL and SUMMARY must accumulate identical timers/counters and execute identical compute paths.
2. `recordTimeNs` measures only time inside Kotlin `VoiceDiagnosticJournal.record()`. It excludes caller-side map/string construction, formatting, native log calls, JNI collection, JSONL serialization, export, and file I/O. It is not the total journal overhead.
3. Audit every hot-path callsite. Filtering inside the journal is too late if the caller has already allocated maps/strings. SUMMARY must guard before formatting/allocating detailed event payloads.
4. Audit native `getenv()` checks and coverage. Do not assume all Talker, Predictor, convolution, codec, or PCM operations are covered.
5. Native environment flags are process-global. Verify cleanup on all normal, error, and early-return paths; confirm synthesis serialization/mutex behavior.
6. No complete periodic CPU-frequency/load/thermal sampler is proven present in this branch. Existing memory snapshots and AudioTrack metrics are not a complete device telemetry system.
7. FULL/SUMMARY behavior needs tests: identical compute/timer accumulation, event filtering, sequence/drop accounting, schema and export integrity.
8. No on-device run of APK 1140 is recorded. Do not imply it has been tested on the user's device.

## 6. Last analyzed user test session

Log:
`scrin/brat-qwen-6d4c6941-f8c0-4d48-8502-d17b0314d6fd.jsonl`

GitHub:
https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/brat-qwen-6d4c6941-f8c0-4d48-8502-d17b0314d6fd.jsonl

- Session UUID: `6d4c6941-f8c0-4d48-8502-d17b0314d6fd`
- Blob SHA: `213d8f15768a00e6279e2cc87ac12c7170c1253e`
- 4,592 lines/events; 4,592 valid JSON records.
- Start UTC: `2026-12-22T03:37:38.462Z`
- Elapsed: 93,619 ms.
- The JSONL has no app version, Git SHA, or CI run ID. Exact APK/source identity is therefore unproven from this log.

| Run | Mode | App RTF | First chunk | Duration | Native total | Native RTF | TTFA | CodecDecode |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 1 | Normal | 2.042 | 624 ms | 7,677 ms | 7,576.8 ms | 2.015 | 539 ms | 3,858.2 ms |
| 2 | Normal | 1.923 | 451 ms | 7,231 ms | 7,214.6 ms | 1.919 | 372 ms | 3,758.8 ms |
| 3 | ARM F16×F32 enabled | 1.932 | 470 ms | 7,263 ms | 7,210.4 ms | 1.918 | 388.2 ms | 3,789.2 ms |
| 4 | ARM F16×F32 enabled | 2.255 | 480 ms | 8,477 ms | 8,456.5 ms | 2.249 | 375.2 ms | 4,415.3 ms |

Summary:
- Normal app RTF average: 1.9825.
- ARM F16×F32 app RTF average: 2.0935; about 5.6% slower in this small sample.
- First-chunk average: normal 537.5 ms; ARM 475 ms (about 11.6% faster).
- Run 4 CodecDecode: 4,415.3 ms versus 3,758.8 ms in normal run 2. Plausible contributor to regression, not proven sole cause.
- ARM F16×F32 path activated in runs 3/4; logs include `[BRAT_ARM_F16F32] native GGML kernel switch enabled` and `[GGML] [BRAT_ARM_F16F32_HIT] path=ggml_vec_dot_f16_f32`.
- Normal runs reported stock GGML kernel.
- All four tests reported five starvation/underrun events in the previous parse; all 90,240 samples were played by AudioTrack despite those events.
- These results are not the separate earlier best session around native RTF 2.217 / app RTF 2.235. Do not mix the sessions.

Recorded test parameters:
- Text: `Привет! Это проверка локального голоса БРАТ.`
- Speaker: `ryan`
- Temperature 0.9, topK 50, topP 1.0, repetitionPenalty 1.05.
- Subtalker temperature 0.9, topK 50, topP 1.0.
- Max tokens 88; fixed seed 42; streaming playback enabled.
- ARM F16×F32 off for runs 1–2 and on for runs 3–4.
- Inspect the actual `SYNTHESIS_STARTED` attributes before assuming CPU thread settings or other omitted parameters.

## 7. Measurement protocol

The working hypothesis is that detailed diagnostics may have hidden real optimizations through formatting, allocations, synchronization, logging, scheduling competition, memory bandwidth, serialization or I/O. This is plausible, not proven.

Use the same diagnostic APK, model, input, speaker, seed, sampling parameters, thread policy and device configuration. Change only verbosity:

- **SUMMARY:** keep low-cost numeric counters/timers; suppress high-frequency text/event emission.
- **FULL:** retain detailed event stream and per-operation diagnostic output.
- Both modes must execute identical compute paths and accumulate the same timing/counters.
- No JSON formatting or disk I/O in compute workers.
- Guard hot paths before building event maps/strings.
- Export after synthesis; record serialization/export duration separately.
- Alternate FULL/SUMMARY run order or allow thermal stabilization. Repeat enough times to estimate variance.
- Compare RTF, first chunk, TTFA, Talker, Predictor, codec decode, convolution/operation timers, PCM production/handoff, AudioTrack, underruns, memory/thermal/load, event counts and measured observer cost.
- Do not reject NEON/DAC, convolution, SDVD/im2col, q8_0 repack/quantization or Predictor optimizations based on one noisy FULL run. Re-test on the unchanged best-build engine under low-overhead SUMMARY.

## 8. Immediate resume steps

1. Start from the best-build candidate `feature/brat-resource-orchestrator@78fd4dbc32362285a06e9f43ac4b229369c0423e` and inspect the diagnostic branch diff against it.
2. Ignore `experiment/qwen-pure-c-engine` and all stale instructions that refer to it.
3. Inspect the existing journal, runtime smoke panel, native profiler, JNI, codec/convolution logging and `AndroidAudioTrackPlayback.kt` before duplicating instrumentation.
4. Fix the SUMMARY timing-accumulation issue, if confirmed; audit all hot-path allocations and native flag cleanup.
5. Keep changes instrumentation-only. Do not alter model, engine, compiler flags, kernels, thread count, sampling, or runtime behavior.
6. Add/verify tests for journal filtering, sequence/drop accounting, schema, FULL/SUMMARY equivalence and metadata.
7. Build on the isolated diagnostic branch with a unique versionCode (1140 is already used). Verify APK package/version/signature and artifact provenance.
8. Only after code audit and build verification, provide the user with the APK and a controlled on-device test procedure.


## 10. Follow-up fixes made after this checkpoint was corrected

The following instrumentation-only fixes were committed on the isolated diagnostic branch after the baseline audit:

- `e09d8691e39f44eba418aa8716b3f877c3afeb4f` — restored unconditional convolution gather-time accumulation whenever profiling is active; moved the verbose environment check to the `[BRAT_CONV_PROFILE]` text emission. SUMMARY now retains the numeric gather timer instead of silently reporting zero.
- `6aced690ceb130801b9e143bb144851dd493b30f` — added `fullDiagnostics` to the native stream callback context. SUMMARY skips the per-chunk full PCM scan (min/max/RMS/NaN/Inf/range counters) and per-chunk `JNIChunkCallback` log formatting. PCM FloatArray creation, copy, callback delivery, sample counters and first-chunk timestamp remain unchanged.
- `b27830e61c2141455be3a536c1d254795a8bbd1e` — removed full journal snapshot/string formatting/UI posting from the common `record()` call. The journal is rendered at explicit UI checkpoints (session start/end/export) rather than after every event. This removes repeated O(number-of-retained-events) UI formatting from the hot event path.
- `7f17b79f2b1996643e934549ec49ab03e8b38fdc` — bumped the next diagnostic APK to versionCode `1141`, versionName `0.3.5.9.9`. VersionCode 1140 was already used by the earlier successful artifact; do not hand out a second build with the same install version.

### CI state at the time of this update

- Voice CI run #400, run ID `50970313460`, was in progress for commit `b27830e61c2141455be3a536c1d254795a8bbd1e` (the instrumentation fixes above, but before the versionCode 1141 bump). At last check, the Android SDK install step was still running; tests/build/upload had not yet started.
- Documentation workflow run #1167, run ID `50970313475`, completed successfully.
- No workflow run had yet appeared for the versionCode 1141 commit `7f17b79f2b1996643e934549ec49ab03e8b38fdc` at last check. Verify the run before claiming a 1141 APK exists.
- None of these builds has been installed or runtime-tested on the user's POCO.

### Remaining audit items

- Verify whether run #400 completes and inspect its test/build result; it is not the final installable version because it carries versionCode 1140.
- Confirm a new CI run is triggered for versionCode 1141. If no run appears, investigate the workflow trigger/connector event rather than claiming a build exists.
- Check that the generated native code actually receives the intended CMake patch and that FULL logs DAC convolution lines while SUMMARY still accumulates the same gather/GEMM/scatter counters.
- Consider a cheap non-allocating implementation of `is_profiler_message()`; it currently constructs a `std::string` for each native log line. Do not change this unless its cost is relevant and the behavior can be kept identical.
- The current `recordTimeNs` is only time inside `VoiceDiagnosticJournal.record()`; it does not include caller-side map/string construction, JNI/native logging, serialization or export I/O. Report it as a partial journal cost, not total observer overhead.
- The event journal still needs a measured serialization/export duration if the next iteration can add it without contaminating the synthesis timing.


### Latest follow-up: test coverage and build queue

- Added SUMMARY/FULL journal filtering tests in `app/src/test/java/com/bratai/assistant/VoiceDiagnosticJournalTest.kt`, commit `0125534b041a33ce8ac01be8dc6ae1d294764646`.
- The new tests assert that SUMMARY suppresses DEBUG events while retaining INFO summary events and that FULL retains DEBUG events. Existing tests already cover bounded retention, sequence numbers, dropped-event totals and JSONL escaping.
- Voice CI run #403, run ID `50970520022`, was created for commit `0125534b041a33ce8ac01be8dc6ae1d294764646`; at last check it was pending and had not yet exposed job details.
- VersionCode remains `1141`, versionName `0.3.5.9.9`.
- Comparison against the best-build baseline `78fd4dbc32362285a06e9f43ac4b229369c0423e` confirms the diagnostic branch is ahead by 35 commits and behind by 0 commits (merge base exactly the baseline). Changed runtime files are limited to the intended journal/runtime/JNI/audio/diagnostic CMake files plus version/build metadata; no Qwen model source or model catalog is changed by this diagnostic work.


### AudioTrack SUMMARY hot-path audit

A further pass found two expensive DEBUG-only paths in `AndroidAudioTrackPlayback.kt` that still did work in SUMMARY:

- `StreamSession.write()` was building a per-chunk attributes map before the journal filtered DEBUG events. It now checks `journal.fullDetailEnabled` before building/recording that map.
- The AudioTrack consumer calculated first/last 10 ms RMS and peak for every chunk even when the DEBUG event was suppressed. The entire edge-scan and event construction now run only in FULL mode. Queue depth, wait/backpressure counters, AudioTrack write timing, playback-head progress and underrun counters remain active in both modes.

Commit: `f1029bf06c512f6f1974a2eea255fe985aa29a1f`.

The diagnostic branch remains instrumentation-only relative to the exact baseline commit `78fd4dbc32362285a06e9f43ac4b229369c0423e`; no model source/catalog or engine selection was changed.

Voice CI run #405 (run ID `50970606316`) was queued for the AudioTrack fix at last check. The next checkpoint-only commit may cancel it and cause the latest branch head to start a fresh run; use the latest run for final verification. VersionCode remains `1141`, versionName `0.3.5.9.9`.

## 9. Guardrails

- One engine; one best-build baseline. No alternate-engine branch in this task.
- Do not modify `main` or the best-build branch directly.
- Do not equate CI success with runtime validation.
- Do not claim the historical JSONL proves the exact APK SHA.
- Do not change engine/runtime variables and instrumentation simultaneously.
- Do not treat FULL-mode RTF as clean engine speed without measuring observer overhead.
- Separate verified facts, chronological inference and unknowns.



## 11. Authoritative plan — 2026-12-22, user-confirmed

This section supersedes the earlier generic measurement plan in sections 7 and 8 wherever they conflict. The user has now explicitly set the optimization order and the workload/cluster strategy.

### Target and current performance context

- The user's priority is **actual application performance and RTF**, not memory usage or diagnostic-event counts as goals in themselves.
- The stages to track are the long-lived/heavy compute stages: **DAC (convolution path), Talker, Codec Production, Codec Decoder**. Keep the exact stage names used by the profiler when reporting measurements; do not silently conflate nested/overlapping intervals.
- The user's accumulated evidence across roughly 30 logs/builds identifies **DAC and Codec Decoder as the dominant time consumers**. Treat this as the user's established empirical finding, not something to re-litigate from one new log.
- Talker and Codec Production have not been bottlenecks under the existing high-cluster placement. Do not move them down to the small cluster; that would risk increasing RTF.
- The AudioTrack first-chunk threshold is already settled at **400**. Do not modify it in this optimization sequence.

### First: rebuild the diagnostic journal correctly

The current FULL/SUMMARY journal mode switch is not applying as intended. Do not treat the latest log as evidence that SUMMARY is a functioning low-overhead mode, and do not spend time interpreting FULL-vs-SUMMARY performance comparisons as valid.

Required journal behavior:
- Keep detailed diagnostic coverage, but **do no unnecessary diagnostic work during model computation, DAC/matmul execution, Talker/Codec Production, or PCM production**.
- Accumulate the required measurements/counters with the lowest practical overhead.
- Produce **one complete dump at the end of the run**, not continuous event-by-event UI rendering, serialization, or file output during compute.
- The end dump should be maximally detailed enough to reconstruct stage timings and the pipeline, while all expensive formatting/serialization/export is deferred until synthesis has finished.
- Verify in source and with a real device run that the mode/configuration actually takes effect. Do not infer this from a UI toggle or a build succeeding.
- The clean baseline is a run on this corrected journal implementation, with one final dump. This becomes the new reference RTF for subsequent optimization steps.

### Second: F16 work — two independent experiments

Do not combine these into one change or one diagnostic run.

1. **DAC convolution-weight F16 conversion**
   - Convert convolution weights to F16 once at model/load preparation time.
   - Convert activations at the relevant operation boundary as required by the kernel.
   - Verify the actual DAC convolution calls select the F16 kernel (not merely that an F16 flag is enabled or a marker appears elsewhere).
   - Measure stage duration and total RTF against the clean-journal baseline.
   - Listen to the generated speech for quality/regression; at least one listening check is required.

2. **F16 Matmul**
   - A separate build/run from the DAC weight-conversion experiment.
   - Verify the intended F16 SGEMM/matmul kernel is actually selected.
   - Inspect and validate tensor layout/strides and conversion placement.
   - Measure independently against the same clean-journal baseline.

### Third: pipeline and cluster placement

Pipeline and cluster placement are required parts of the plan, not optional follow-ups.

- Put the heaviest stages on the big CPU cluster. In particular, keep **Talker and Codec Production** on the big cluster; the user has observed that these stages were not problematic there.
- Put **DAC using the F16 path** on the small cluster.
- Keep the heavy **Codec Decoder** on the big cluster.
- Do not move Talker or Codec Production down to the small cluster; the user expects that to degrade RTF.
- Implement actual overlap/pipelining between stages, rather than merely changing thread affinity in a serial pipeline.
- Use chunk double-buffering / a bounded ready-queue (initially 2–3 chunks, subject to correctness and measured backpressure) and a readiness barrier so the consumer only starts a chunk when it is ready.
- Ensure DAC mutable state/cache is per worker/pool instance or correctly synchronized; concurrent stages must not corrupt shared convolution state.
- Measure both individual stage durations and end-to-end RTF. The point of placement is to overlap DAC work on the small cluster with heavy work on the big cluster, not to make any single isolated stage look good at the expense of total latency.

### Fourth: combine based on measured interaction

After the independent runs:
- Rank changes by their measured RTF and stage-level effects.
- Combine the strongest improvements.
- Also test combinations where an individually neutral or slightly negative optimization may become beneficial when paired with another technique (especially pipeline/cluster overlap). Do not reject an optimization solely on its isolated result if there is a concrete interaction hypothesis.
- Preserve separate results for each individual change and each combined configuration. No two independent changes are silently bundled into a single unexplained result.
- The final combined configuration is selected by end-to-end RTF and first-audible-output behavior, with the AudioTrack threshold fixed at 400.

### Execution order / acceptance gates

| Order | Work | Acceptance evidence |
|---|---|---|
| 0 | Fix journal: counters/timers during compute, one detailed dump at end | Source audit + on-device confirmation; clean baseline RTF |
| 1A | DAC convolution-weight F16 | DAC kernel confirmed; stage time + RTF; listening check |
| 1B | F16 Matmul | Matmul kernel confirmed; layout validated; stage time + RTF |
| 2 | Pipeline + cluster placement | Verified overlap; DAC F16 on small cluster; Talker, Codec Production and Codec Decoder on big cluster; stage times + RTF |
| 3 | Combine selected/interacting changes | Repeated comparable runs; median RTF and stage-level comparison |

### Latest journal context retained for comparison

Latest session:
- File: `scrin/brat-qwen-7eb6ac22-0c94-45b7-9875-4c4c32b4a41e.jsonl`
- Session UUID: `7eb6ac22-0c94-45b7-9875-4c4c32b4a41e`
- Blob SHA: `3a829f66957d05ed2c4f7a6a07aac3c5607cf092`
- Build: versionName `0.3.5.9.9`, versionCode `1141`, Git SHA `8ee08a2dec9fbef4c47836440a45373bdfaa4ff4`, CI run #406 / ID `50970679977`.
- Four app RTFs: 2.248, 2.148, 2.060, 1.974. The best observed value in this session is **1.974** (run 4); it is an observed run, not yet a repeatable clean baseline.
- Native Codec Decoder intervals were approximately 3.905–4.279 s across these four runs.
- The journal mode switch did not apply as intended; do not label runs 3–4 as clean SUMMARY measurements.
- The AudioTrack threshold remains 400.

The user explicitly said these are the best RTF values seen across the preceding four days, while also noting that the work sequence has effectively lost about two days. Preserve the above plan and context as the authoritative handoff so the user can stop for food/rest without having to reconstruct it.


## 12. Latest user-device session — 2026-12-22, nine fresh runs

The user supplied this log directly as a GitHub URL; it was fetched and all 10,355 JSONL records parsed successfully.

- File: `scrin/brat-qwen-a4cb2a90-d459-47c7-b2fa-9898404a3edc.jsonl`
- URL: https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/brat-qwen-a4cb2a90-d459-47c7-b2fa-9898404a3edc.jsonl
- Session UUID: `a4cb2a90-d459-47c7-b2fa-9898404a3edc`
- Blob SHA: `99798ae435972b8ef56dac474650607cfeb776c3`
- 10,355 valid JSONL records; 0 dropped events.
- Session elapsed: 172,717 ms.
- Build metadata: versionName `0.3.5.9.9`, versionCode `1141`, Git SHA `8ee08a2dec9fbef4c47836440a45373bdfaa4ff4`, CI run #406 / ID `50970679977`.
- Device: Xiaomi `2412DPC0AG`, device/product `rodin` / `rodin_global`, Android 17 / SDK 37, MT6899, arm64-v8a, 8 available processors.
- Model: `qwen3-tts-0.6b-customvoice-q4-k-m`.
- All nine tests use the same Russian prompt, Ryan speaker, fixed seed 42, temperature 0.9, topK 50, topP 1.0, repetition penalty 1.05, subtalker temperature 0.9/topK 50/topP 1.0, maxNewTokens 88, streaming playback.
- **Every run reports `fullDiagnostics=true`**. This is not a clean low-overhead SUMMARY baseline; the journal mode is still not behaving as required.
- The nine runs are grouped in the single session as two OFF runs, one OFF/ON boundary run #3 (ON), then six further ON runs. The testNumber counter restarts after the first three runs; identify runs by chronological order, not testNumber alone.

### Nine-run results

| Chronological run | ARM F16×F32 | App RTF | Native RTF | First chunk | Native CodecDecode |
|---:|:---:|---:|---:|---:|---:|
| 1 | OFF | 2.234 | 2.211 | 573 ms | 4,392.0 ms |
| 2 | OFF | 2.412 | 2.408 | 448 ms | 5,141.4 ms |
| 3 | ON | 2.192 | 2.187 | 458 ms | 4,510.5 ms |
| 4 | ON | 2.267 | 2.264 | 608 ms | 4,498.2 ms |
| 5 | ON | 2.199 | 2.194 | 445 ms | 4,557.6 ms |
| 6 | ON | 2.279 | 2.274 | 468 ms | 4,328.0 ms |
| 7 | ON | 2.212 | 2.202 | 469 ms | 4,347.6 ms |
| 8 | ON | 2.339 | 2.333 | 630 ms | 4,755.5 ms |
| 9 | ON | 2.231 | 2.225 | 528 ms | 4,616.0 ms |

- OFF: 2 runs, mean app RTF **2.323**.
- ON: 7 runs, mean app RTF **2.2456**.
- Apparent mean difference: ON is about 3.3% lower RTF in this sample. This is preliminary only: unequal sample counts, run order and thermal/load variation prevent a reliable causal conclusion.
- The user's qualitative observation before sharing the log was that the fresh clean runs were fluctuating around 2.0–2.2 and none went below 2.0. The parsed app RTFs in this specific file are 2.192–2.412; preserve both the user's observation and the actual file values without conflating them.
- All nine runs produced 8 PCM chunks / 90,240 samples in the prior detailed parse; starvation count is 5 per run (45 total). All stream completion/playback completion events are present.
- Stage durations show CodecDecode remains the largest measured native stage: 4.328–5.141 s. CodePredictor is around 2.096–2.480 s; TalkerDecode around 1.235–1.404 s. Do not equate CodePredictor with the user's separate “Codec Production” stage unless source mapping is verified.
- DAC convolution profiler reports F32 convolution graph totals by run: 578,082; 664,917; 714,941; 612,896; 621,460; 556,575; 647,138; 612,464; 647,754 microseconds respectively. The diagnostic line identifies `op=CONV_2D`; this remains the F32 path.
- All seven ON runs contain `BRAT_ARM_F16F32_HIT path=ggml_vec_dot_f16_f32`; both OFF runs report the stock GGML kernel selected. This proves activation of the ARM F16×F32 vector-dot kernel only. It does **not** prove DAC convolution weights or convolution calls are using F16.
- Native stage lines (ms) by run:
  - Run 1: PromptBuild 7.2; Prefill 432.7; TTFA 488.0; TalkerDecode 1,274.8; CodePredictor 2,195.3; HostCompose 1.7; CodecDecode 4,392.0; Total 8,314.3.
  - Run 2: 5.6; 317.8; 365.1; 1,360.3; 2,226.8; 1.8; 5,141.4; Total 9,054.8.
  - Run 3: 4.0; 327.6; 373.4; 1,280.7; 2,096.2; 1.6; 4,510.5; Total 8,222.0.
  - Run 4: 55.5; 421.7; 522.1; 1,266.9; 2,261.6; 1.6; 4,498.2; Total 8,512.5.
  - Run 5: 7.2; 306.2; 356.9; 1,254.6; 2,121.4; 1.9; 4,557.6; Total 8,250.1.
  - Run 6: 14.8; 309.0; 375.0; 1,404.8; 2,480.2; 1.8; 4,328.0; Total 8,550.9.
  - Run 7: 21.4; 314.2; 377.1; 1,346.0; 2,246.3; 1.8; 4,347.6; Total 8,278.5.
  - Run 8: 7.4; 414.4; 497.2; 1,311.3; 2,269.0; 2.1; 4,755.5; Total 8,772.0.
  - Run 9: 4.4; 385.9; 432.6; 1,235.0; 2,122.0; 1.6; 4,616.0; Total 8,366.5.
  (Order: PromptBuild; Prefill; TTFA; TalkerDecode; CodePredictor; HostCompose; CodecDecode; Total.)
- This log has 9,794 `NATIVE_PERF_LINE` records, 72 PCM produced/handoff/accumulated/consumed events of each type, 45 starvation events, and 9 diagnostic-overhead summaries. Detailed diagnostic output is still extensive; do not describe these as clean runs merely because the user called the tests “clean.”

### Immediate handoff / user state

The user explicitly said they are exhausted and cannot tolerate continuing the current frustrating loop. They asked to update this checkpoint to the present state. Treat this as a request to preserve work and stop pushing them into more tests or repeated explanations.

At the next session:
1. Read this checkpoint first; do not ask the user to restate the plan, logs, or device facts.
2. Acknowledge the fatigue without turning it into a motivational speech. Do not demand another run.
3. Resume from the authoritative sequence already defined in section 11: first fix the journal so compute only accumulates low-cost counters/timers and one complete detailed dump is emitted after synthesis; only then establish a trustworthy RTF baseline.
4. Keep the two F16 experiments separate: DAC convolution-weight F16 conversion (verify actual DAC conv kernel and listen) and F16 matmul (verify actual matmul kernel/layout).
5. Then implement real overlap/pipelining and cluster placement: DAC F16 on small cluster; Talker, Codec Production and Codec Decoder on big cluster; actual bounded chunk queue/double buffering and synchronization. Do not merely change affinity while retaining a serial pipeline.
6. AudioTrack first-chunk threshold remains fixed at 400.
7. Do not treat the latest ARM F16×F32 vector-dot result as proof of DAC convolution F16. Do not claim ON has conclusively won based on this unequal, noisy sample.
8. Keep all work on the isolated diagnostic/optimization branch; do not alter main or the best-build baseline branch.


## 12. Follow-up — switch-control audit and fixes (2026-12-22)

The user asked to fix the two existing diagnostic controls before starting the optimization matrix. Source audit found:

### FULL / SUMMARY control
- The panel's click handler returned immediately whenever `synthesizeButton.isEnabled == false`. That silently prevented changing the journal mode before model load, while synthesis was running, or after the five-run limit, even though the control remained visible and did not explain why it ignored taps.
- Removed that unrelated guard. The journal mode can now be selected independently of model readiness; the selected value is captured at synthesis start and passed through runtime → JNI → native callback.
- The panel now records an explicit `DIAGNOSTIC_MODE_CHANGED` event with both `mode=FULL|SUMMARY` and `fullDetailEnabled`.
- Existing native SUMMARY behavior remains: no per-chunk PCM scan or JNIChunkCallback timing/log formatting; PCM copy/delivery and numeric sample/chunk counters remain active. FULL/SUMMARY still requires a real POCO run to prove the end-to-end mode switch and equal compute paths.
- Added a unit test that switches FULL → SUMMARY → FULL within one journal session and verifies DEBUG filtering.

### ARM F16×F32 control
- The Kotlin path already captured the selected boolean per synthesis and passed it through `Qwen3TtsRuntime` → `QwenNativeApi` → JNI. Native code directly enabled the GGML switch for the diagnostic synthesis and reset it afterward.
- Found an observability defect in the injected GGML kernel: `BRAT_ARM_F16F32_HIT` used a thread-local boolean that stayed true for the lifetime of a worker thread. After its first hit, later syntheses on that worker produced no new hit marker. This made per-run verification unreliable and could make the toggle appear not to work.
- Replaced the lifetime boolean with a per-synthesis generation counter. Each ON synthesis advances the generation; each worker reports the kernel hit once for that generation. The inner dot loop still performs no contended atomic increment.
- The panel now records `ARM_F16F32_MODE_CHANGED` when the user changes the setting. The synthesis-start event already records the selected value. A real hit marker is still required to prove the optimized path executed; a requested=ON line alone is not proof.

### Commits on this isolated branch
- `4d4e05f4916bc93d26a07bb533e5e1453916dd59` — remove the mode-control guard; record both switch changes.
- `675193b8d64fa5d512274b716dd47fa9758dd44a` — per-synthesis ARM kernel hit generation.
- `4acf34a33f6b870fad19fce26137c11c186feeb2` — preserve the CMake patch marker for configure-time idempotence.
- The FULL/SUMMARY transition test was added after those commits; its resulting CI run must be checked before calling the patch build-verified.

### Validation status
- Source path audit confirms the selected FULL/SUMMARY value is passed into native streaming and controls the PCM diagnostic scan.
- Source path audit confirms ARM ON/OFF is passed to JNI and toggles the GGML atomic around `qt_synthesize`.
- No POCO on-device validation has been performed by this patch.
- Latest Voice CI run after the control and kernel changes was run #411 (ID `51156815023`), queued at the time of this checkpoint update. A later test commit may supersede/cancel it; verify the latest run and its unit-test/build jobs before distributing an APK.
- Do not begin optimization A/B runs until the user has installed the verified build and both controls have been checked in the journal.


## 12. Per-synthesis ARM path markers and APK 1142
- Follow-up commit `af0763d33b9af27042502686903d61df5ffea9bb` changes the GGML generation counter to advance for both ON and OFF synthesis calls.
- Each worker thread that actually enters `ggml_vec_dot_f16_f32` now emits one marker per synthesis generation:
  - `BRAT_ARM_F16F32_HIT`: custom ARM F16×F32 implementation selected and executed.
  - `BRAT_ARM_F16F32_STOCK_PATH`: the vector-dot function was reached with the switch OFF and upstream GGML implementation retained.
  - `BRAT_ARM_F16F32_FALLBACK`: ON requested but the CPU feature or supported layout prevented the custom path.
- The experimental fast path is limited to `nrc == 1`; unsupported multi-result layouts fall back to upstream math rather than applying a potentially incorrect contiguous calculation.
- This closes the previous observability gap: a native ON/OFF selection log alone is not proof of kernel dispatch. A per-generation path marker inside the actual GGML vector-dot function is required.
- APK versionCode/versionName bumped to 1142 / 0.3.5.10.0 in commit `17d8d2ebcae3261b5ef68d77d52dd6e1a00b9b63`.
- CI and artifact for 1142 are pending. No on-device execution or performance benefit is claimed yet.


## 13. Checkpoint — APK 1142 CI verified (2026-12-22)

### Exact build result
- Repository: `artemdavinchi-ai/BRAT-AI`.
- GitHub Actions run #421, run ID `51158659341`.
- Workflow: `BRAT Voice System CI`.
- Branch: `diagnostics/qwen-current-max-journal-1140`.
- Expected and observed head commit: `2c2caac9a65eeb92d3107235c554009fa24419ed`.
- Final state: `completed`; conclusion: `success`.
- Run URL: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51158659341

### Release artifact
- Artifact name: `brat-voice-release-apk`.
- Artifact ID: `17589674064`.
- Artifact size: 2,947,818 bytes.
- Artifact is not expired; recorded expiry: 2027-01-05T20:15:44Z.
- Downloaded ZIP contents: exactly one file, `app-release.apk`, 4,790,747 bytes.
- ZIP SHA-256: `e7af2cc050802fdd8551f0c604dbec842eaa513a519becc3c4618b00e2414511`.
- Artifact link: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51158659341/artifacts/17589674064

### What is and is not proven
- The requested CI run succeeded for the exact expected commit.
- The signed Release APK artifact was present and downloaded; its ZIP contents and SHA-256 were checked.
- The APK is versionCode 1142 / versionName 0.3.5.10.0 as set by the source changes leading into this run.
- This is build/packaging evidence only. No POCO installation, runtime dispatch, repeated toggle, audio-quality or performance result is established by CI.
- The per-synthesis ARM path markers are intended to distinguish actual custom-kernel hits, stock path and explicit fallback. They still need confirmation in real device logs. Absence of a marker must not be interpreted without confirming that the workload entered `ggml_vec_dot_f16_f32`.

### Immediate next step
1. Install APK 1142 on POCO.
2. In one app/model session, alternate OFF → ON → OFF → ON between syntheses (never during an active synthesis).
3. For each run, verify the selected mode and the corresponding actual path marker: stock when OFF, custom HIT when ON and supported, or explicit FALLBACK when ON but unsupported.
4. Determine whether this workload reaches the instrumented vector-dot function and how often the custom path is used.
5. Only after dispatch is proven, run controlled alternating performance comparisons and listen for audio regressions. Treat differences within run-to-run variance as no demonstrated benefit.

No source-code optimization beyond the already documented diagnostic changes is implied by this checkpoint. The isolated branch remains the working line; do not merge into main or modify the baseline branch as part of this verification.


## 14. Checkpoint — 8-thread comparison and ARM F16×F32 decision (2026-12-23)

### User decision
- Standard BRAT Voice test/runtime policy: **4 CPU threads**.
- For each future optimization, compare 4 and 8 threads only when the technology is genuinely CPU/math-bound and thread count is relevant. Eight threads are an optional experimental condition, not a new default.
- ARM F16×F32 is not used in the active configuration for now.

### 8-thread session provenance
- User log: `23.12.26 Брат тест 00.06.jsonl`.
- Session UUID: `ae0029c5-e311-4af5-b214-20dab9bf49a4`.
- 14,774 JSONL records; 0 dropped events.
- File SHA-256: `ae1d4eef68de959ad52173285c721d86f00b2431a21ada04b532373b1034f7f0`.
- APK 1142 / versionName `0.3.5.10.0`; versionCode 1142.
- Git SHA: `2c2caac9a65eeb92d3107235c554009fa24419ed`; CI run #421 / ID `51158659341`.
- Device: Xiaomi 2412DPC0AG / rodin / rodin_global; Android 17 / SDK 37; MT6899; arm64-v8a; 8 available processors.
- Four model load records report `requestedCpuThreads=8`.
- 20 syntheses: first 10 FULL diagnostics, next 10 SUMMARY; each mode contains 5 ARM OFF and 5 ARM ON runs.
- All runs used the same Russian test phrase, speaker Ryan, fixed seed 42, maxNewTokens 88, streaming AudioTrack; 8 PCM chunks / 90,240 samples per run.

### 8-thread measurements

| Journal | ARM | Mean app RTF | Median app RTF | Runs |
|---|---|---:|---:|---:|
| FULL | OFF | 2.7586 | 2.619 | 5 |
| FULL | ON | 2.8268 | 2.589 | 5 |
| SUMMARY | OFF | 2.7040 | 2.738 | 5 |
| SUMMARY | ON | 2.7310 | 2.618 | 5 |

Lower RTF is better. ARM ON does not improve the mean in either journal mode.

### Comparison with the earlier 4-thread series

| Journal | ARM | Mean app RTF |
|---|---|---:|
| FULL | OFF | 2.228 |
| FULL | ON | 2.218 |
| SUMMARY | OFF | 2.131 |
| SUMMARY | ON | 2.327 |

The 4-thread series is materially better overall than the 8-thread series. Four threads remain the default. Do not treat 8 threads as a generally faster setting.

### ARM F16×F32 dispatch and outcome
- The custom path was actually exercised: 570 `BRAT_ARM_F16F32_HIT` markers; the OFF path produced 570 `BRAT_ARM_F16F32_STOCK_PATH` markers.
- This confirms vector-dot dispatch, not a speedup.
- ON mean RTF is worse than OFF in the 8-thread FULL and SUMMARY groups. Across the earlier 4-thread comparison, results also do not show a stable advantage.
- **Conclusion: no demonstrated end-to-end acceleration. Do not use ARM F16×F32 for now.** Keep the technology out of the active configuration; only revisit after a materially different implementation or a concrete new hypothesis.

### Journal influence
- FULL versus SUMMARY does not show a consistent direction or a practically meaningful, repeatable effect across the two thread-count series.
- **Conclusion: no meaningful journal-mode influence demonstrated in these tests.** Do not attribute the observed RTF differences to journal mode.

### Playback observations
- All 20 syntheses and playback sessions completed.
- 100 PCM queue-starvation / AudioTrack underrun events total, exactly 5 per run.
- Keep this issue separate from the ARM vector-dot performance conclusion.

### Next operating rule
Continue with 4 threads by default. For each new optimization, include an 8-thread comparison only if the underlying work is CPU/math-bound and the thread-count variable can plausibly affect that technology. Change one optimization at a time; keep all other runtime settings fixed.


## 15. Checkpoint — full DAC convolution-weight F16 conversion and ARM switch removal (2026-12-23)

### User decision
- Convert every DAC convolution kernel weight to F16.
- Remove the experimental ARM F16×F32 switch entirely: no UI toggle, no Kotlin/JNI parameter, no native switch function, and no custom injected GGML dot kernel.
- Keep the existing Qwen engine/model/runtime and the 4-thread operating policy unchanged.
- Keep the journal mode fixed during the first post-change performance series.

### Implementation
- Implementation branch: `optimization/dac-f16-full-2026-12-23`.
- Source implementation commit: `25d197bc0cfba455f4968704f35d2762edc2464b`.
- The regular DAC convolution weight loader now wraps `gf_load_conv` and asserts that each runtime weight tensor is `GGML_TYPE_F16`.
- The four DAC transposed-convolution matrices are permuted into GGML layout and stored as F16 instead of F32.
- The implementation emits `[BRAT_DAC_WEIGHT]` records with source and runtime tensor types.
- Expected coverage from the pinned DAC structure: 26 regular convolution weight tensors plus 4 transposed-convolution weight tensors = 30 F16 convolution weights per model load.
- Added migration logic for reused FetchContent/native build directories that still contain the former DAC F32 loader or ARM F16×F32 patch.
- Removed the ARM switch parameter and toggle from `QwenRuntimeSmokeTestPanel.kt`, `Qwen3TtsRuntime.kt`, `QwenNativeApi.kt` and `qwen_jni.cpp`; removed the CMake injection of the custom ARM dot kernel.

### Precision boundary
- The committed change converts all DAC convolution kernel weights to F16.
- It does **not** make every DAC tensor F16. Activations, convolution biases, graph outputs and accumulation remain F32 where required by the pinned Qwen/GGML operations.
- Do not report this as an all-F16 activation/accumulation graph.

### Verification status
- Source-level transformation was checked against the exact pinned upstream `qwentts.cpp` revision `f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`: all four regular convolution weight call sites use the checked F16 loader, and the transposed-convolution loader creates an F16 tensor and writes F16 values.
- Kotlin/JNI signatures were aligned after removing the ARM boolean argument.
- The old ARM custom implementation is no longer injected by the current CMake patch; a cleanup path removes it from a reused native source tree.
- The push produced a successful BRAT AI Project Documentation workflow run #1207 / ID `51172945964`. This is not the Voice System CI build.
- **Not yet verified:** native compilation, APK artifact, POCO runtime load, 30 runtime F16 markers, synthesis completion, performance and voice quality.

### Next actions
1. Obtain a successful Voice System CI build for the exact implementation commit.
2. On POCO, verify all 30 `[BRAT_DAC_WEIGHT]` records report `runtime_type=F16`.
3. Confirm no DAC convolution weight is loaded through the legacy F32 path and the ARM switch/custom kernel is absent.
4. Run 5–10 syntheses at 4 CPU threads with the journal mode and all other settings unchanged.
5. Compare DAC/Codec timing, app/native RTF, playback integrity and voice quality; update `state.md` and the optimization inventory with measured results only.

## 16. Checkpoint — Config A F16-weight rejection and SnakeBeta cross-test (2026-12-26)

### Config A: final disposition of F16 DAC weights

- Config A means **F16 DAC convolution weights with F32 activations/intermediates/accumulation and F32 computation**. The F16 weights are converted to F32 for the compute path.
- The reduced weight storage improves memory use, but the F16→F32 conversion introduces execution overhead and worsens the speed objective. The user has decided that the memory saving is not worth the performance cost.
- **Decision: reject F16 DAC weights for the speed-focused BRAT Voice path. Return to an F32-weight configuration.** Keep the F16 implementation, reports and raw logs as historical experiment evidence; do not delete or silently relabel them.
- The attempted fully-F16 tunnel was not achieved because GGML matrix multiplication remained on the F32 path. Config A must not be described as fully-F16 compute.
- This decision is independent of the hot 42 °C test below: the conversion overhead and memory/performance trade-off were already known before that thermally degraded series.

### SnakeBeta ON/OFF result on Config A

- Dedicated report: [experiment-config-a-f16weights-snakebeta-results-2026-12-26.md](../activity/experiment-config-a-f16weights-snakebeta-results-2026-12-26.md).
- Raw latest log: [ConfA v16s32 sbOnOff.jsonl](../../scrin/ConfA%20v16s32%20sbOnOff.jsonl).
- The observed SB effect is small and variable, approximately **1–3%**. This does not establish a stable, repeatable end-to-end speedup.
- Compatibility/audio-quality implications remain **inconclusive**; this performance comparison does not prove broad compatibility or incompatibility.
- The latest series is thermally confounded. The user reports earlier tests around **26 °C**, while the phone reached approximately **42 °C** during the final test after the USB-powered cooler was disconnected for charging.
- The hot series shows RTF degradation, with the final hot run reaching approximately 3.4 native RTF. CodecDecode also rose materially in the hot portion. Thermal throttling is a plausible contributor; therefore this is recorded as an observed regression under elevated temperature, **not** as a clean A/B result attributing the slowdown to SB or a precise Config A penalty.
- Do not compare the 42 °C result directly with 26 °C runs as if thermal conditions were matched.

### Operating decision

1. F16 DAC weights are out of the speed-focused configuration; F32 weights are the target.
2. SB remains an unproven, small-effect optimization (roughly 1–3% variation); no compatibility conclusion is claimed.
3. Preserve the Config A/SB experiment and its logs as historical evidence.
4. Any future SB check should be performed on the chosen F32-weight configuration with matched temperature, interleaved/randomized ON/OFF order, and the permanent FULL/SUMMARY journal capability retained.
5. Keep the final-only detailed journal dump behavior; do not change journal architecture as part of this decision.

## 17. Authoritative optimization roadmap — 2026-12-26

This is the user's current authoritative plan. Follow this staged order and update this checkpoint whenever a plan step or substep is completed. Do not ask the user to restate or reconfirm this roadmap.

### Stage I — MATH: optimize the computations themselves

Work through these four independent substeps:

1. **Talker** — optimize the Talker stage's decoding and mathematical operations.
2. **CodePredictor** — optimize CodePredictor and its code-production computations.
3. **Codec Production** — optimize the codec production stage.
4. **Codec Decoder** — optimize the codec decoder stage.
5. **Individual GGML operations (profile-driven)** — inspect profiling data and optimize expensive primitives such as `MUL_MAT`, `CONV_2D`, and any other operations shown to be significant. This is a separate substep, not an assumption that these two operations are necessarily the only targets.

Keep the four model-stage substeps distinct from the profile-driven individual-GGML-operations substep. Select concrete kernels/operations from measured profiles rather than guessing.

### Stage II — CPU: distribute computation across CPU clusters

Work through these two independent substeps:

1. **Stage placement across clusters** — test placement of Talker and Codec stages on the available CPU clusters; establish which cluster placement is best for each workload/stage.
2. **Thread distribution across clusters** — test how many threads to assign to each cluster and how to distribute them. Evaluate combinations to find the placement/thread allocation that gives the best end-to-end result without harmful contention between concurrent stages.

The objective of Stage II is to find the most productive stage placement and thread distribution for this device, based on measured results.

### Experimental rules for both stages

- Use the already established clean F32 baseline. Its identity is settled in the project history; do not ask the user to choose or reconfirm the baseline.
- Change one optimization variable at a time. Keep all other relevant settings fixed.
- Use repeated comparable runs, record temperature/thermal state, and compare against the fixed clean baseline.
- Profile first; prioritize work by measured contribution to total latency/RTF.
- Keep MATH changes separate from CPU placement/thread-allocation changes.
- Preserve the permanent FULL/SUMMARY journal capability and its final-only dump behavior in every build.
- Record each completed step, implementation/build provenance, test conditions, results, decision, and next substep in this checkpoint. Update it after every completed plan step/substep, not only at the end of a stage.

### Current position

- Roadmap defined and user-confirmed.
- Stage I (MATH): not yet started under this roadmap.
- Stage II (CPU): not yet started under this roadmap.
- Immediate work remains the controlled thermal-influence check on the established clean F32 baseline; record its result before beginning the optimization substeps.


## 18. Talker optimization subplan — isolated technologies and combination tree (2026-12-26)

The user has refined Stage I / Talker into a dedicated sequence. This plan is authoritative for the Talker substep and must be followed before moving to CodePredictor.

### Three primary technologies

Evaluate these three independently, one at a time:

1. **A — Gate-Up / SwiGLU computation fusion (packed Gate-Up).**
   - Goal: combine the Gate and Up projections/work where the architecture and tensor layout permit it, reducing separate operation and intermediate-tensor overhead.
   - There was an earlier implementation, later disabled; it is not accepted as proof that the approach is ineffective. Inspect that implementation and its failure/disable history first, then compare it with sound implementations in other existing projects before designing a corrected implementation.
2. **B — GEMM / matrix-multiplication optimization.**
   - First map the actual Talker matrix-multiplication workload: operation shapes, tensor types/layouts, selected GGML kernels, and measured time share.
   - Compare candidate approaches and their implementation in other projects before changing code.
   - Keep Talker-local changes distinct from a general-purpose GGML `MUL_MAT` kernel rewrite. A generic primitive optimization belongs to the separate Stage I profile-driven individual-GGML-operations substep unless the change is demonstrably local to Talker.
3. **C — KleidiAI / ARM DotProd / SDOT path.**
   - Establish which Talker operations and quantized data formats can actually use the path, and verify real dispatch/hit coverage rather than relying on compile-time availability.
   - Inspect existing implementation and prior measurements, then compare with external project implementations before making a change.
   - Treat this as a separate candidate from the deferred ARM NEON FP16×F32 Vector Dot experiment below.

### Required workflow for each primary technology

For A, then B, then C:

1. Inspect our current implementation, previous attempts, commits and logs. Identify exactly what was done before and why it was disabled, inconclusive or unsuccessful.
2. Find and examine relevant implementations in existing external projects. Prefer source code and technical documentation over claims or benchmark headlines. Record what the implementation changes, prerequisites, data types/layouts, correctness constraints and reported trade-offs.
3. Compare the external design with our Talker/GGML execution path. State the expected benefit and concrete failure/regression risks before coding.
4. Implement only this one technology. Do not bundle another optimization, CPU scheduling change, thread-count change or pipeline modification.
5. Verify that the intended path actually executes. Check numerical correctness, synthesis stability, audio quality and end-to-end performance.
6. Run repeated comparable tests against the established clean F32 baseline, holding the permanent journal mode and other settings constant and recording device temperature/thermal state.
7. Record source references, implementation details, commit/build provenance, raw logs, measurements, conclusion and keep/reject decision before proceeding to the next technology.

### Combination tree after independent A/B/C results

Do not start combination testing until all three primary technologies have individual results. Test each directed pair as a fresh controlled configuration, because implementation order may affect integration and performance:

- A → B
- B → A
- A → C
- C → A
- B → C
- C → B

Then test the three-way combination A + B + C, provided the pairwise results and correctness checks justify it. Compare all combinations against the same clean F32 baseline; do not compare only against the immediately preceding modified build. Preserve each configuration and its provenance so that a better result can be reproduced or rolled back.

The final Talker configuration may be one technology, a pair, or all three. Do not assume that stacking every optimization is automatically best.

### Deferred ARM experiment

- Defer **ARM NEON FP16×F32 Vector Dot**. Its previous isolated results were conflicting and did not establish reliable standalone benefit.
- Do not spend the first Talker optimization cycle re-running it alone.
- After A/B/C have been tested individually and in combinations, add this ARM vector-dot path to the best-performing justified configuration(s) and measure whether it provides an additional benefit in combination.
- Keep this deferred vector-dot experiment conceptually separate from candidate C (KleidiAI / DotProd / SDOT); do not silently merge their names or evidence.

### Scope and controls

- This subplan is part of Stage I (MATH), Talker only. CPU cluster placement, thread allocation, affinity and pipeline/scheduling changes remain outside this substep and belong to their designated later stages.
- Profiling Talker's `MUL_MAT` workload is allowed here to understand the stage. A broad GGML primitive rewrite remains reserved for the separate profile-driven GGML-operations substep.
- The clean F32 baseline already established in project history remains the control. Do not substitute Config A/F16 DAC weights or ask the user to select the baseline again.
- Preserve the permanent FULL/SUMMARY journal capability and final-only dump behavior in every build.
- Update this checkpoint after each technology's independent result and after each completed combination test. Do not wait until the entire Talker substep is finished.

### Current Talker position

- Plan split into three primary independent technologies: A (Gate-Up/SwiGLU fusion), B (GEMM/MUL_MAT), C (KleidiAI/DotProd/SDOT).
- ARM NEON FP16×F32 Vector Dot deferred until after the primary technology and combination matrix.
- No new Talker optimization implementation or benchmark is claimed by this planning entry.
- Next action: begin the A investigation—inspect our prior Gate-Up/SwiGLU implementation and compare it with external project implementations before proposing a new implementation.


## 19. Gate-Up integration decision — separate A/B procedures and fallback kernel branch (2026-12-26)

This section refines the Talker A technology from Section 18 and is authoritative for the Gate-Up work.

### Overall decision

Do not begin by writing a fully specialized custom CPU kernel. That is a separate contingency branch, considered only if both integration approaches A and B fail to deliver a worthwhile, correct result.

Prepare and evaluate two independent integration procedures:

- **Branch A — packed Gate-Up projection:** combine the Gate and Up weights in the loader, execute one combined `MUL_MAT`, split the projection result into Gate and Up views, then retain the existing `SwiGLU` graph operation.
- **Branch B — Gate-Up + SwiGLU graph/backend fusion:** integrate the two projections with the `SiLU(Gate) × Up` operation so the graph/backend can avoid materializing full Gate and Up intermediate tensors, if the existing GGML execution model permits this without sacrificing critical optimized matrix-multiplication paths.

These are separate implementations and must have separate integration plans, branches/build provenance, validation and measurements. Do not combine A and B in one experiment.

### Branch A preparation and implementation procedure

1. Inspect the existing Talker loader, Gate/Up tensor naming, tensor dimensions, GGUF storage types, row layout, alignment and weight-loading lifetime.
2. Inspect the Talker graph at the exact projection call sites. Confirm input/output shapes for both single-token decode and multi-token/prefill execution.
3. Reconstruct the packed-weight loader transformation and prove that the packed tensor preserves the original Gate and Up row order and byte representation for every supported tensor type.
4. Check allocation/ownership, fallback behavior, incompatible types/shapes, offsets, row sizes, strides and tensor lifetimes. Do not assume concatenation is safe merely because the two tensors have matching dimensions.
5. Change only the loader and graph representation required for A. Keep the existing SwiGLU operation and all unrelated compute/runtime settings unchanged.
6. Verify graph structure and actual execution markers on-device; confirm that one combined projection executes and the fallback is not silently being used.
7. Compare combined projection outputs and post-SwiGLU outputs against the original two-projection F32 graph, including max/mean absolute error, relative error, NaN/Inf checks and output shape/layout.
8. Only after numerical equivalence is established, run repeated on-device tests and assess end-to-end RTF, TTFA/first chunk, stage timings, PCM integrity, synthesis completion and audible speech quality.

### Branch B preparation and implementation procedure

1. Map the exact Gate/Up projection and SwiGLU graph dependencies and determine where the two projection results are currently materialized.
2. Inspect GGML graph scheduling and CPU backend constraints to establish whether a fused graph operation can compute both dot products and emit `SiLU(Gate) × Up` without losing the optimized kernels currently used by `MUL_MAT`.
3. Evaluate the impact separately for single-token decode and multi-token/prefill shapes.
4. Preserve the original F32 computation semantics and explicitly document any changed accumulation/order/rounding behavior.
5. Implement B independently of A. Do not assume that a fused operation is faster: compare saved intermediate writes/reads and graph overhead against possible loss of optimized GEMM kernels, parallelism or cache behavior.
6. Apply the same graph-execution, numerical, PCM, stability, end-to-end and listening checks required for A.

### Diagnostic journal requirements for both branches

The permanent FULL/SUMMARY journal capability and final-only dump remain mandatory. Extend the journal only where necessary to capture:

- separate Gate projection, Up projection, combined projection and SwiGLU timings where applicable;
- tensor shapes, element counts, data types, strides/layout and selected kernel/backend path;
- loader packing/validation result and fallback reason;
- graph operation counts and markers proving the intended path executed;
- pre-SwiGLU Gate/Up comparison data or bounded numerical summaries, plus post-SwiGLU output error metrics against the F32 reference;
- NaN/Inf, min/max and suitable RMS/error statistics without forcing expensive full-tensor scans into the compute hot path;
- downstream Talker, CodePredictor/codec stage timings, PCM chunk production/integrity and end-to-end synthesis metrics;
- synthesis errors, dropped chunks/events, playback starvation/underruns and device thermal state.

Capture compact counters/timers during computation; defer expensive formatting, serialization and the complete diagnostic dump until the run ends. Do not let FULL/SUMMARY change the actual compute path. Avoid logging every tensor element or adding heavy per-element instrumentation to the hot path.

### Acceptance gates

A candidate does not pass merely because its isolated projection is faster.

1. **Structural correctness:** loader, tensor layout and graph are verified; intended path demonstrably executes.
2. **Numerical correctness:** outputs remain within an explicitly measured tolerance against the original F32 reference, with no NaN/Inf or shape/layout errors.
3. **Speech integrity:** PCM remains valid and complete; synthesized speech is intelligible and has no material new artifacts.
4. **Runtime stability:** repeated long and normal syntheses complete without Talker decode errors, crashes or hangs.
5. **End-to-end value:** repeated comparable phone runs show a worthwhile improvement in full synthesis/RTF, not just a local operation timing win. Record temperature and all relevant fixed settings.

A failure at an earlier gate blocks performance claims.

### Separate contingency branch — fully specialized kernel

- A custom specialized Gate-Up/SwiGLU kernel is **not** the next step after A or an intermediate between A and B.
- It is a separate fallback direction, opened only after the independent A and B procedures have been implemented/evaluated and neither provides an acceptable result.
- Before opening it, record why A and B failed or were insufficient and define the concrete performance opportunity that justifies bypassing existing GGML kernels.
- If opened, it receives its own design, correctness tests, dispatch verification, build provenance and on-device benchmark series.

### Current position and next action

- The decision to keep A and B separate, and to defer a fully specialized kernel, is confirmed.
- No new implementation, source change, build or on-device result is claimed by this checkpoint entry.
- Prepare Branch A first: inspect the actual loader and Talker graph on the established clean F32 baseline, map shapes/types/layouts for decode and prefill, and produce the concrete integration design before changing code.


## 20. Branch A preparation findings — 2026-12-26

### Branch and immutable control

- Created working branch `optimization/talker-gate-up-a-2026-12-26` directly from the frozen clean F32 source commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`.
- The preservation branch `baseline/dac-f32-known-good-2026-12-23` remains untouched. Do not branch from the Config A/F16 experiment.
- Preparation passport: [talker-gate-up-branch-a-preparation-2026-12-26.md](../activity/talker-gate-up-branch-a-preparation-2026-12-26.md).
- Branch creation and documentation do not constitute an implementation or benchmark.

### Exact pinned upstream source inspected

BRAT's Android CMake pins `ServeurpersoCom/qwentts.cpp@f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`.

At this revision:

- `src/talker-weights.h` stores separate `gate_proj_w`, `up_proj_w`, and `down_proj_w` pointers in `TalkerMLP`.
- The loader reads `talker.blk.{layer}.ffn_gate.weight` and `talker.blk.{layer}.ffn_up.weight` independently.
- `src/talker-forward.h` contains two equivalent MLP graph call sites: prefill and batched decode. Both build separate Gate and Up `ggml_mul_mat` nodes followed by `ggml_swiglu_split`; the down projection remains downstream.
- The upstream source already has `gf_load_qkv_fused` in `src/gguf-weights.h`. It validates matching inner dimension and type, allocates a combined tensor and queues the source row-byte ranges at consecutive offsets. This is the closest local precedent for packed Gate-Up weights.
- The upstream graph comments that CUDA can fuse the adjacent Gate/Up/GLU sequence. BRAT's Android build is configured for GGML CPU, with CUDA/Vulkan disabled; therefore this CUDA fusion comment does not prove that the POCO CPU path already performs the same fusion.
- Current BRAT `apply_qwen_diagnostics.cmake` operation timing is scoped to the codec/DAC stage. Talker Gate/Up/SwiGLU timing and path proof are not yet present.

### Branch A design constraints

1. Reuse the QKV packing pattern only after strict Gate/Up source shape, type, row-size, byte-offset and alignment checks.
2. Keep a safe separate-weight fallback for incompatible tensors; record the reason explicitly.
3. Change both prefill and batched decode graph call sites consistently.
4. Derive split-view shapes/strides/offsets from the actual graph input; do not hardcode token/batch width.
5. Preserve the existing `ggml_swiglu_split` and down-projection path.
6. Read actual tensor types from the runtime GGUF/logs; do not assume every tensor in a Q4_K_M model has the same quantization type.
7. Add Talker-specific operation timers and proof markers without changing the FULL/SUMMARY compute path or moving expensive scans/serialization into the hot path.
8. Numerical and speech-integrity gates precede all performance claims.

### Current position

- Branch A preparation is complete at the source-mapping/design level.
- No source implementation, CMake transformation, Kotlin/JNI change, APK build, phone test or performance result has been made.
- Next: implement the isolated loader + graph transformation and minimal Talker journal coverage on `optimization/talker-gate-up-a-2026-12-26`, then build and validate structure/numerics before on-device performance testing.


## 21. Branch A implementation scope — packed Gate-Up + fused GLU as one experiment (2026-12-26)

This section supersedes the Branch A staged validation sequence in Sections 19–20 where it calls for a separate intermediate implementation/test of packed Gate-Up projection while retaining the original SwiGLU. The user has explicitly chosen to implement the complete Gate-Up + GLU path as one integrated optimization experiment.

### Confirmed implementation decision

Implement Branch A as one complete transformation:

1. **Loader:** combine each layer's Gate and Up weights into one packed Gate-Up tensor, with strict validation of source dimensions, tensor types, row sizes, byte ranges, alignment and ownership/lifetime.
2. **Graph projections:** replace the two separate Gate and Up `MUL_MAT` operations with one combined projection using the packed tensor.
3. **Split:** expose the combined projection output as correctly shaped/strided Gate and Up views, deriving dimensions from the actual graph input for each execution mode.
4. **Fused GLU:** replace the existing separate SwiGLU graph operation with the intended fused Gate-Up activation operation implementing the original semantics `SiLU(Gate) × Up`.
5. Apply the transformation consistently to both **prefill** and **batched decode** graph paths. Preserve the downstream down-projection and unrelated runtime behavior.

The loader packing and graph projection change are not to be treated as a standalone intermediate experiment. Likewise, do not stop for a separate phone benchmark of “combined projection + original SwiGLU” before implementing the fused GLU. The target of Branch A is the complete combined-projection + fused-GLU construction.

### Diagnostics and failure localization

Although this is one integrated experiment, its internal stages must remain independently observable. Add compact journal counters/timers and explicit proof/failure markers for:

- Gate-Up source tensor discovery and packing success/failure, including exact fallback/incompatibility reason;
- combined projection dispatch, dimensions/types/layout and proof that one projection executes in both prefill and batched decode;
- output split/view construction and validation;
- fused GLU dispatch, input/output shapes and timing;
- numerical validation summaries against the original F32 semantics, including bounded error metrics and NaN/Inf checks;
- downstream Talker/CodePredictor/codec timings, PCM integrity and end-to-end synthesis outcomes.

Keep the permanent FULL/SUMMARY journal capability and final-only dump invariant. Capture low-overhead counters/timers during compute; defer expensive scans, formatting and serialization. Do not silently use the old separate projection or old SwiGLU path while reporting the fused path as successful. Any fallback must be explicitly marked with its reason.

### Validation strategy

There is no separate intermediate performance gate between packed projection and fused GLU. Validate the integrated result through:

1. source/build/CI checks and structural tests;
2. explicit execution-path markers for loader, combined projection, split and fused GLU;
3. numerical equivalence/correctness against the original F32 computation;
4. short and long on-device synthesis, PCM integrity, intelligibility and stability;
5. repeated comparable phone measurements against the frozen clean F32 baseline, including end-to-end RTF, TTFA/first chunk, stage timings and thermal state.

CI success is the gate to proceed to device validation; it is not proof of on-device correctness or performance. If the integrated implementation fails, use the independent journal markers to localize whether the failure is in packing/loading, combined projection, split/view construction or fused GLU, then repair that component without redefining the experiment as two separate performance trials.

A result with a broken component is not accepted as a successful optimization. The goal is a complete, measurable construction; diagnostic separability is retained so defects can be isolated and fixed.

### Current position

- Branch A's implementation target is now explicitly **packed Gate-Up loader + one combined projection + split views + fused GLU**, as one integrated experiment.
- The previous proposal to phone-test packed projection separately before implementing GLU is withdrawn.
- No source implementation, build, CI result, phone test or performance result is claimed by this checkpoint entry.
- Work begins on `optimization/talker-gate-up-a-2026-12-26`, based on the frozen clean F32 source commit recorded in Section 20.


## 22. Branch A first implementation pass — packed Gate-Up graph patch (2026-12-26)

### Source changes committed

The first source implementation pass is now present on `optimization/talker-gate-up-a-2026-12-26`:

- Added `app/src/main/cpp/apply_qwen_talker_gate_up.cmake`, a configure-time transformation for the exact pinned qwentts.cpp source.
- Included the transformation from `app/src/main/cpp/CMakeLists.txt` after FetchContent populates the pinned upstream source.
- Added `gf_load_gate_up_fused` to the patched `src/gguf-weights.h`. It validates 2D shapes, matching input/output dimensions, matching GGML types, canonical row-byte sizes, GGUF tensor indices, mapped-file offsets and byte bounds before packing the original Gate and Up row bytes into one tensor.
- Extended `TalkerMLP` with `gate_up_proj_w`. Compatible tensors use the packed tensor; incompatible tensors retain the original separate-weight load and emit an explicit fallback reason.
- Replaced both matching MLP graph blocks in the pinned `src/talker-forward.h` with one combined `ggml_mul_mat`, two `ggml_view_2d` zero-copy views and `ggml_swiglu_split`. The down projection and residual path remain unchanged.
- Added named graph tensors and explicit loader/graph path log markers. The graph marker records the packed projection dimensions, token/batch width, view offset and GLU op.
- Added this optimization branch to the Voice CI push trigger so source changes on this branch receive the Android build/test gate.

### Important operator interpretation

At the pinned upstream revision, `ggml_swiglu_split(ctx, gate, up)` is already the GGML SwiGLU activation operation implementing `SiLU(Gate) × Up`. Branch A therefore uses the combined projection output as the backing storage for two zero-copy views and feeds those views to that existing fused activation op. This does **not** claim that a single CPU kernel fuses the matrix multiplication itself with the GLU activation; such a specialized projection-plus-activation kernel remains outside this implementation.

### Current verification status

- Source transformation and build integration are committed, but have not yet been validated by a completed Android CI run.
- Voice CI run for the branch-head workflow-trigger commit is queued: run ID `51878151947`, head commit `00547b8ba6c977def16359c6eda5f13191c073c1`.
- No APK, device execution, numerical-equivalence result, speech-quality result or performance result is claimed.
- The transformation is intended to fail closed when pinned upstream source anchors drift. Build output must be inspected for CMake transformation and compile failures before any APK is treated as usable.
- Next: complete CI, fix any configure/compile/test failures, then add dedicated numerical/graph-path validation before device testing.
