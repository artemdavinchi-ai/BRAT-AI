# Qwen3-TTS CPU streaming pipeline: overlap implementation

Status: integrated source work in progress; current PCM handoff change is awaiting CI and device validation. NVIDIA CodePredictor speculative decoding is not yet ported.
Pinned Qwen source: `ServeurpersoCom/qwentts.cpp`
`f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`.

## Intended steady state

- AudioTrack consumes PCM sequence N.
- The codec worker decodes generated code frames N+1.
- The engine thread runs Talker + CodePredictor for frames N+2.

This is actual stage overlap, not merely an asynchronous PCM callback. AudioTrack
remains outside Neural Runtime. The codec stage is stateful and must never mutate
its stream state concurrently.

## Current source integration

The configure-time patcher `apply_qwen_async_codec.cmake` now connects
`brat_bounded_serial_worker.h` to the pinned Qwen `TtsEngine`:

- One dedicated worker owns all runtime `PipelineCodec` operations: streaming
  batch decode, stream reset/restore/prime/snapshot/copy, reference encoding,
  and buffered decode. Model load/free remain outside the worker lifecycle.
- Talker/CodePredictor and Codec use separate GGML backend contexts. The CPU
  backend context contains mutable graph work data and a threadpool; concurrent
  graph computes on one shared context are not assumed safe. The Codec backend
  is created independently (CPU path: half the configured Talker thread count,
  minimum one), so the worker can overlap with Talker without sharing that
  mutable backend state. Model weights are loaded once into their owning
  backend; they are not duplicated across both contexts.
- The separate Codec backend pair is released on every partial-load cleanup
  and normal teardown, after codec graphs and buffers are freed.
- Streaming flushes copy frame IDs and lane callback metadata into owned work
  items. No queued task points into temporary frame vectors or movable slot data.
- The worker returns owned PCM buffers through futures. The engine thread invokes
  the existing JNI callback, preserving the native callback lifecycle.
- The JNI callback hands the owned `FloatArray` to a separate bounded PCM Producer
  queue. A dedicated `BRAT-PcmProducer-*` thread transfers blocks into the existing
  `PcmAccumulator`; the AudioTrack consumer remains on its own playback thread.
  The native callback no longer performs accumulator locking, buffer-capacity waits,
  or per-block journal writes. It waits only when the small handoff queue is full,
  which is explicit bounded backpressure rather than an unbounded producer backlog.
- The PCM Producer owns accumulator writes and stream finish ordering. End-of-stream
  is queued behind all accepted blocks; cancellation clears the handoff queue,
  cancels the accumulator and interrupts both producer and playback workers.
- The handoff queue is bounded (two blocks); the native Codec worker FIFO is also
  bounded to two outstanding tasks (running + queued). Neither can accumulate an
  unbounded utterance.
- The initial T=1 codec flush is collected immediately to protect first-PCM
  latency. Wider steady-state batches remain asynchronous and can overlap Talker.
- Admission, reference priming, retirement, lane compaction, buffered decode and
  shutdown use barriers. A lane cannot be reset, reused or moved while earlier
  codec work is pending.
- The Event Journal receives enqueue, worker begin/end, collection and error
  markers under the `[BRAT_CODEC_ASYNC_*]` prefix.

The Talker path also gains a conditional packed SwiGLU gate/up projection:
compatible GGUF weights are concatenated and executed by one `ggml_mul_mat`,
then split into gate/up views. If the two source tensors have incompatible
shapes or quantization types, the original two-matmul path remains active.
The journal records packed-path hits and fallbacks.

## Correctness and lifecycle constraints

- Code-frame order and callback order are FIFO.
- Codec state has one mutating owner thread.
- Callback user data remains alive until the engine-thread collection barrier.
- Cancellation is applied when results are collected; a cancelled lane is not
  compacted until its outstanding work has completed.
- The first chunk remains a synchronous latency boundary; only steady-state
  batches overlap.
- DAC compute remains F32. No sampling, model weights, seed, quantization,
  voice settings, Android AudioTrack routing or MainActivity behavior is changed.
- Vulkan is absent from the current CPU-only build.

## One consolidated validation

There are no per-feature APKs or experimental build variants. After the agreed
runtime integrations are complete, validate one consolidated APK with one
repeatable Event Journal scenario. Inspect:

- enqueue/start/end/collect timestamps and thread IDs to prove actual compute-stage overlap;
- PCM callback-to-Producer handoff, Producer thread ID, ingress queue depth/wait,
  accumulator transfer wait and Consumer starvation;
- queue depth and worker backpressure;
- Talker, CodePredictor and Codec wall-clock timings;
- TTFA, total generation time, native/session RTF;
- PCM starvation, underruns, sample count and callback order;
- cancellation, lane reuse/compaction and shutdown;
- audio quality against the unchanged baseline.

If the journal shows a regression, fix the integrated source and rebuild the
same APK. Do not create a family of component-specific APKs.

## CPU contention

Overlap is not automatically faster. Talker and Codec share the phone's CPU,
cache and memory bandwidth. The journal must show whether reduced idle gaps
outweigh contention. Do not assume that assigning every core to both stages is
optimal; retain measured, explicit worker budgets.

## Not yet integrated

NVIDIA CodePredictor speculative decoding remains a separate porting task. The
NVIDIA algorithm uses later RVQ heads to draft, a wider multi-token verification
pass, and exact probabilistic accept/residual/bonus sampling. Its documented
greedy-decoding caveat must be preserved: greedy mode falls back to the existing
autoregressive path. No speculative path is considered complete until its CPU
GGML verifier and sampling semantics are integrated and validated.
