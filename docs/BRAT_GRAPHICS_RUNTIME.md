# BRAT Graphics Runtime

Status: **first coordinator implementation / CPU-side frame orchestration**

## Responsibility

Graphics Runtime coordinates the shared simulation clock, state transitions, Graphics Data Hub and Scene Composer. It is the single orchestration boundary for preparing renderer-facing frames.

It does not own assistant policy, Android lifecycle, audio capture, renderer/GPU resources, or the implementation of visual effects.

## Lifecycle

- `NEW` -> `RUNNING` via `start`.
- `RUNNING` -> `PAUSED` via `pause`.
- `PAUSED` -> `RUNNING` via `resume`.
- Any non-stopped state -> `STOPPED` via `stop`.
- `STOPPED` may start again; accumulated simulation time is retained.
- Frame preparation is accepted only while running.

The host supplies monotonic nanosecond timestamps. Pause/resume resets the clock's delta baseline, not elapsed simulation time.

## Frame flow

1. Advance the shared GraphicsClock.
2. Read the latest immutable GraphicsDataSnapshot.
3. Retarget/sample GraphicsStateTransition without resetting its timeline.
4. Compose scene nodes and parameters into an immutable GraphicsFramePacket.
5. Return the packet together with the data revision, transition sample and a render-visibility hint.

Hidden scenes continue to accept events and advance the simulation clock; `shouldRender=false` tells the host renderer to skip drawing. This avoids conflating visibility with lifecycle or event delivery.

## Threading

Frame/lifecycle operations are serialized by the runtime. Graphics Data Hub remains independently thread-safe. Hub snapshot notifications update the transition under the runtime monitor; frame preparation also reconciles against the latest snapshot to avoid a stale transition if publication and rendering race.

## Validation

Tests cover frame composition, event-to-transition flow, continuous retargeting, hidden-scene behavior, pause/resume delta reset, restart semantics and invalid lifecycle use.

## Deliberate non-goals

This milestone does not create GPU commands, choose a renderer backend, allocate meshes, evaluate the seven visual mechanisms or display an orb. Renderer Abstraction and the quality/diagnostics systems remain separate upcoming stages.
