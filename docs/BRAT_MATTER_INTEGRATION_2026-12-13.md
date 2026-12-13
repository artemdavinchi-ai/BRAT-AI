# BRAT Matter integration — 2026-12-13

## Scope

The first production integration uses the experimental surface-field solver as the active
matter response behind the accepted Graphics Foundation `PrimaryShapeDynamics` contract.

The experimental tetrahedral solver is deliberately not activated: the repository does not
yet provide a validated volumetric mesh generator, robust boundary embedding, or inversion
prevention. Enabling it now would create a second unverified runtime path rather than a
coherent production mechanism. Its research results remain in
`spike/organic-matter-prototype` for the later comparative gate.

## Integrated data flow

`SurfaceContact` → `UserDeformationInput` → buffered contact samples →
`PrimaryShapeDynamics` adapter → `MatterRestSurface` / `MatterState` →
`SurfaceFieldMatterSolver` → reconstructed `IndexedOrbMesh` → existing renderer.

The adapter:
- preserves the accepted triangle/barycentric contact input and local-space position;
- uses the existing surface topology, including logical UV-seam links;
- maintains dynamic state as offsets from each new rest-geometry frame;
- caps buffered contact samples to a bounded representative path;
- returns geometry with normals recomputed from the actual deformed surface;
- keeps simulation code independent of Filament and UV coordinates.

## Corrections relative to the prototype

- Logical seam pairs now participate in matter connectivity and normal averaging.
- Edge coupling is normalized by rest-edge length to reduce mesh-density sensitivity.
- Contact samples are time-weighted and bounded before entering the solver.
- The active material parameters are explicitly calibrated as initial mobile values.
- The integration uses one active response mechanism; the former independent scalar spring/trail
  implementation is replaced rather than layered on top.

## Known limitations / acceptance gates

- This is a surface-field approximation, not a full volumetric continuum model.
- The tetrahedral candidate remains unselected pending a real volume-mesh pipeline and meaningful
  inversion, contact-embedding and mobile-performance tests.
- The Android unit-test and signed APK workflow must pass before device validation.
- Successful compilation does not establish tactile quality or POCO frame-time performance.
