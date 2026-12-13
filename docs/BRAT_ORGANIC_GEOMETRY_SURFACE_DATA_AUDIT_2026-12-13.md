# BRAT Organic Geometry & Surface Data — Audit

Date: 2026-12-13
Branch: `feature/brat-graphics-foundation`
Audited head: `514ad52b188023598bfc3cd89ef403d59d0dee68`
Scope: existing Organic Geometry, Shape Dynamics, Surface Data, indexed mesh, Surface Frame Stream, and current Filament consumption path.
Status: audit only; no implementation changes authorized or made by this audit.

## Executive summary

The branch already contains a meaningful backend-neutral Organic Geometry foundation:
- deterministic local-space surface evaluation;
- bounded radial Shape Dynamics;
- a UV-independent semantic SurfaceData contract;
- immutable surface-frame and topology snapshots;
- an indexed organic sphere mesh generator;
- a Filament adapter with asynchronous CPU geometry updates.

The foundation should be extended, not replaced. However, the semantic surface contract is not yet the actual data path used by the current Filament binding, and the present geometry model remains a radial deformation of a spherical reference surface.

## Findings

### OG-01 — Geometry model is radial and sphere-parameterized
`OrganicGeometryEvaluator` evaluates two coherent direction-space fields and converts their sum into a radial displacement from a base sphere. This supports coherent silhouette variation, but not general local surface displacement, tangential motion, localized contact deformation, or arbitrary rest surfaces.

**Impact:** future touch/pressure interactions cannot be expressed as first-class localized shape contributions using the current evaluator alone.

**Direction:** retain the current evaluator as a valid shape contribution/reference implementation. Evolve Organic Geometry around a more general surface/shape-contribution model; do not discard existing behavior.

### OG-02 — Shape constraints are not a complete geometric validity model
`SphericalShapeConstraints` bounds inward/outward radial displacement. It explicitly does not guarantee curvature quality, absence of folds, surface orientation preservation, or self-intersection freedom. `ShapeDynamicsEvaluator` combines scalar radial contributions; the main evaluator currently performs its own scalar sum and applies the same radial constraint directly.

**Impact:** radial bounds are a useful first safety envelope, not a general validity guarantee for future organic deformation.

**Direction:** keep radial limits as one constraint family. Add further validation only when the geometry representation and target operations require it; avoid pretending radial clamping proves general surface validity.

### OG-03 — Geometric-normal capability can overstate the fast-path result
When `calculateNormal=false`, `OrganicGeometryEvaluator` returns the normalized radial direction as the sample normal. The returned `OrbSurfaceSample` still advertises `GEOMETRIC_NORMAL_LOCAL`.

**Impact:** a consumer may interpret an approximation as the actual normal of the deformed surface.

**Direction:** make normal quality/availability explicit. Either do not advertise a true geometric normal on the fast path, or represent the approximation as a distinct semantic attribute. Do not silently change the meaning of the existing attribute.

### SD-01 — SurfaceData is backend-neutral, but the frame stream is not the active renderer bridge
`SurfaceData` correctly describes local-space geometric attributes without requiring UVs. `SurfaceFrameStream` validates immutable topology/vertex snapshots and revisions. The current `FilamentOrbSceneBinding`, however, generates/consumes `IndexedOrbMesh` directly and uploads interleaved vertices itself; it does not consume `SurfaceFrame` snapshots.

**Impact:** the intended shared surface contract is not yet the common boundary between geometry producers and renderer consumers.

**Direction:** define and test the producer-to-stream-to-consumer path before expanding material/effect consumers. Keep Filament-specific upload code behind the renderer adapter.

### SD-02 — Surface stream semantics are currently narrower than the full SurfaceData contract
The current vertex layout supports position, geometric normal, and UV0. SurfaceData additionally describes rest position, surface direction, displacement, elapsed time, and an optional tangent frame. These do not all need to be vertex attributes, but their delivery/derivation rules must be explicit for consumers that need them.

**Impact:** the existence of the interface alone does not yet guarantee that every surface consumer can access the semantic data it needs.

**Direction:** distinguish per-vertex attributes from per-frame/per-surface metadata and derived signals. Do not force all semantic data into one interleaved vertex buffer.

### OG-04 — Indexed mesh has a duplicated UV seam
The mesh generator duplicates the first/last vertex of each latitude ring to support UV0 continuity. Tests verify coincident positions and normals, but the duplicated seam vertices are not welded in index connectivity.

**Impact:** acceptable for current rasterization, but not equivalent to a welded manifold topology for adjacency-dependent operations, simulation, or topology analysis.

**Direction:** preserve optional UV seam mapping, but do not make UV-seam topology the canonical identity of the organic surface. Evaluate seam-free or remapped representations when a consumer actually requires manifold adjacency.

### FIL-01 — Current Filament path remains a prototype consumer
The binding uses a shared mesh, takes geometry parameters from the first visible orb, updates CPU-deformed vertices on a conservative 24 Hz cadence, and uploads them at a render-frame boundary. The material currently uses UV0 for its flow/ridge pattern. This is a practical mobile prototype, not the final surface/material architecture.

**Impact:** independent per-entity geometry, UV-independent material coordinates, and a unified surface revision path are not yet established.

**Direction:** retain Filament as a backend implementation. Do not move renderer-specific resource management into Organic Geometry or the backend-neutral runtime.

## Documentation drift

`BRAT_ORGANIC_GEOMETRY_FOUNDATION.md` still lists an indexed mesh as not yet solved, while `OrganicOrbMeshGenerator` now exists. The mesh does exist, but its UV seam is duplicated and therefore does not yet prove welded manifold topology. The documentation should be reconciled after the architecture decisions are made.

## Verified baseline

GitHub Actions run `49116982506` for commit `bb9a2fda82605f9ce6f51be8e17ec6cf31dbc212` completed successfully. Its `build` job completed the step `Run unit tests and build signed Release APK` successfully. This confirms the accepted Build #330 baseline, not the completion of the audit findings.

## Recommended next work sequence

1. Decide the authoritative surface representation and its semantic contract.
2. Define how Organic Geometry publishes immutable surface revisions.
3. Connect the existing SurfaceFrameStream to a renderer-neutral consumer boundary.
4. Clarify geometric-normal quality semantics.
5. Define shape contributions so radial fields remain supported while localized/non-radial deformation can be added later.
6. Reconcile mesh topology and UV mapping without forcing UVs into geometry identity.
7. Only then extend Filament consumption and profile the mobile implementation.

No code rewrite is recommended before these contracts are agreed and tested.
