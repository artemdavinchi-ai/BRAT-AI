# BRAT Filament Renderer P0

## Scope

This milestone adds the first concrete implementation of the backend-neutral
`GraphicsRenderer` contract. It owns Filament engine-side resources and adapts an
Android `Surface` through `AndroidFilamentSurface`.

P0 validates backend initialization, surface attachment, viewport updates, frame submission,
surface detachment, shutdown, and best-effort engine recreation after device loss.

## Explicit rendering boundary

P0 intentionally clears the transparent target only. It does not claim to render scene
objects, an orb, materials, lighting, or effects. Scene-object binding and GPU mesh/material
upload are a separate milestone.

## Ownership

- The adapter owns Engine, Renderer, Scene, View, Camera, and SwapChain.
- The host owns the Android Surface and controls its validity and generation.
- The adapter never releases or destroys the borrowed Surface.
- Calls are serialized by the host on the renderer thread.
- Core contracts remain free of Android and Filament types.

## Frame behavior

A frame packet supplies viewport and camera intent. The adapter applies viewport dimensions,
camera position, and projection parameters, then submits a Filament frame. The current P0
camera aims at the world origin; quaternion orientation is not yet mapped and will be added
with the scene-binding milestone.

The reported submission duration is CPU-side wall time around Filament's frame submission;
it is not a GPU execution measurement.

## Recovery

When rendering fails, the adapter enters LOST and reports RECOVERY_REQUIRED. Recovery
recreates engine-side resources and, if the borrowed surface remains valid, recreates the
swap chain. If recreation fails, the renderer remains LOST and reports that full
reinitialization is required.

## Known limitations

- No SceneObjectId-to-renderable binding.
- No mesh, material, texture, lighting, or post-processing upload.
- No device-specific capability query yet; maxTextureSize is a conservative mobile baseline.
- No production Activity or assistant integration.
- The legacy Filament evaluation Activity remains isolated until this adapter passes CI and
  device validation.
