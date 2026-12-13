# BRAT Surface Geometry Snapshot

Status: implementation milestone in progress.

## Purpose

Interaction must query the same geometric surface revision that the renderer displays. A fixed-radius sphere is not an authoritative hit target for a deforming Organic Geometry surface.

## Contract

- `SurfaceGeometrySnapshot` is an immutable CPU-side snapshot.
- Vertex positions, triangle indices, local-space AABB, simulation time, and geometry revision belong to one snapshot.
- The snapshot is built from the indexed mesh that is uploaded to the renderer.
- The renderer publishes a new snapshot only after the matching vertex data has been submitted for upload on the renderer thread.
- Consumers receive the backend-neutral snapshot through `SurfaceGeometrySnapshotProvider`; they do not query Filament or GPU buffers.
- Ray casting transforms a world-space camera ray into entity-local coordinates, performs AABB broad phase, then triangle narrow phase against the exact sampled mesh.

## Semantics and limits

The AABB is the exact axis-aligned bounding box of the sampled mesh vertices, not a tight curved-surface bound. The triangles are the authoritative piecewise-linear surface represented by the rendered mesh.

This milestone does **not** claim to provide:
- an analytic continuous surface between mesh samples;
- a signed-distance field or penetration depth;
- a mathematically certified enclosed volume;
- self-intersection detection or proof of watertight manifold topology;
- a BVH acceleration structure.

The existing mesh has duplicated UV seam vertices. Coincident seam positions make the rendered surface visually continuous, but topology welding/manifold guarantees remain a separate geometry audit item.

## Revision and synchronization

A snapshot is immutable and revisioned. A consumer must use one snapshot for the complete query; it must not mix bounds from one revision with triangles from another. Geometry updates are published atomically after renderer-thread upload submission. If no snapshot is available yet, entity hit testing must return no hit rather than fall back to a guessed radius.

## Next steps

1. Validate build and unit tests on CI.
2. Profile ray-triangle query cost at the current mesh resolution; add a backend-neutral BVH if needed.
3. Add explicit local/world hit information and transform-correct distance/normal semantics for Interaction & Physics.
4. Decide whether future contact physics needs penetration depth, signed distance, or volume queries; do not infer those from the AABB.
5. Keep surface query separate from gesture arbitration and from Organic Behavior.
