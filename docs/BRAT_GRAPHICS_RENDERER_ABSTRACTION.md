# BRAT Graphics Renderer Abstraction

## Purpose

This milestone defines the backend-neutral boundary between BRAT's CPU-side graphics
runtime and concrete rendering engines. It is an interface and contract layer, not a
renderer implementation and not a visual milestone.

## Contract

- `GraphicsRenderer` defines initialize, attach surface, resize, render immutable frame
  packet, detach surface, recover device, and shutdown.
- `GraphicsRendererCapabilities` reports backend facts after initialization; it does not
  choose quality settings.
- `RendererSurfaceHandle` is an opaque platform boundary. Android and other platform
  surface types are wrapped outside graphics core.
- `RendererFrameResult` distinguishes rendered, unavailable-surface, and recovery-required
  outcomes. Timing is CPU submission time only.
- `RendererRecoveryResult` distinguishes in-place recovery from full reinitialization.

## Ownership and threading

The renderer owns its engine/device, swapchain, GPU buffers, materials, synchronization,
and backend-specific resources. It never owns the platform surface's lifetime. The host
serializes calls on the thread required by the selected backend.

The renderer consumes `GraphicsFramePacket` and must not query assistant logic, the
Graphics Data Hub, microphone APIs, or Android UI state. Backend-specific types must not
appear in this contract package.

## Lifecycle

Normal path: `UNINITIALIZED -> READY -> SURFACE_ATTACHED -> READY -> SHUTDOWN`.

Device/context loss moves the backend to `LOST`. Recovery either restores a usable state,
requires full renderer reinitialization, or reports unsupported recovery.

## Explicitly not included

- No Filament, OpenGL ES, or Vulkan implementation.
- No Android Surface or Activity dependency in graphics core.
- No GPU resource creation, shader/material compilation, mesh upload, or draw calls.
- No automatic backend selection or quality policy.
- No production orb or MainActivity integration.

Filament remains a candidate backend behind this interface. The evaluation Activity remains
isolated until a concrete adapter is implemented and tested.

## Next

Implement the first concrete Filament adapter with surface lifecycle, frame packet
consumption, resource ownership, and context-loss recovery. Then add backend conformance
tests and device capability/quality selection without leaking backend details into Runtime.
