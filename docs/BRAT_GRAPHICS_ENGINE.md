# BRAT Graphics Engine — Foundation

Status: **architecture and deterministic runtime foundation**
Implementation branch: `feature/brat-graphics-foundation`
Renderer: Filament 1.75.1 remains an isolated evaluation backend.
Production migration: **not authorized by this milestone**

## Purpose

BRAT Graphics Engine owns the visual simulation and scene description. It does not own assistant logic, speech, command dispatch, memory, or platform policy. It consumes immutable snapshots/events from BRAT Runtime and renders their visual interpretation.

The existing Filament preview remains disposable. The existing Canvas LivingOrbView remains a temporary production baseline until a later integration gate.

## Seven semantic graphics layers

Five primary orb layers:

1. **Organic Geometry** — procedural shape, topology, surface deformation, silhouette.
2. **Liquid Material** — translucency, absorption, thickness, layered surface response.
3. **Dynamic Reflections** — view-dependent highlights, reflections, optical accents.
4. **Volumetric Glow** — emission, bloom, scattering and internal light.
5. **Living Motion** — continuous simulation time, deformation and coordinated motion.

Two auxiliary layers:

6. **Atmospheric Depth** — environment, particles, haze, depth cues and shadows.
7. **Reactive Dynamics** — mapping runtime states/events/audio envelopes to visual parameter targets.

The four semantic scene layers are a separate spatial-composition axis: Background, Midground, Foreground and Stratosphere. They are not additional graphics mechanisms and do not imply four GPU passes.

## Runtime invariants

- One monotonic simulation clock is shared by all graphics layers.
- Render frequency does not define simulation speed.
- Assistant state changes retarget visual parameters; they do not restart animation timelines.
- Loop phase is derived from elapsed simulation time, not resettable per-effect animators.
- Pause/resume resets the delta baseline but preserves elapsed simulation time.
- Large frame deltas are clamped to avoid a single resume/stall causing a visible simulation jump.
- Renderer/backend APIs stay behind BRAT-owned contracts.
- Platform capability discovery is separate from quality selection.
- Rendering work pauses or reduces when the scene is not visible.

## Initial package

`com.bratai.assistant.graphics.core`

- `GraphicsModel`: semantic layer/state/capability types.
- `GraphicsClock`: monotonic, clamped simulation clock and deterministic phase helpers.
- `GraphicsStateTransition`: smooth state target transitions without restarting global motion.
- Unit tests cover time continuity, pause/resume, phase wrapping and transition setup.

## Renderer decision gate

Filament is not accepted merely because the preview compiles. It must demonstrate convincing volumetric liquid membranes, correct depth/occlusion, controlled optical effects, stable frame pacing, acceptable thermal behavior and clean backend isolation on POCO X7 Pro.

The Filament renderer API explicitly provides a frame-pacing-aware `beginFrame` flow and frame history; this must be measured and integrated only after the backend boundary is established. See the [official Renderer API](https://github.com/google/filament/blob/main/android/filament-android/src/main/java/com/google/android/filament/Renderer.java).

## Next milestone

Build an isolated Graphics Foundation preview that consumes these contracts, exposes the seven layer diagnostics and records frame-time data. Do not replace the current launcher screen or assistant UI in this milestone.
