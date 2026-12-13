# BRAT Organic Geometry Runtime P1

Status: first on-device runtime integration of the Organic Geometry mechanism
Branch: `feature/brat-graphics-foundation`

## What changed

- The Filament scene binding now re-evaluates the indexed orb surface from the frame's shared elapsed time.
- CPU vertex generation is throttled to 24 Hz while Filament continues rendering at the display cadence.
- Only the vertex buffer is refreshed. The indexed topology, index buffer, renderable entity and material instance remain stable.
- The preview uses a deliberately visible but bounded deformation profile so the silhouette change can be inspected on POCO X7 Pro.
- The evaluation camera distance is increased from 3.2 to 4.2 to keep the full object in frame more comfortably.

## Boundaries

This is a first measurable integration, not the final production deformation path. The current CPU evaluator estimates normals, but the current Filament material does not consume mesh normals; dynamic lighting and physically grounded reflections remain later mechanisms. The preview remains isolated from the production home screen.

The 24 Hz CPU path is a validation baseline. It must be profiled for frame time, thermal behavior and battery impact before production use. A GPU-side implementation may replace it while preserving the backend-neutral geometry contract.

## Device acceptance

CI success is not visual acceptance. Install the signed build on POCO X7 Pro and inspect:
- the whole orb remains visible with useful margins;
- the silhouette changes smoothly rather than wobbling or popping;
- surface animation remains continuous while orbiting by touch;
- no visible tearing, flicker, or severe frame drops occur.
