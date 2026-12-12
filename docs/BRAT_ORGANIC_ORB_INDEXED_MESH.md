# BRAT Organic Orb Indexed Mesh Foundation

## Purpose

This milestone turns the backend-neutral Organic Geometry evaluator into a real indexed triangle surface. It is the CPU-side geometry source for a future renderer binding; it does not create GPU resources or draw pixels.

## Mesh contract

- Closed sphere topology with one north pole, one south pole, and latitude rings.
- Longitude seam vertices are duplicated per ring so UV coordinates can span 0..1 without a texture seam interpolation jump.
- Interleaved vertex format: position.xyz, normal.xyz, uv.xy (8 Float32 values per vertex).
- Triangle indices use outward-facing winding and 32-bit integer storage in the backend-neutral contract.
- Position and normal values are sampled from `OrganicGeometryEvaluator` in orb-local space.
- The mesh owns its data and exposes defensive copies for renderer upload.

## Validation

Unit tests verify vertex/index counts, index bounds, non-degenerate triangles, outward winding, finite unit normals, seam continuity, UV range, zero-deformation sphere shape, deformation behavior, tessellation bounds, and defensive-copy behavior.

## Deliberate limitations

- CPU generation is a reference path, not a per-frame GPU deformation implementation.
- No Filament VertexBuffer/IndexBuffer or material is created here.
- No scene object is attached to the renderer yet.
- No claim is made about visual quality until the actual mesh is uploaded and inspected on device.
- Future work may add adaptive tessellation, analytic derivatives, tangent frames, and GPU-side deformation after the first real mesh is visible.

## Ownership

The geometry core owns mesh topology and sampled local-space vertex data. Renderer adapters own GPU buffers and backend resources. Scene transforms remain separate and must not be baked into the mesh.
