# BRAT Organic Geometry Foundation

Status: **first backend-neutral geometry reference implementation**
Branch: `feature/brat-graphics-foundation`
Production renderer integration: **not authorized by this milestone**

## Purpose

Establish a deterministic mathematical foundation for the Organic Geometry mechanism before selecting or tuning a renderer implementation.

The geometry layer owns the orb's local-space surface shape. It does not own scene placement, camera transforms, materials, lighting, reflections, assistant state or Android UI.

## Current contract

- `OrbGeometryParameters` remains the immutable configuration input.
- `OrganicGeometryEvaluator` is a pure CPU reference evaluator.
- Input is a non-zero direction, shared-clock elapsed time and a positive base radius.
- Output is `OrbSurfaceSample`: local-space position, unit local-space normal and signed radial displacement.
- Two coherent low-frequency fields provide primary and secondary deformation. There is no random per-sample noise.
- Surface normals are estimated from neighboring deformed surface samples in a stable tangent frame and oriented outward.
- All animation time comes from the caller's shared GraphicsClock. The evaluator owns no clock or mutable phase.

## Important boundaries

This evaluator is a correctness/reference implementation, not a recommendation to evaluate every vertex on the CPU in the production frame loop. A renderer backend may mirror the same field equations in a vertex/fragment shader or another measured implementation.

The finite-difference normal is deliberately explicit and testable. A later renderer may use analytic derivatives or a backend-appropriate normal reconstruction, but it must preserve the same outward orientation and coherent deformation behavior.

Geometry is evaluated in local space. TransformResolver remains responsible for parent/world transforms. Changing deformation must never silently change the object's world placement.

## Acceptance checks in this milestone

- Zero deformation produces a sphere with radial unit normals.
- Deformed samples remain finite and normals remain unit-length and outward-facing.
- Identical inputs produce identical output.
- Invalid directions, times and radii are rejected.
- Unit tests validate the CPU reference behavior.

## Not yet solved

- A watertight indexed mesh or renderer-native surface representation.
- Analytic surface derivatives and high-detail normal reconstruction.
- Multi-scale geometry fields and artist-authored control points.
- Geometry/material coupling for membrane thickness and optical cavity preservation.
- GPU implementation, frame-time profiling, thermal behavior and visual acceptance on POCO X7 Pro.

The orb must still read as a three-dimensional object with glow, reflections and atmosphere disabled. No visual acceptance is claimed by passing these mathematical tests.
