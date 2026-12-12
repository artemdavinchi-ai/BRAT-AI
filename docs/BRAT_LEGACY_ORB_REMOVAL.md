# Legacy Orb Removal Decision

Date: 2026-12-13
Branch: `feature/brat-graphics-foundation`

## Decision

The previous Canvas-based 2D orb and the P1 GLES2 fullscreen-quad optical prototype are retired. They are not a foundation, fallback renderer, or source of implementation details for the new BRAT graphics engine.

## Removed runtime pieces

- `LivingOrbView`: Canvas drawing, monogram, radial gradients, procedural rings and particles.
- `GlassPalette`: palette state used only by the retired orb.
- `LivingOrbGlView`: GLES2 fullscreen quad and screen-space shader.
- `LivingOrbPreviewActivity`: laboratory for the retired quad renderer.
- The corresponding Glass UI orb instance, animation handles, audio-level forwarding, and drawer launch entry.
- The retired preview activity registration from AndroidManifest.

## Runtime boundaries preserved

- `MainActivity` still owns speech recognition and microphone permission flow.
- `GlassUi` still owns presentation of status, transcript and microphone button.
- Status changes update the microphone button label only; they do not call a retired renderer.
- Audio RMS callbacks no longer forward values to an orb view.
- No microphone capture is started by graphics code.

## Graphics data contracts retained

The following backend-neutral contracts remain part of the new engine and must not be deleted merely because their names contain "Orb":

- `LivingOrbParameters` and its geometry/material/optics/motion parameter groups.
- `OrganicGeometryEvaluator` and `OrbSurfaceSample`.
- `GraphicsClock`, `GraphicsStateTransition`, and semantic graphics state.
- Spatial, transform, viewport, camera and scene models.
- `SceneComposer` and immutable `GraphicsFramePacket`.

These are data and geometry contracts, not the retired 2D implementation.

## Filament status

`FilamentOrbPreviewActivity` remains an isolated, non-exported 3D renderer evaluation screen. It is not wired into the production UI or assistant runtime. It is retained only as a real-geometry/backend workbench while the new mesh pipeline is built and validated.

## Required verification

A successful CI run must pass unit tests and produce the signed Release APK. Source inspection must confirm there are no references to the deleted classes or obsolete UI callbacks.
