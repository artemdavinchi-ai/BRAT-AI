# Qwen3-TTS CPU streaming pipeline: overlap design

Status: design gate for the next implementation. This document describes the pinned
`ServeurpersoCom/qwentts.cpp` revision
`f7e9ad57e01b2fb6a3f55785d683e09a19cc0153` as used by BRAT AI.

## Target schedule

For adjacent codec frames/chunks, the intended steady state is:

- AudioTrack consumes PCM sequence N.
- The codec worker decodes generated code frames N+1.
- The Talker + CodePredictor worker generates code frames N+2.

This is a three-stage pipeline, not merely an asynchronous PCM callback. The current
Android AudioTrack consumer already runs independently, but the pinned Qwen engine
still performs Talker decode, CodePredictor, and streaming codec flush in one
`tts_engine_step` sequence. Moving only the JNI callback or enlarging the PCM queue
does not remove that serialization.

## Source facts at the pinned revision

- `tts_engine_step` performs batched Talker decode, per-slot sampling, CodePredictor,
  and then `tts_engine_codec_flush` synchronously.
- `tts_engine_codec_flush` mutates the persistent `PipelineCodec` stream state,
  dispatches callbacks, and drains pending code rows.
- Codec stream state is lane-based. Admission resets/restores a lane; retirement
  compacts lanes with `pipeline_codec_stream_copy_set`.
- The codec state includes causal convolution contexts, transformer KV state, and
  DAC carry/overlap state. It must have exactly one mutating owner at a time.
- The engine also batches slots. Lane membership changes are therefore control-plane
  events, not just queue payloads.

## Safe implementation shape

1. Keep Talker + CodePredictor as the producer. After a frame is complete, copy its
   code IDs and immutable routing metadata into an owned, bounded codec-work item.
   Do not enqueue pointers into temporary vectors or mutable slot storage.
2. Give the codec stage a single dedicated owner thread. Only that thread may call
   stream reset/restore/decode/copy/snapshot functions or mutate codec lane state.
3. Represent lane lifecycle as ordered control events in the same FIFO as frame work:
   lane reset/restore before first frame; flush/barrier before lane compaction or reuse;
   EOS/final flush before completion. Never compact a lane while earlier frames for
   that lane remain queued or in flight.
4. The codec worker emits completed PCM blocks to the existing bounded playback
   queue. Preserve per-utterance sequence numbers so callbacks cannot reorder audio.
5. Apply backpressure at the code-frame queue. The producer may run ahead only by a
   small bounded number of frames; it must wait when full. Do not solve throughput by
   buffering the whole utterance.
6. Cancellation marks a generation/lane epoch. Queued stale work is discarded safely;
   in-flight codec work completes or reaches a defined cancellation checkpoint.
   Callback/user-data lifetime must extend until the worker has retired all work for
   that generation.
7. Shutdown drains or cancels both queues, joins the codec worker, and only then
   destroys the engine, codec state, callbacks, or JNI references.

## Rollout gates

- First add stage timestamps and queue telemetry: enqueue/dequeue time, queue depth,
  codec start/end, callback start/end, frame sequence, lane and generation epoch.
- Keep the new scheduler behind an explicit experimental build/runtime flag.
- Compare identical text, voice, seed, sampling parameters, thread count and thermal
  conditions against the synchronous baseline (at least 3-5 runs).
- Verify sample count, ordering, no duplicated/dropped frames, no underruns, and
  cancellation/shutdown behavior.
- Listen to blinded A/B audio and compare waveform/sample output where deterministic.
  No sampling, weights, quantization, precision, or voice-setting changes are allowed
  as part of this scheduler work.
- Promote only if TTFA does not regress materially, total generation time improves,
  PCM gaps fall, and audio quality is unchanged.

## CPU contention constraint

The POCO X7 Pro CPU has a finite shared compute budget. Running Talker and Codec
concurrently can reduce each stage's individual throughput through contention. The
scheduler must be benchmarked with controlled thread budgets; do not assume that
maximum thread count on both workers is optimal. Start with a conservative split and
measure total wall time, per-stage latency, thermal state, and playback continuity.

## Explicit non-goals

- No unbounded PCM or code-frame buffering.
- No changes to model weights, sampling, seed, quantization, precision, or voice.
- No GPU-only CUDA stream/graph assumptions copied into the Android CPU path.
- No parallel mutation of the stateful codec.

## Experimental implementation started (2026-12-19)

The BRAT branch now carries an opt-in-by-branch implementation of a bounded,
single-thread codec owner:

- `brat_bounded_serial_worker.h` provides one FIFO worker and a maximum of two
  outstanding tasks (running + queued), applying producer backpressure at that bound.
- The pinned-source patcher stages the helper into the fetched Qwen source tree.
- Streaming codec flushes are copied into owned code/audio buffers and submitted to
  the codec worker. Talker/CodePredictor can continue while the codec worker decodes
  the previous batch.
- Codec callbacks execute on the codec worker. A FIFO barrier is required before
  slot retirement so callback user data remains alive until all earlier PCM delivery
  completes. Callback cancellation and decode timing are handed back to the engine
  thread through a result queue.
- Stream reset/restore/prime/snapshot/copy operations, reference encoding, and
  buffered decode are serialized through the same worker to avoid concurrent access
  to the codec object. Lane compaction is queued after prior decode work.

This is an initial implementation, not yet validated. CI must confirm the configure-
time patcher and native compilation; device tests must then verify callback ordering,
queue backpressure, cancellation, shutdown, PCM continuity, TTFA/RTF, and audio quality.
