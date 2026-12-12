# BRAT Graphics Data Hub

Status: **first implementation / backend-neutral runtime data boundary**

## Ownership

Graphics Data Hub is the single BRAT-owned exchange point for immutable graphics snapshots and typed runtime events. It does not own assistant policy, microphone lifecycle, Android APIs, rendering resources, simulation clocks or quality decisions.

## Contract

- Stores the latest immutable `GraphicsDataSnapshot`.
- Assigns monotonically increasing snapshot revisions and event sequence numbers.
- Accepts typed events for assistant visual state, normalized audio level, device capabilities, scene visibility and selected quality tier.
- Reduces accepted events into the latest snapshot.
- Broadcasts the resulting snapshot before the corresponding event envelope.
- Supports current-snapshot replay on subscription and idempotent subscription disposal.
- Serializes delivery through an internal queue; reentrant publication is queued behind the message currently being delivered.
- Calls subscribers outside the state lock. A failing subscriber does not prevent delivery to other subscribers; failures are counted for diagnostics.

## Threading and ordering

The hub is thread-safe. Accepted messages are placed in one FIFO queue and drained by one dispatcher at a time. Callbacks execute synchronously on the thread that begins draining. A callback may publish another event; that event is appended and delivered after the current message. Subscribers should remain lightweight and hand expensive work to their owning runtime/renderer scheduler.

## Data flow

`BRAT Runtime` -> typed `GraphicsDataEvent` -> `GraphicsDataHub` -> immutable `GraphicsDataSnapshot` + ordered event envelopes -> graphics mechanisms.

The hub is deliberately backend-neutral and contains no Android, Filament, GLES, Vulkan, Compose or audio-capture types.

## Initial acceptance coverage

- Initial snapshot replay.
- Snapshot-before-event delivery.
- Monotonic revision and event sequence.
- Independent state/audio updates.
- Subscription disposal.
- Subscriber exception isolation.
- Reentrant publication ordering.

This milestone does not yet implement the Graphics Runtime coordinator, renderer abstraction, quality governor, telemetry, GPU simulation or visual effects.
