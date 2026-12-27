# BRAT Qwen3-TTS Performance Audit

## Scope and guardrails

Target: the existing Qwen3-TTS 0.6B CustomVoice Q4_K_M runtime on Android, on the active feature branch only. Keep the existing VoiceController production route and the single continuous utterance. Do not split text into independently synthesized sentences. Do not trade voice quality or prosodic continuity for latency. No APK installation is required for intermediate audit work.

This document separates confirmed implementation constraints from hypotheses. The single captured user trace is a baseline observation, not a statistically valid benchmark.

## Observed baseline

Trace: `d1a6d195-70e9-4d4f-b5e7-3ac50ac4111d`, text “Который час?”, Amelia/Vivian.

| Metric | Observed |
|---|---:|
| Runtime prepare | 5,115 ms |
| Synthesis | 20,520 ms |
| Produced audio | 4,800 ms |
| Synthesis RTF | 4.275 |
| AudioTrack start after synthesis completion | 157 ms |
| Playback duration | 4,861 ms |
| Core routing to response text | about 13 ms |

Interpretation: core routing is not the measured bottleneck in this trace. The model generated 4.8 seconds of audio in 20.52 seconds. The 5.115-second prepare cost must be classified as cold or warm before deciding whether it is recurring. The trace does not contain TTFA because the current app path buffers the complete waveform before playback.

## Confirmed implementation constraints

### A. Inference backend and compute

1. Android CMake explicitly sets `GGML_NATIVE=OFF`, `GGML_OPENMP=OFF`, `GGML_VULKAN=OFF`, CUDA/Metal/BLAS off, CPU on.
2. No explicit `GGML_CPU_ARM_ARCH` or equivalent ARM feature selection is configured by this project. The exact generated compiler flags and selected kernels have not yet been captured; do not assume that every SIMD path is disabled.
3. JNI hard-codes `params.device = "CPU"`, `use_fa = false`, `max_batch = 1`.
4. The pinned upstream backend chooses CPU thread count using `hardware_concurrency()/2`, with a minimum of one. The POCO X7 Pro's Dimensity 8400 Ultra is an eight-core all-big-core design using Cortex-A725 cores (different frequency/cache tiers, not a conventional little-core cluster). The current heuristic can therefore select only four of eight cores. Whether four or eight is faster still depends on memory bandwidth, scheduling and thermals; benchmark 1..8 rather than assuming.
5. Both installed artifacts are named Q4_K_M: the 0.6B CustomVoice Talker and the shared tokenizer/codec GGUF. The tokenizer is not uniformly Q4: upstream quantization policy preserves RVQ codebooks, input/output projections and selected 1D tensors in F32, uses F16 for non-alignable convolution kernels, and quantizes other eligible tensors. The Talker GGUF quantizes the Talker LM and its Code Predictor MTP head. Exact tensor-type histograms for the installed files have not yet been captured. Quantization is therefore a major quality/performance candidate, not a settled detail.
6. Upstream exposes internal profiling for prompt build, prefill, Talker decode, Code Predictor, codec decode and total timing. The app currently does not surface a structured per-stage profile.

### B. Streaming and PCM transfer

1. Pinned upstream exposes `qt_tts_params.on_chunk`. The callback receives decoded mono Float32 PCM at 24 kHz. It is called from the internal compute worker and must not call back into the Qwen API. It must hand samples to a consumer queue rather than perform blocking audio playback.
2. The current JNI does not set `on_chunk`. It calls buffered `qt_synthesize`, receives the complete `qt_audio`, allocates one Java `FloatArray`, copies the entire waveform with `SetFloatArrayRegion`, then frees native audio.
3. Kotlin `QwenNativeApi.synthesize` returns a complete `FloatArray`; `Qwen3TtsRuntime` wraps it in `VoiceAudio`.
4. `VoiceController` only transitions to PLAYING after synthesis returns. Therefore no sound can begin while inference is still running.
5. `AndroidAudioTrackPlayback` already uses `AudioTrack.MODE_STREAM`, but only streams a complete in-memory array. It writes blocks of up to 4,096 Float32 samples (about 171 ms at 24 kHz) and polls playback completion every 5 ms.
6. The current architecture creates at least one full native-to-Java waveform copy before AudioTrack consumes the samples. Peak PCM memory and copy cost have not been profiled. For short utterances this may be small relative to inference, but it is unnecessary in a streaming design.

### C. Runtime lifecycle and orchestration

1. `Qwen3TtsRuntime.prepare` is called for each request, but the runtime caches a prepared key based on model version and actual GGUF paths. Same-model profile changes should reuse the resident native handle.
2. The measured 5,115 ms prepare must be split into process-cold initialization, model load, metadata validation and warm reuse. Do not treat it as a per-request cost until proven.
3. `Qwen3TtsRuntime.synthesizeInternal` serializes access to the native handle. This protects runtime state but means a single handle cannot synthesize concurrent utterances. For the current interactive single-user route this is likely intentional, not automatically a defect.
4. `VoiceController` uses a single-thread executor and replacement/cancellation semantics. Queueing multiple TTS requests is not the current product behavior; do not add a queue that changes it.
5. Cancellation is shared through the native handle. Audit the narrow race between Kotlin cancellation checks and JNI resetting the native cancellation flag when implementing streaming.

### D. Audio output

1. AudioTrack uses native 24 kHz mono Float32 output; no application-level resampling is present.
2. AudioTrack is started only after complete synthesis. This is the dominant avoidable perceived-latency constraint.
3. The 4,096-sample write block and minimum AudioTrack buffer need measurement under incremental input. Tune only with underrun and latency data.
4. Completion polling at 5 ms is a small possible tail-latency/wakeup cost, not a plausible explanation for the 20.52-second synthesis duration.

## Loss register and priority

| ID | Area | Status | Expected impact | Required action |
|---|---|---|---|---|
| P1 | Buffered synthesis prevents early playback | Confirmed, architectural | Very high TTFA/perceived latency; no direct compute speedup | Connect upstream chunk callback to bounded PCM queue and incremental AudioTrack session |
| P2 | CPU thread heuristic uses logical/2 | Confirmed heuristic; suitability unverified | Potentially high total synthesis time | Benchmark thread counts 1..available cores on device; record actual worker count and thermal state |
| P3 | ARM CPU build feature selection | Confirmed configuration gap; actual kernel impact unverified | Potentially high total synthesis time | Capture compile commands and runtime backend/kernel logs; select safe ARM target/features supported by device |
| P4 | No per-stage Qwen timings in app journal | Confirmed | Indirect; prevents locating compute bottleneck | Capture upstream profiler/log callback into bounded native diagnostics and export per trace |
| P5 | Full native waveform to Java array copy | Confirmed | Medium memory/bandwidth overhead; peak PCM duplication | Remove full-buffer copy from production streaming path; bounded chunk handoff |
| P6 | CPU-only backend; Vulkan disabled | Confirmed | Unknown; GPU may or may not improve end-to-end | Evaluate Android Vulkan/Mali support as a separate measured candidate; retain CPU fallback and do not assume GPU wins |
| P7 | Cold model preparation | 5.1 s observed once; recurrence unknown | High on cold start, low if resident | Measure cold init, first synthesis, warm synthesis and profile switch separately |
| P8 | AudioTrack write/buffer sizing | Confirmed current values; impact unknown | Low/medium TTFA and underrun resilience | Benchmark chunk sizes and buffer depth during streaming |
| P9 | Unseeded production sampling | Confirmed (`seed=-1`) | A/B comparison noise, not necessarily speed loss | Use fixed seed in benchmark runs only; preserve production defaults pending quality decision |
| P10 | Thermal throttling / scheduler contention | Not measured | Potentially high and variable | Capture temperature/clock/CPU load and repeat sustained runs |
| P11 | Memory bandwidth / allocation pressure | Not measured | Potentially high for CPU inference | Capture native/RSS/PSS, allocation and page-fault data during representative synthesis |
| P12 | Text/token length effects | Not measured across samples | Potentially high; output length drives autoregressive work | Benchmark short/medium/long text and record generated frames/tokens and audio duration |\n| P13 | Q4_K_M precision of Talker and tokenizer GGUF | Confirmed filenames; per-tensor types not yet inspected | Potentially high for voice fidelity and compute/memory tradeoff | Compare current Q4 with Q8 Talker and Q8 tokenizer independently where memory permits; inspect tensor-type histograms and listen to matched-seed outputs |

## Implementation plan (one coherent optimization package)

1. **Observability first, inside the same package:** expose upstream stage timings, actual CPU thread count/backend selection, model load timing, generated frame/token counts, PCM chunk timestamps, queue depth, AudioTrack underruns, and thermal/device context. Keep diagnostics bounded and exportable.
2. **Continuous streaming path:** use the upstream stateful chunk callback. The callback must only copy/enqueue PCM and return; a separate consumer feeds AudioTrack. Use bounded buffering with explicit cancellation, completion, error propagation and backpressure. Do not drop audio and do not split the utterance into independent sentences.
3. **Compute configuration:** add a controlled thread-count setting for benchmark builds/runtime, compare 1..N threads on the actual device, then select the best stable point. Inspect ARM compile flags and enable only supported optimized kernels. Do not set `GGML_NATIVE=ON` blindly for a cross-compiled Android build.
4. **Backend experiment:** investigate Vulkan support for the exact Android/Mali device and pinned GGML revision. Treat it as an optional experiment; compare total latency, TTFA, memory, thermals and quality against the optimized CPU path.
5. **Quantization/quality sweep:** compare current Q4 Talker + Q4 tokenizer against Q8 Talker with Q4 tokenizer, and Q4 Talker with Q8 tokenizer. This isolates whether quality loss comes primarily from the autoregressive model or the codec. Consider BF16 only if the measured memory budget permits. Use identical text, speakers and fixed seeds; listen to the results.\n6. **Audio sink tuning:** tune AudioTrack write granularity and buffer size against queue behavior and underrun counters. Keep 24 kHz Float32 unless measurement proves a better output format without quality loss.
6. **Lifecycle:** measure and preserve resident model reuse. Consider preloading only if cold-start measurements and resource budget justify it; do not increase background memory pressure blindly.
7. **Quality protection:** fixed-seed benchmark comparisons, identical text/profile/model/sampling settings, multiple repetitions, and listening comparison by the user. Any speedup that changes timbre, pronunciation, intonation or continuity is rejected.

## Benchmark protocol and acceptance gates

- Record device model, Android build, app commit, model file hashes/quantization, runtime version, backend, CPU thread count, battery/thermal state and background load.
- Separate cold process/model initialization from warm requests and profile switches.
- Use the same short, medium and long Russian test texts for both profiles. Repeat each case at least three times; use a fixed seed for controlled A/B comparisons.
- Report median and spread for TTFA, total synthesis time, RTF, stage timings, audio duration, memory peak and underruns.
- Compare buffered reference output and streaming output using identical seed/settings. Verify continuous output and no missing/reordered chunks. The upstream streaming path is expected to preserve the stateful codec sequence; confirm by listening and waveform comparison.
- Acceptance requires: materially earlier first audible audio; no regression in total synthesis time unless justified by a measurable resource/quality gain; no underruns, gaps, duplicated samples or cancellation leaks; unchanged perceived voice quality and prosodic continuity.
- Do not request an APK install until the complete package passes CI and is ready for one end-to-end device test.

## Current conclusion

The strongest confirmed architectural loss is the buffered JNI/runtime contract, which prevents early playback and forces a complete waveform copy. The strongest compute candidates are CPU thread selection and ARM kernel/build configuration. The largest unknowns are per-stage compute cost, cold-vs-warm initialization, thermal behavior, memory bandwidth, and whether Vulkan helps on this device. These unknowns are explicitly instrumented in the optimization package rather than guessed.


## EMLL correctness investigation checkpoint — 2026-12-27

This is a correctness/diagnostics investigation, not a performance optimization result.

- The EMLL path was active in five controlled synthesis runs (3,940 SGEMM calls total; 788 per synthesis), but each output contained 124,800 PCM samples (5.20 s / 65 frames) instead of the known-good 90,240 samples (3.76 s). The voice/utterance trajectory also changed.
- Do not interpret the faster reported RTF as an accepted win: output equivalence failed. Do not trim the waveform; the extra frames originate upstream in the autoregressive generation trajectory.
- The leading hypothesis is a semantic mismatch in the GGML-to-EMLL matrix mapping (layout/packing, strides, batch addressing, offsets or partitioning). The exact first divergent operation remains unknown.
- A diagnostic implementation that recomputed every output dot product after EMLL was an implementation mistake: it duplicated substantial matrix work and made synthesis extremely slow. A sampled scalar calculation is also outside the passive-journal requirement.
- The required journal is observation-only. It records operations and already-available metadata (tensor names/types/shapes, strides, pointers, batch mapping, M/N/K, worker partition and EMLL flags) and must not read/scan tensor contents, hash buffers, recompute outputs or alter production results.
- CI #597 for commit `63e49dbd5559fc8ec18ca6d6267858bbd8548b3e` failed in native compilation because the injected C block has unbalanced braces. No signed APK artifact exists for that commit. See the existing EMLL activity passport for the compiler failure and next-session plan.
- Next: repair block structure, build through the push workflow, collect one compact EMLL journal, then add the same passive journal to the clean F32 baseline. Compare traces to find the first suspicious operation. Performance testing stays frozen until the output returns to 90,240 samples with the expected voice.
