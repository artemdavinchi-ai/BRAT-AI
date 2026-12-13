# BRAT Orb Surface Architecture V2

Status: architecture proposal and migration contract
Branch: `feature/brat-graphics-foundation`
Scope: foundational graphics architecture; no user-facing Orb Studio implementation

## 1. Why this revision exists

The first organic-orb runtime proves that a sphere can be evaluated and updated independently of the preview scene. It does not yet provide a sufficiently independent material/optical pipeline.

The current preview has important limitations:

- The mesh is a UV sphere with two single-vertex poles.
- The current Filament preview material is UNLIT and derives its procedural color pattern from UV coordinates.
- The mesh evaluator computes surface normals, but the current Filament vertex declaration does not pass those normals into the material.
- Therefore the current color pattern is not a physically based reflection model. It must not be described as one.
- Any future layer implemented as another UV-dependent effect risks inheriting the same mapping singularities and seam behavior.

This document defines the target contracts before adding more visual effects or selecting a replacement topology.

## 2. Architectural invariants

1. Geometry owns shape, topology, deformation and geometric attributes. It does not own color, lighting, reflection, glow or material appearance.
2. Material and optical layers must not require one particular mesh topology.
3. UV is optional mapping metadata. No universal surface effect may assume UV is present or continuous.
4. Every coordinate space is explicit. Values from different spaces must not be mixed implicitly.
5. Layer configuration is data, not renderer state or GPU resource ownership.
6. Material composition has one defined output for a surface sample. Do not create overlapping sphere meshes merely to represent conceptual layers unless a measured rendering requirement justifies it.
7. Renderer-specific APIs stay behind the renderer adapter.
8. Changing mesh topology must not require rewriting material-layer algorithms.
9. The current preview remains isolated from the production home screen until separately approved.
10. CI success is necessary but never substitutes for on-device visual acceptance.

## 3. System boundaries

### 3.1 Geometry System

Responsibilities:

- Generate and own mesh topology.
- Evaluate rest and deformed positions.
- Produce geometric normals and, only where well-defined, local tangent information.
- Preserve stable topology during deformation where the chosen deformation model permits it.
- Expose geometry through a backend-neutral surface contract.

Must not:

- Generate user-facing colors or gradients.
- Know about Filament material instances.
- Implement reflection, refraction, glow, atmosphere or user profile logic.

### 3.1.1 Shape Dynamics and spherical shape constraints

Organic Geometry owns the actual surface. Shape Dynamics is a geometry sub-system that describes and combines bounded shape changes; it is not a renderer feature and is not a separate visual mechanism.

The base sphere establishes the orb's identity and reference shape. The runtime may combine multiple deformation contributions (for example breathing, pulse, broad asymmetry and traveling surface waves), but their combined result must remain within an explicit spherical-shape envelope.

The architecture supports two complementary deformation descriptions:

- **Shape-key / blend-shape contributions:** authored target shapes or displacement deltas with bounded weights. These are useful for deliberate, art-directed shape vocabulary.
- **Procedural deformation fields:** continuous functions evaluated from stable object-local or rest-surface coordinates. These support arbitrary mesh resolutions and topology changes without relying on vertex indices.

Neither technique is mandatory for every deformation. They may coexist and contribute to one geometry evaluation.

Shape-key compatibility rule: conventional vertex-indexed morph targets require matching topology and vertex correspondence. They may be used only while that compatibility is valid. For topology-independent reuse, authored shapes must be represented or resampled through a stable spatial/surface domain; raw vertex indices are not persistent surface identity.

**Spherical Shape Constraints** validate and bound the *combined final deformation*, not merely each input contribution in isolation. Constraint families may include:

- Maximum radial deviation from the reference sphere, with separate inward and outward limits.
- Bounded deformation amplitude, velocity and acceleration to prevent abrupt motion.
- Smoothness / curvature limits to discourage spikes, pinches and sharp folds.
- Orientation and local fold checks, including prevention of inverted or degenerate surface regions.
- Self-intersection and minimum-separation checks where the selected topology and quality tier can support them.
- Optional volume or mean-radius preservation targets, treated as artistic constraints rather than universal physical laws.

A radial bound alone is insufficient: it does not prevent self-intersection, high curvature or inverted triangles. Constraint enforcement must be deterministic and quality-aware. If a candidate deformation violates the configured envelope, the evaluator must apply a documented correction, clamp or reject policy; it must never silently publish invalid geometry.

Constraint parameters are bounded configuration, separate from runtime state and renderer resources. The exact numerical limits are selected through geometry tests and device/art-direction review, not guessed into the architecture.

The output of Shape Dynamics is a deformation description/input to Geometry Evaluation. Geometry remains responsible for evaluating the actual positions and geometric normals, then publishing the result through the Surface Frame Stream.

### 3.2 Surface Data Interface

The interface is the boundary between geometry and surface shading. It must be defined semantically, not as a promise that every backend or mesh always supplies every attribute.

Core semantic attributes:

| Attribute | Meaning | Requirement |
| --- | --- | --- |
| positionLocal | Current deformed position in object-local space | Required |
| restPositionLocal | Stable undeformed position in object-local space | Required when a layer needs a pattern anchored to the original surface |
| normalLocal | Current geometric normal in object-local space | Required for normal-dependent shading |
| uv0 | Optional mesh mapping coordinates | Optional; never globally assumed |
| tangentLocal | Local tangent direction | Optional; only valid where a continuous frame can be defined |
| bitangentLocal | Companion tangent direction | Optional; only valid where a continuous frame can be defined |

Rules:

- The contract must distinguish current/deformed position from rest position.
- A layer must declare which attributes and coordinate spaces it consumes.
- Missing optional attributes must be detectable; they must not silently become fabricated zero vectors.
- A global tangent frame is not mandatory. Spherical surfaces contain locations where a globally continuous tangent basis cannot be defined without singularities or seams.
- Normals must be transformed using the correct normal transform when moving between coordinate spaces, especially under non-uniform scale.
- The contract may have a CPU representation for evaluation/tests and a shader-facing representation for rendering. Their semantics must remain equivalent.

Do not prematurely freeze this as one oversized per-vertex struct. First define an attribute layout/capability description so backends can request only what they need.

### 3.3 Coordinate-space policy

Use explicit names and conversions:

- Object/Local: coordinates relative to the orb object.
- World: coordinates in the scene.
- View: coordinates relative to the camera.
- Surface: surface-local attributes such as position, normal and optional tangent frame.
- UV: optional 2D parameterization attached to a mesh.

A layer must state its input space. Object-space procedural patterns should remain stable when the camera moves. View-space effects may intentionally respond to camera position. UV-space sampling is allowed only for layers that explicitly require a UV texture or mapping.

### 3.3.1 One authoritative surface sample (no layer drift)

All surface-bound layers must evaluate the same logical surface sample. A color pattern, texture lookup, reflection/highlight calculation and transparency contribution must not each invent their own sphere radius, center, scale, deformation or coordinate origin.

The authoritative sample is produced from the geometry/runtime state and carries, as applicable:

- Current local-space surface position.
- Rest local-space surface position.
- Current geometric normal.
- Object-to-world and normal-space transforms.
- Explicit object identity and sample/time context.
- Optional mapping attributes, each with a declared mapping domain.

The material pipeline consumes this sample. It may transform coordinates into a layer's declared space, but it may not independently reconstruct or approximate the orb geometry.

Scale and frequency are different concepts:

- Geometry scale changes the object's transform/size in scene space.
- Pattern frequency/tiling controls how quickly a material pattern varies over a declared coordinate domain.
- Texture resolution controls sampling detail, not the physical size or position of the surface.
- Reflection/highlight position is derived from the same surface point, normal, view direction and lighting/environment inputs; it is not positioned by a separate decorative sphere or unrelated UV animation.

Every layer must declare its domain and units. For example, an object-space pattern frequency is measured relative to object-local units; a world-space pattern is measured in world units. Conversions must be explicit and tested. A layer may intentionally use a different scale for artistic reasons, but that scale must be a named material parameter—not an accidental mismatch between independently generated coordinate systems.

For a given surface sample, all enabled layers must agree on the same point on the orb. If the geometry deforms, the current position and normal update together; rest-position-anchored patterns may remain attached to the undeformed reference coordinates by design.

### 3.3.2 Camera and projection system

Camera is a first-class scene subsystem, separate from geometry and material configuration.

It owns:

- Camera pose (position and orientation).
- Projection parameters (perspective/orthographic mode, field of view or orthographic bounds, aspect ratio, near/far clipping planes).
- View and projection matrices.
- Input/orbit controls, target point, distance limits and damping/inertia where applicable.
- Framing policy for the preview viewport.

It does not own:

- Orb radius or mesh topology.
- Material coordinate scales.
- Geometry deformation parameters.
- Persistent visual-layer configuration.

The transform chain must be explicit and consistently applied:

`local position -> world position -> view position -> clip position -> screen position`

Normals use the appropriate normal transform; they must not be transformed as ordinary positions. Reflection and other view-dependent shading receive a view direction derived from the same camera and surface sample used by the renderer.

Camera movement must not cause object-space patterns to slide across the orb. View-dependent effects may change with camera movement by definition, but their behavior must be explicit and isolated from object-space material layers.

Camera framing is a scene-composition decision. The base geometry radius remains a geometry parameter; moving the camera to frame the orb is valid and must not be used to conceal a geometry/material coordinate mismatch.

Preview camera controls require their own tests: drag-axis direction, orbit sensitivity, pitch limits, zoom limits, target stability, and preservation of full-object framing. The known inverted X-axis orbit behavior must be corrected and verified in a device build before the preview camera controls are accepted.


### 3.3.3 Surface Frame Stream — synchronized live surface contract

The organic surface is a live, potentially topology-changing data source. A fixed vertex count, fixed index buffer, or fixed update cadence is an implementation choice of a particular quality tier—not a permanent architectural assumption.

The Geometry System publishes an immutable, versioned surface frame (the Surface Frame Stream). Every surface-bound material, optical layer and renderer adapter consuming a given rendered frame must use the same published surface revision.

A surface frame must identify, at minimum:

- Stable object identity.
- Monotonic frame/sequence identity and simulation timestamp.
- Topology revision, distinct from the per-frame geometry revision.
- Vertex and index counts, index format and attribute layout/capabilities.
- Current positions and required geometric attributes for that revision.
- Topology/index data when the topology revision changes.
- The coordinate-space and semantic meaning of every supplied attribute.

The stream distinguishes two kinds of change:

1. **Surface deformation/update:** positions, normals and other dynamic attributes change while topology remains compatible. The renderer may update the existing allocation when its capacity and layout remain valid.
2. **Topology/layout change:** vertex or index counts, connectivity, index format, or attribute layout changes. The renderer must prepare compatible resources and switch them atomically at a frame boundary; it must not write beyond an old allocation or combine new vertices with stale indices.

Synchronization invariants:

- All surface-bound layers in one composed frame consume the same object ID, frame identity, topology revision and geometry revision.
- Positions, normals, tangents/frames, mapping data and indices must never be mixed across incompatible revisions.
- A layer that derives data from vertices must declare how that data is refreshed or remapped when topology changes. Vertex indices alone are not stable surface identities.
- If a consumer cannot process the newest revision, the frame must be deferred, degraded coherently, or skipped according to an explicit policy. Silently combining stale and current data is forbidden.
- GPU resource creation, upload and retirement are renderer responsibilities. Resource replacement must be safe while prior frames may still be in flight.
- The Graphics Clock remains the common simulation timeline. Geometry and all time-dependent layers sample that timeline; render cadence and simulation/update cadence may differ, but interpolation or frame selection must preserve a coherent surface state.
- Update cadence is quality-governed and measurable. The current 24 Hz CPU mesh update is a temporary implementation limit, not a contract for all devices or future GPU paths.

A dynamic topology is not required to change on every frame. The requirement is that the architecture permits topology and mesh resolution to change at runtime, and that every dependent layer follows each published change correctly.

### 3.4 Material and Optical Layers

Each layer is an independent shading contribution with:

- Stable layer identifier and version.
- Declared required surface attributes and coordinate spaces.
- A bounded, typed configuration.
- A documented output/contribution contract.
- Explicit blend/composition behavior.
- Deterministic behavior for a given input sample and configuration, unless time or runtime state is explicitly declared as an input.

Candidate layer families (not an implementation commitment):

- Base color / gradient.
- Procedural surface pattern or pigment.
- Surface response: roughness, metallic response, specular response.
- Reflection/environment contribution.
- Transparency / transmission / refraction.
- Internal volume or subsurface-style contribution.
- Atmosphere / rim / glow.
- Particles or detached scene effects (these may belong to a separate effect system rather than the surface material stack).

A layer must not secretly depend on UV, a particular vertex ordering, pole indices, triangle layout, or a specific renderer API.

### 3.4.1 Visual layer domains and geometry coupling

The orb's perceived volume and form are produced by the combined visual system, not by mesh deformation alone. Geometry defines the actual outer surface and its geometric attributes; color, material response, optics, internal volume and surrounding effects contribute additional depth and shape cues.

Visual components declare one or more domains. These domains describe how a component relates to the orb; they are not mandatory separate meshes or render passes.

| Domain | Meaning | Typical consumers |
| --- | --- | --- |
| Surface-bound | Evaluated at or attached to the authoritative surface sample | Surface color fields, masks, roughness, reflection and refraction response |
| Geometry-reactive | Not attached vertex-by-vertex, but responds to geometry or deformation summaries | Internal structures, near-surface particles, thickness-aware effects |
| Volume-bound | Exists in the orb's interior volume and uses explicit object/local or volume coordinates | Cavity, nebulae, internal light masses, volumetric density |
| World-space / ambient | Exists around the orb in scene space and may react to orb state | Detached particles, haze, external filaments and atmosphere |
| View-dependent / screen-space | Depends on camera/view or final image coordinates by design | Fresnel-like response, view-dependent reflection, selected post effects |

A component may consume only the data it needs. For example, a surface reflection requires a coherent surface position and normal plus view/lighting inputs; an interior volume may need object transforms, a volume coordinate system and a geometry-derived boundary or thickness field; detached particles may need only an orb state snapshot and world transform.

Geometry coupling must be explicit and graded:

- **Direct coupling:** the effect must follow the current surface and consume the same surface-frame identity/revisions.
- **Derived coupling:** the effect consumes a derived, versioned geometry signal (such as deformation envelope, local displacement, curvature or thickness) and declares its update policy.
- **State coupling:** the effect reacts to orb behavior/state but does not require per-vertex surface data.
- **Independent:** the effect has its own simulation and only shares the Graphics Clock / scene composition contract.

A layer must never claim direct surface coupling while using stale or independently reconstructed geometry. Derived geometry signals must identify the source surface/frame revision from which they were produced. State-coupled and independent components must not be forced through the per-vertex Surface Frame Stream.

The composed result should reinforce a single perceived object. Optical and volumetric effects may amplify curvature, thickness and depth cues while geometry remains nearly spherical. They must not be used to conceal invalid geometry, and geometry must not be needlessly over-deformed to simulate effects better handled by light, material or volume.

The Surface Frame Stream is therefore the synchronization contract for surface consumers, not a universal transport for every visual subsystem. Other domains use their own typed snapshots and share a common frame/time context through the Graphics Runtime.

### 3.5 Material Composition

A composition stage combines enabled layer contributions into one coherent surface result.

It must define:

- Layer ordering and dependency rules.
- Which outputs are additive, multiplicative, masking, or physically parameter-setting.
- How transparency/transmission interacts with opaque surface response.
- How unsupported layer features are reported by a renderer capability profile.
- Stable defaults when optional layers are disabled.

Do not equate conceptual layers with separate physical meshes. Prefer one geometry surface and a composed material unless profiling or a concrete rendering limitation proves otherwise.

### 3.6 Renderer Adapter

The renderer adapter translates the backend-neutral composition and surface contract into Filament (currently) or another future backend.

It owns:

- GPU buffers and material instances.
- Shader/material compilation and binding.
- Backend capability checks.
- Resource lifetime and synchronization.

It must not own persistent user appearance preferences or the authoritative visual configuration.

## 4. OrbVisualConfiguration and future profiles

Orb Studio is explicitly out of scope for this implementation stage. The architecture must nevertheless avoid blocking it.

Define a versioned, immutable `OrbVisualConfiguration` at the BRAT graphics domain boundary. It contains appearance parameters only.

It may contain:

- A version/schema identifier.
- Geometry appearance/deformation parameters exposed at BRAT level.
- Per-layer enabled state and typed layer configuration.
- Composition settings.
- Motion-style parameters that describe desired behavior, not live animation clocks.

It must not contain:

- GPU handles, Filament objects, shader instances or buffer references.
- Runtime clocks, elapsed time, frame counters or transient animation state.
- Device pointers or renderer-owned resources.
- Unbounded raw shader code or arbitrary GPU parameters.

Separate these concepts:

- Visual Configuration: what appearance is requested.
- Runtime State: what is happening now (time, animation phase, interaction state).
- Renderer Resources: allocated backend objects.

Profiles must be versioned and migratable. A future editor may expose only safe, bounded BRAT-level parameters; it must never need to edit Filament internals. Applying another profile must not require rebuilding the graphics engine or replacing the underlying geometry system.

One shared engine may serve multiple profiles. Profile identity and persistence are user/device concerns, not geometry concerns.

## 5. Topology decision: experiment before choosing

Do not replace the UV sphere merely because it has poles. First establish a common geometry interface and compare candidate topologies under the same test conditions.

Candidates:

- UV sphere: simple and convenient, but has polar concentration and a UV seam.
- Icosphere/geodesic: more even triangle distribution than a typical UV sphere, but includes extraordinary vertices (notably valence-five vertices) and subdivision choices affect density.
- Cube-sphere: avoids the classic two-pole layout, but face transitions and edge continuity must be handled correctly.

Evaluate each candidate for:

1. Triangle area distribution and aspect ratios.
2. Vertex valence distribution.
3. Position and normal continuity across seams/face boundaries.
4. Deformation smoothness around extraordinary vertices and boundaries.
5. Stability of topology and index data during animation.
6. Vertex/index count at comparable visual resolution.
7. CPU generation/update cost and memory.
8. Compatibility with object-space procedural shading and optional triplanar projection.
9. Ease of generating reliable normals and any optional local frames.
10. Visual quality on the actual POCO X7 Pro device.

No candidate is assumed perfect. The winner is the one that best satisfies measured requirements, not the one with the most attractive name or diagram.

## 6. Mapping strategy

- Object-space procedural evaluation is the default for patterns that should remain attached to the orb without UV seams.
- Triplanar projection is an available technique for suitable texture/procedural layers, not a mandatory global solution.
- UV sampling remains supported for authored textures that genuinely need a 2D parameterization.
- Rest-position-based patterns should use restPositionLocal when they must remain stable while the surface deforms.
- Current-position-based patterns may use positionLocal when they should follow the deformed shape.
- Normal-dependent blending must use a valid current normal and handle degeneracies explicitly.

No layer may use the mesh's UV pole/seam behavior as an undocumented coordinate system.

## 7. Testing strategy and acceptance gates

### 7.1 Geometry tests

- Closed/manifold topology where required by the candidate.
- Valid indices and non-degenerate triangles.
- Consistent winding.
- Finite positions and normals.
- Unit-length, outward normals within tolerance.
- Seam/face-boundary continuity.
- Stable topology under deformation.
- Deterministic output for identical inputs.
- Temporal continuity: adjacent time samples must not produce unexplained position/normal jumps.
- Deformation amplitude and frequency are bounded and measurable.

### 7.2 Surface contract tests

- Required attributes are present and finite.
- Optional attributes are explicitly marked available/unavailable.
- Coordinate-space conversions are correct.
- Rest position remains unchanged during deformation.
- Current position and normal update consistently.
- No layer can silently read an undeclared attribute.


### 7.2.1 Surface Frame Stream and topology synchronization tests

- Every published surface frame has a unique monotonic frame identity and explicit geometry/topology revisions.
- Deformation-only updates preserve topology revision while advancing geometry/frame revision.
- Topology changes update vertex/index counts and topology revision together.
- All dependent layer inputs for one composed frame reference the same surface revisions.
- No consumer can combine positions, normals, indices or derived attributes from incompatible revisions.
- A topology change that increases or decreases vertex/index counts triggers safe renderer resource replacement; no stale-capacity writes or out-of-range indices occur.
- Attribute-layout changes are detected and unsupported consumers fail/degrade explicitly.
- Vertex-index changes do not silently detach surface-bound patterns/effects; stable parameterization or an explicit remapping policy is required.
- Resource replacement and retirement are safe with frames in flight.
- Simulation-time sampling remains coherent when geometry update cadence differs from render cadence.
- Tests cover both frequent deformation with stable topology and runtime topology/resolution changes.

### 7.3.1 Cross-layer surface consistency tests

- Given one surface sample, base color, procedural texture, reflection/highlight and transparency layers receive the same current surface position and compatible normal.
- No layer independently hardcodes or reconstructs the orb center, radius, deformation or object transform.
- Changing geometry scale updates all surface-bound layers consistently.
- Changing material pattern frequency changes pattern density without changing geometry size.
- Changing texture resolution changes sampling quality, not the physical placement/scale of the surface.
- Moving the camera leaves object-space patterns fixed on the orb.
- View-dependent highlights/reflections change only according to camera, normal and lighting inputs.
- CPU reference evaluation and shader evaluation agree within documented numeric tolerance for shared test samples.

### 7.3.2 Camera tests

- Local-to-world-to-view-to-clip transform order is correct.
- Aspect-ratio changes do not distort the orb.
- Perspective and orthographic framing behave as specified.
- Camera movement does not mutate geometry buffers or object-space material coordinates.
- Zoom and orbit limits prevent losing the orb unexpectedly.
- Horizontal orbit direction matches the touch gesture convention; specifically, the known X-axis inversion is covered by a regression test.
- Camera target and full-object framing remain stable during interaction.

### 7.3 Layer/composition tests

- Each layer can be enabled/disabled independently.
- Each layer can be configured without modifying geometry.
- UV-independent layers work when UV is absent or deliberately altered.
- Changing topology does not change object-space layer output beyond expected sampling differences.
- Composition order and blend semantics are deterministic.
- Invalid/out-of-range profile values are rejected or clamped at the domain boundary.
- Unsupported renderer capabilities produce explicit diagnostics rather than silent visual corruption.

### 7.4 Profile tests

- Configuration is serializable and versioned.
- Old versions migrate through explicit migration steps.
- Runtime state and GPU resources are not serialized into profiles.
- Two different profiles can be applied sequentially without rebuilding the engine.
- Defaults remain valid when optional layers are absent.

### 7.5 Device acceptance

Automated tests and CI are only the first gate. On-device inspection must verify:

- No polar pinching, seam lines, flicker or unexpected discontinuities.
- The orb silhouette and deformation read clearly at the intended camera framing.
- Highlights/reflections respond plausibly to surface orientation and lighting when those features are implemented.
- No stutter, tearing, severe frame drops or thermal instability.
- Interaction and camera controls behave as intended.

A visual feature is not accepted until the user has installed and inspected the build on POCO X7 Pro.

## 8. Migration plan

1. Keep the current preview isolated and preserve the working baseline.
2. Add this architecture contract and tests for the existing behavior before refactoring.
3. Introduce the backend-neutral surface attribute layout and capability declarations.
4. Refactor current geometry output to satisfy the contract without changing the visible preview unnecessarily.
5. Introduce bounded Shape Dynamics and Spherical Shape Constraints; verify the combined deformation envelope before expanding the shape vocabulary.
6. Introduce the Surface Frame Stream with immutable frame identity, geometry/topology revisions and explicit attribute layout.
7. Make renderer uploads topology-aware, including safe buffer/index replacement and frame-boundary synchronization.
8. Require every surface-bound layer to consume the same coherent surface revision; define stale-frame and remapping policies.
9. Define independent visual-layer domains and geometry-coupling declarations; keep volume/world/state-driven systems outside the per-vertex stream unless they need it.
10. Add topology prototypes and compare them using the same evaluator, stream contract and metrics.
11. Select a topology based on test and device evidence.
12. Implement one UV-independent material layer as a proof of decoupling.
13. Wire geometric normals into the renderer and establish a real lit-material baseline before describing any effect as a reflection.
14. Add further optical and volumetric layers only after composition and frame-stream contracts are tested.
15. Keep Orb Studio itself deferred; implement only the configuration/profile foundation needed to support it later.

### Shape and perceived-volume acceptance

- The base sphere remains the recognizable identity of the orb under all approved deformation combinations.
- The combined deformation result is constrained; individually valid contributions cannot sum into an invalid shape.
- Shape-key data is never applied across incompatible vertex topology without an explicit remapping/resampling step.
- Surface-bound layers consume the same frame and topology/geometry revisions.
- Volume-bound, world-space, view-dependent and state-coupled effects do not require per-vertex surface data unless their declared contract says so.
- Geometry can remain subtly animated while material, optical and volumetric layers provide most of the perceived motion/depth.
- No visual layer silently invents a second sphere, radius, center or deformation state.
- Quality degradation is coherent and documented for each domain.

## 9. Definition of done for this architecture stage

- The architecture document is reviewed.
- Existing implementation dependencies and limitations are recorded accurately.
- Surface attribute semantics and optionality are agreed.
- Surface Frame Stream semantics cover live deformation and runtime topology/layout changes.
- Renderer resource replacement and cross-layer revision synchronization are testable.
- Coordinate-space rules are explicit.
- Geometry, layer, composition and renderer ownership boundaries are testable.
- Topology candidates have a measurable comparison plan.
- Configuration, runtime state and renderer resources are separated.
- No user-facing editor or new cosmetic effect has been introduced as a shortcut.
