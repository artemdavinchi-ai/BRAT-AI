# Pure C engine integration contract

Status: implementation contract / hard preflight gates
Branch: `experiment/qwen-pure-c-engine`
Pinned upstream: `gabriele-mastrapasqua/qwen3-tts`
Upstream revision: `ef339be58a778b062e1c14382347964552eae007`
Target: Qwen3-TTS 12Hz 0.6B CustomVoice on Android arm64-v8a, POCO X7 Pro / Dimensity 8400 Ultra.

## 1. Non-negotiable scope

This experiment contains only:
- the exact Qwen3-TTS 12Hz 0.6B CustomVoice checkpoint and its required tokenizer/codec assets;
- the Pure C inference engine;
- a minimal Android JNI boundary required to invoke that engine;
- correctness guards and measurement instrumentation required to prove the integration.

No GGML inference path, no old Qwen JNI implementation, no HTTP server, no Piper fallback, no LLM, no UI work, no ORB, and no unrelated runtime features are part of the experimental execution path. Existing application files may remain in the branch as build scaffolding, but must not be called by the Pure test harness.

## 2. Confirmed upstream API and model-layout constraint

The pinned Pure C API exposes:
- `qwen_tts_load_ex(model_dir, silent, use_int8, use_int4)`;
- `qwen_tts_unload(ctx)`;
- `qwen_tts_set_speaker(ctx, speaker_id)`;
- `qwen_tts_set_language(ctx, language)`;
- `qwen_tts_set_audio_callback(ctx, callback, userdata)`;
- `qwen_tts_generate(ctx, text, &samples, &sample_count)`;
- `qwen_tts_language_id(name)` and `qwen_tts_resolve_speaker(ctx, name)`.

The audio callback type is `int (*)(const float *samples, int n_samples, void *userdata)`. Output sample rate is 24,000 Hz.

**Critical format incompatibility:** `qwen_tts_load_ex` opens the model directory as Safetensors, opens `<model_dir>/speech_tokenizer` as a second Safetensors directory, and loads Talker, Code Predictor and speech decoder from those assets. Pure's `qwen_tts_gguf.c` is an optional Talker-weight override after that model context has been loaded; it is not a standalone loader for the existing two-file GGUF package.

Therefore the existing BRAT pair:
- `qwen-talker-0.6b-customvoice-Q4_K_M.gguf`
- `qwen-tokenizer-12hz-Q4_K_M.gguf`

must NOT be passed as if they were a complete Pure model directory. Doing so is an invalid integration. The exact upstream 0.6B CustomVoice Safetensors model layout and tokenizer assets have now been pinned in [`PURE_QWEN_06B_MODEL_MANIFEST.md`](PURE_QWEN_06B_MODEL_MANIFEST.md): Hugging Face revision `84120d3482174bce7756cd4bed7a78a57286cbc6`, including both large weight-file SHA-256 values. The package is approximately 2.5 GB decimal (the two Safetensors weights alone are 2,493,919,668 bytes). No silent Base/CustomVoice substitution is allowed.

## 3. Request contract: reject malformed inputs before native entry

The Kotlin/JNI boundary must validate all of the following before invoking Pure:
- model directory is canonical, exists, and is a directory;
- required model config, Talker/Code Predictor Safetensors, and speech-tokenizer assets exist and are non-empty;
- no model path escapes the installed model root;
- model metadata proves the 0.6B CustomVoice checkpoint, not Base or VoiceDesign;
- language resolves to a positive known Pure language ID; Russian must resolve to 2069;
- speaker name resolves against the loaded model's actual speaker map; no guessed fallback;
- text is non-null, non-empty after Unicode whitespace normalization, and contains at least one non-whitespace code point;
- text is valid UTF-8 at the JNI boundary; embedded NUL is rejected rather than silently truncating;
- optional instruction is either null or a validated non-empty string within the configured maximum; whitespace-only instructions normalize to null;
- numeric sampling parameters are finite and inside explicit supported ranges;
- CPU thread count is bounded and explicitly logged;
- output callback is present, PCM sample count is positive, and callback cancellation/error is propagated;
- every native handle has exactly one owner and deterministic unload;
- no request may overlap another request on a non-reentrant context;
- all JNI local/global references are released on every success and failure path.

No default speaker, language, text, or instruction may be substituted after validation failure. Errors must identify the failed field and stage, not be converted into empty strings or generic synthesis failures.

## 4. Native boundary

Use a dedicated Pure JNI bridge and distinct runtime ID. Do not reuse GGML `qt_*` symbols, handles, structs, or C ABI assumptions.

The bridge must:
1. initialize Pure's global CPU/thread state once;
2. load the validated model directory once;
3. verify model dimensions/type and resolve Russian + the configured speaker;
4. configure explicit generation parameters for every request;
5. install a per-request PCM callback and cancellation token;
6. run synthesis under a single-owner lock unless upstream reentrancy is proven;
7. return sample count, chunk count, first-chunk latency, total native duration, and native diagnostic lines;
8. release all temporary PCM and callback references on every exit path;
9. unload the model exactly once.

The callback must not perform expensive PCM inspection, JSON serialization, disk I/O, or synchronous logging. It only transfers the chunk and records cheap counters/timestamps.

## 5. Event journal and native telemetry contract

All events must be correlated by session, request, trace and span identifiers and use monotonic nanosecond timing. Wall-clock time is supplementary only.

Capture all data Pure can expose, without pretending unavailable metrics exist:
- build identity: Pure commit, compiler, NDK, ABI, compile flags, runtime feature flags;
- device identity/capabilities: Android API, ABI, CPU model/topology, online/allowed CPUs, NEON/DotProd/I8MM/BF16 feature detection, thread count;
- model manifest: every required file, canonical path, byte size, checksum, metadata/type/dimensions, selected precision;
- model load phases: config parse, Safetensors open/map, Talker load, Code Predictor load, speech decoder load, embedding/cache setup, post-load validation, total load time;
- request validation: input byte/code-point/token counts, language ID, speaker ID, normalized instruction presence/length, every effective sampling parameter;
- generation phases: tokenization, text prefill, Talker, codec head/sampling, Code Predictor, speech decoder, PCM callback/transfer, finalization and total wall time;
- each generated frame/chunk: sequence, samples, first/last timestamps, callback duration, accepted/rejected/cancelled;
- memory: process RSS/PSS before load, after load, before/after request and peak where Android exposes it; native allocation counters where instrumented;
- outcome: status, native error code/message, cancellation/timeout, zero-output, non-finite PCM, callback rejection;
- performance: audio duration, generation duration, RTF, TTFA, real-time throughput, frame/token counts;
- dropped/truncated diagnostic counts and explicit coverage markers for metrics Pure cannot expose.

Pure's existing verbose output and stderr diagnostics must be captured through a bounded native log sink; do not rely on Android logcat alone. Add explicit monotonic timers around each top-level stage. Where upstream only reports aggregate timing, label it aggregate. Do not fabricate per-kernel timings.

The journal must be bounded, JSONL-exportable, escaped correctly, and report dropped events. It must never block inference on disk I/O. Export happens after a run. Native log overflow must be counted and emitted in the final summary.

## 6. Correctness gates before any device benchmark

### Gate A — asset compatibility
- Pin exact upstream Pure revision and model revision.
- Verify every required file and checksum.
- Confirm actual model type/dimensions from loaded context.
- Confirm Russian ID 2069 and a real speaker ID from the loaded CustomVoice speaker map.
- Prove no Base/VoiceDesign fallback and no missing speech-tokenizer weights.

### Gate B — native contract
- JNI signatures exactly match the Pure C declarations.
- Null, empty, whitespace-only, embedded-NUL, malformed UTF-8, unknown language, unknown speaker, invalid parameter and missing-file tests all fail before inference.
- Every failure path releases handles and JNI references.
- Callback cancellation and callback rejection are propagated.
- No successful request may return zero samples or non-finite PCM.

### Gate C — parity/correctness
- Fixed Russian text, language, speaker, seed and sampling parameters.
- Verify 24 kHz mono Float32 output, finite samples, plausible duration and non-zero RMS.
- Repeat identical seeded runs and compare determinism within documented tolerance.
- Validate streaming chunk concatenation against buffered output where upstream behavior permits.
- Run at least one short and one longer utterance.

### Gate D — Android build
- arm64-v8a Android NDK build only.
- CPU-only first; no Metal/CUDA or other GPU backends. OpenBLAS CBLAS is required for the supported CPU decoder path; do not silently compile the non-BLAS scalar fallback.
- Android links a pinned static OpenBLAS build. The engine owns the thread budget: OpenBLAS stays at one thread while Pure partitions large SGEMM work across its configured CPU pool.
- A725 build flags may enable NEON/DOTPROD/I8MM/BF16 only; never SME/SME2.
- Build one unified CPU Release APK; CI is validation only.
- Do not ask for installation until CI passes and the exact APK artifact is verified.

### Gate E — device measurements
Use one fixed test set and report raw values, not estimates:
- cold load time;
- warm-up time;
- TTFA;
- total generation time;
- audio duration;
- RTF = generation wall time / audio duration;
- chunk count and chunk cadence;
- peak/steady PSS or RSS;
- CPU time/utilization where measurable;
- temperature/thermal state;
- repeat-run variance and failures.

Acceptance filter: any candidate run with RTF >= 1.5 is excluded from the shortlist. Production target remains RTF < 1.0.

## 7. Required test output

Every run must produce:
- `pure_run.jsonl` — ordered raw events;
- `pure_run_summary.json` — exact model/build/device/request identity and measured values;
- `pure_run_errors.txt` — native and JNI failures, if any;
- `pure_run_manifest.json` — model files, sizes and checksums.

No benchmark result is valid unless the model manifest, build identity, and request parameters are present in the same run.

## 8. Explicit non-goals

No changes to response generation, speech recognition, command routing, conversation memory, UI, or unrelated BRAT subsystems. No cloud inference. No comparison runs against the old engine inside the Pure measurement harness. No speculative performance claims.


## First POCO X7 Pro log audit

The first two device sessions generated 49 codec frames (3.9 s nominal audio), but Android accepted only one 3,840-sample callback block (160 ms). The logs also showed a 161–177 s decoder drain and 43.82–48.73 Pure RTF.

The source audit identified four integration defects addressed by the experiment branch:

1. The Android CMake target omitted `USE_BLAS` and OpenBLAS even though the pinned Pure CPU build requires CBLAS. This selected the decoder's scalar/naive fallback while the build still compiled ARM kernels.
2. The Pure decoder worker used `stream_chunk_frames` only as a queue wake-up threshold and consumed all available frames in one decode call. Android now caps each call to the configured quantum (first chunk remains two frames, subsequent chunks ten).
3. JNI applied the Talker generation deadline again inside the PCM callback. A decoder block arriving after that deadline was rejected even when all codec frames had already been generated. Deadline, explicit cancellation, and PCM-consumer rejection are now separate outcomes.
4. JNI previously reported only callback-accepted samples, so Android RTF could be inflated by a truncated callback. The bridge now reports both generated and accepted sample counts, rejects mismatches, and logs effective BLAS/KleidiAI/decoder configuration and packed weight counts.

AudioTrack did write the received PCM and reported no underruns in these sessions; it is not the leading cause. The next single-device run must report full callback coverage, decoder phase timings, scratch-arena reservation, actual OpenBLAS thread count, KAI packed weights, and the native decoder mode.
