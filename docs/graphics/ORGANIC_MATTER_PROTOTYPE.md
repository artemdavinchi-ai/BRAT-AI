# BRAT Organic Matter Prototype

Status: Stage A validated; surface-field and first tetrahedral candidates added for comparison  
Base: `feature/brat-graphics-foundation`  
Scope: isolated simulation prototype; no production Runtime replacement in this phase.

## 1. Intent

The ORB is a cohesive, organic soft body with a viscous response. It must not behave like an inflated rubber balloon, a rigid shell, a gas cloud, or a collection of independently animated surface vertices.

The target response combines:

- continuity: a local touch influences a connected region of matter;
- viscosity: motion is resisted and redistributed over time rather than producing a sharp spring-back;
- cohesion: neighboring regions remain part of one continuous body;
- volume stability: local indentation redistributes shape instead of creating an arbitrary crater ring or collapsing the whole form;
- memory: after the pointer leaves, the disturbed state persists briefly and relaxes naturally;
- bounded mobility: the body retains a recognizable overall silhouette without appearing rigid.

This is a visual simulation model, not a claim of physically exact fluid or continuum mechanics.

## 2. Current implementation diagnosis

The existing `PrimaryShapeDynamics` stores one displacement and velocity per rendered mesh vertex and integrates:

`a = stiffness * (target - displacement) - damping * velocity`

This is a damped spring response toward a target surface. It has no explicit neighbor-coupled material transport, no volumetric state, and no pressure/volume constraint. Slowing its recovery cannot turn that architecture into a genuinely viscous response.

The current `UserDeformationEvaluator` also hard-codes a compressed core plus a raised annular shoulder. The ring is therefore an authored feature of the input profile, not an emergent consequence of matter redistribution.

The current implementation remains useful as a baseline for comparison. It must not be silently extended into the new solver.

## 3. Prototype architecture

The prototype will be renderer-independent and isolated from production graphics runtime.

### 3.1 Matter state

The simulation owns a coarse, persistent state independent of the high-resolution render mesh:

- particle/node positions and velocities;
- rest positions and mass weights;
- volume-element topology;
- deformation/strain state;
- contact impulses or forces;
- material parameters;
- simulation time and topology revision.

The render mesh is an output surface reconstructed from this state. Render vertices must not each become independent physical springs.

### 3.2 Coarse volumetric simulation

First candidate: a low-resolution volumetric soft-body lattice represented by tetrahedral elements, with a much denser render surface.

The volumetric model is investigated because it gives the solver an interior through which loads can propagate. A surface-only model may remain a fallback if the volumetric prototype cannot meet mobile performance targets.

The prototype must compare at least:
1. a coupled surface-field approximation;
2. a coarse volumetric tetrahedral model.

Do not commit to a high-resolution volumetric solver before measuring cost on representative mobile hardware.

### 3.3 Constraint and material response

Investigate an XPBD-style constraint solver as the numerical framework, not as the material model by itself.

The candidate response contains separate mechanisms:

- volume preservation / bounded volume change;
- shape cohesion and resistance to excessive local distortion;
- rate-dependent damping to dissipate motion;
- controlled internal redistribution;
- contact response that acts on the matter state, not on a pre-authored crater profile.

The solver must distinguish elastic recovery from viscous relaxation. Parameters must have clear physical/visual meaning and be bounded. Avoid adding arbitrary per-vertex tuning constants to conceal structural problems.

### 3.4 Contact pipeline

Pointer input is mapped through the existing surface hit data to a stable location on the simulation boundary.

A contact applies a bounded interaction to the matter state. The solver then propagates the response through connected elements. It must not prescribe a negative center plus positive ring.

Required lifecycle:

1. pointer down: establish a stable contact anchor;
2. pointer move: update the applied interaction without dropping intermediate/latest input;
3. pointer hold: sustain bounded pressure;
4. pointer release: remove active input while preserving momentum and disturbed state;
5. relaxation: dissipate motion and return toward equilibrium without an artificial snap.

Multiple contacts must coexist and contribute to one state.

### 3.5 Surface reconstruction and data contract

The solver produces a deformed boundary. The existing backend-neutral `SurfaceData` contract remains the consumer-facing boundary for rendering and material layers.

Mapping between simulation boundary and render surface must be geometric/topological, not dependent on UV coordinates or UV-sphere pole behavior.

The material system must read the resulting state through explicit surface/volume attributes. A contact-colored circle attached to the pointer is not an acceptable substitute for matter state.

## 4. Prototype stages

### Stage A — numerical core

Create pure Kotlin data structures and deterministic stepping with no Android or Filament dependencies.

Implement:
- simulation state and topology;
- bounded timestep/substeps;
- contact input abstraction;
- solver interface;
- deterministic reset and topology validation.

### Stage B — minimal response experiments

Build repeatable experiments for:
- slow press and hold;
- quick press and release;
- sliding contact;
- two simultaneous contacts;
- repeated contact before full relaxation.

Record deformation, volume error, residual motion, energy dissipation, and execution time.

### Stage C — compare candidate models

Compare the coupled surface-field approximation with the coarse volumetric model using the same input trajectories and acceptance criteria.

Select based on visible behavior, stability, complexity, and measured mobile cost—not theoretical sophistication alone.

### Stage D — render-surface adapter

Only after a solver is accepted, reconstruct a renderable surface and expose its state through the existing geometry contracts. Keep the current production path untouched until parity and regression tests pass.

## 5. Acceptance criteria

A candidate is not accepted merely because it deforms.

- No intentionally authored raised annular crater around the contact.
- Contact response spreads through a connected region.
- The body remains cohesive and does not behave as independent surface points.
- Release leaves a visible but controlled residual state.
- Relaxation is smooth and dissipative, without rubber-ball oscillation.
- Volume drift remains bounded under repeated and simultaneous contacts.
- No UV-dependent simulation or material addressing.
- Stable behavior under variable frame times and bounded substeps.
- Performance is measured at both simulation and reconstruction stages.
- Existing Graphics Runtime and accepted spatial/camera behavior remain unchanged.

Numerical thresholds will be established from the baseline experiments rather than invented before the prototype is measured.

## 6. Explicit non-goals

- Replacing BRAT Graphics Runtime.
- Modifying the production home screen or user-facing ORB.
- Adding decorative particles, rings, or extra visual effects.
- Tuning the old spring coefficients as the primary solution.
- Claiming physical accuracy without validation.
- Merging the prototype into the production branch before comparative tests pass.

## 7. Implementation progress

### Completed in the initial spike

- Added renderer-independent `MatterVector3`, immutable surface topology, rest-surface data, dynamic state, contact stimulus, and bounded material parameters.
- Added the first coupled surface-field solver with edge coupling, rate-dependent damping, weak shape memory, signed-volume feedback, and inward-only contact pressure.
- Added deterministic unit tests for rest-state stability, contact response, release/relaxation, topology edges, and bounded large-delta handling.
- Enabled the existing build-and-unit-test workflow for this isolated branch.

### Stage B — first volumetric candidate added

- Added `MatterTetrahedralMesh`, with coarse volume nodes, tetrahedral elements, unique element edges, rest volumes, and cached boundary normals.
- Added `TetrahedralMatterSolver`, an isolated XPBD-style candidate with per-element volume constraints, coarse edge-length cohesion constraints, damped velocity reconstruction, bounded substeps, and boundary pressure input.
- Added deterministic tests for rest-state stability, contact deformation, bounded displacement, volume drift, and tetrahedral edge construction.
- The solver includes interior nodes in its state; the boundary surface is only the contact/render interface. No UV data is used.
- This is a first numerical candidate, not yet a validated organic material model. Compliance, contact mapping, and constraint ordering still require test and trajectory-based evaluation.

### Next

1. Validate the new candidate in GitHub Actions and fix any numerical or compilation failures.
2. Measure volume error, residual motion, deformation spread, and step cost for both candidates using identical trajectories.
3. Improve contact-to-boundary mapping and define a proper boundary-node set for nontrivial volume meshes.
4. Add a render-surface adapter only after a candidate is accepted.
