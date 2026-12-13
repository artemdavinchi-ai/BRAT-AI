# BRAT Graphics Engine v2 — System Architecture

Status: **architecture specification / contracts milestone**
Branch: `feature/brat-graphics-foundation`
Baseline: P1 optical-volume workbench
Production integration: **not authorized by this milestone**

## 1. Purpose and ownership

BRAT Graphics Engine owns visual object descriptions, visual simulation, scene composition and rendering. It does not own assistant decisions, microphone lifecycle, speech recognition, speech synthesis, command dispatch, memory or Android permission policy.

The engine consumes immutable runtime snapshots and events. It emits visual interaction intents and immutable frame descriptions. BRAT Runtime remains the authority that accepts/rejects intents and operates platform capabilities.

## 2. Three architectural domains

### A. Orb and visual-object systems

These systems define what an object is and how it looks.

1. **Orb Object System** — identity, configuration, lifecycle, component composition and object relationships.
2. **Organic Geometry** — silhouette, topology, coherent deformation, shell and membrane shape.
3. **Liquid Material** — cavity, transmission, absorption, thickness and layered optical density.
4. **Dynamic Reflections** — view-dependent reflection response, environment contribution, broad and sharp highlights.
5. **Volumetric Glow** — internal emission, scattering approximation and restrained bloom.
6. **Living Motion** — continuous breathing, flow, drift and coordinated time-dependent motion.
7. **Atmospheric Depth** — spatial atmosphere, particles, haze, depth cues and shadow treatment.
8. **Reactive Dynamics** — mapping runtime state, events and audio envelopes to bounded visual targets.

The established seven graphics mechanisms remain unchanged: the five primary mechanisms are Organic Geometry, Liquid Material, Dynamic Reflections, Volumetric Glow and Living Motion; the two auxiliary mechanisms are Atmospheric Depth and Reactive Dynamics. Orb Object System is infrastructure, not an eighth visual mechanism.

### A.1 Shape formation and perceived-volume contract

Organic Geometry includes a bounded Shape Dynamics subsystem. It combines authored shape contributions and procedural deformation fields, then validates the combined result against Spherical Shape Constraints before publishing geometry. This is part of the existing Organic Geometry mechanism, not an additional visual mechanism.

The base sphere remains the identity anchor. Small breathing motion may be sufficient for geometry in ordinary states; richer perceived motion and volume can come from independent material, optical, volumetric and atmospheric systems.

Visual components declare their coupling domain:

- Surface-bound: consumes the authoritative Surface Frame Stream revision.
- Geometry-reactive: consumes versioned derived geometry signals.
- Volume-bound: simulates within explicit orb-local volume coordinates.
- World-space / ambient: exists around the orb in scene space.
- View-dependent / screen-space: intentionally responds to camera or image coordinates.
- State-coupled / independent: reacts to orb state or runs its own simulation while sharing the Graphics Clock.

The Surface Frame Stream is required only for consumers that need actual surface samples. It is not a universal event bus for particles, inner nebulae, atmosphere or all visual effects. Every component still receives a coherent frame/time context, and every derived geometry signal identifies the source surface revision.

Shape contributions are bounded individually and as a combined result. Radial deviation limits alone are not sufficient: final validation must also consider smoothness/curvature and invalid or inverted surface regions, with self-intersection checks applied where supported by the selected quality tier. Conventional vertex-indexed blend shapes are topology-bound; topology-independent shape reuse requires stable spatial/surface-domain representations or explicit remapping.

### B. Scene and spatial systems

These systems define where objects exist and how they are presented.

- **Spatial & Transform System** — local transforms, parent-child hierarchy, world transforms, camera/view transforms and coordinate-space conversions.
- **Orb Layout & Viewport** — screen-space size, anchor, alignment, safe-area constraints, responsive placement and UI composition inputs.
- **Scene Composer** — assembles visible objects into a deterministic scene snapshot and assigns semantic scene layers.
- **Lighting System** — describes scene light sources and environment lighting. It supplies inputs to materials/reflections/glow; it is not itself a visual mechanism.
- **Particle System** — particle emission, simulation, pooling and lifecycle. Atmospheric Depth owns their semantic presentation.
- **Interaction System** — hit testing and gesture interpretation; emits intents only, never directly starts microphone or speech services.

### C. Graphics runtime and platform boundary

- **Graphics Clock** — one monotonic simulation timeline shared by every animated subsystem.
- **State Transition System** — smooth retargeting between visual states without resetting global time.
- **Graphics Data Hub** — distributes typed snapshots/events and owns no assistant policy.
- **Graphics Quality Governor** — selects a quality profile from measured device capabilities, frame time, thermal signals and user policy. Capability discovery and quality decisions remain separate.
- **Renderer Abstraction** — backend-neutral frame submission contract. Filament, GLES or a future Vulkan backend remain implementation details.
- **Diagnostics & Telemetry** — frame time, dropped frames, GPU/CPU cost where available, memory, thermal response and selected quality profile.

## 3. Seven mechanisms and four scene layers are different axes

The seven mechanisms describe visual responsibilities. The four semantic scene layers describe composition/depth grouping:

1. Background
2. Midground
3. Foreground
4. Stratosphere

They are not coordinate spaces, object types or mandatory GPU passes. A scene object may use one or more mechanisms and belong to one semantic scene layer.

## 4. Coordinate spaces

Coordinate spaces must not be confused with semantic scene layers:

- **Local** — coordinates relative to an object's parent.
- **World** — coordinates in the scene's world frame.
- **View** — coordinates relative to the camera.
- **Clip** — projected coordinates before viewport mapping.
- **Screen** — pixel/normalized viewport coordinates used by UI layout and hit testing.

The initial orb may use a fixed camera, but the contract must not assume that all future objects share one transform or that UI layout equals 3D world placement.

## 5. Transform versus geometry deformation

Transform changes an object's placement and orientation: translation, rotation, scale and pivot. Geometry deformation changes the object's shape in its own local space. They must remain independent.

A parent transform affects descendants through hierarchy composition. Local deformation must not silently change the object's world placement. Screen layout may choose an object's target size/anchor, then provide a presentation transform; it must not rewrite material thickness or geometry parameters.

## 6. Orb material regions

The art direction describes five conceptual regions, not five mandatory meshes or draw calls:

1. Inner cavity — low-density central volume.
2. Inner membrane — soft partially transmissive boundary.
3. Primary fluid body — main organic volume with varying thickness/absorption.
4. Outer optical skin — restrained surface response and edge highlights.
5. Internal light structures — depth-separated filaments, bands or caustic-like accents.

The center must remain visibly hollow. Bloom and additive effects must not wash it out.

## 7. Data flow

`BRAT Runtime snapshots/events`
→ `Graphics Data Hub`
→ `Reactive Dynamics / State Transition`
→ `Orb Object + Geometry / Material / Motion parameters`
→ `Spatial & Transform + Orb Layout`
→ `Scene Composer`
→ `immutable GraphicsFramePacket`
→ `Renderer Abstraction`
→ `platform surface`

The renderer receives a completed frame packet. It does not query assistant state, start audio capture, decide visual meaning or mutate scene configuration.

Interaction flows in the opposite direction:
`pointer / gesture` → `Interaction System` → `VisualInteractionIntent` → `BRAT Runtime`.
For example, tapping the orb may emit a `PRIMARY_ACTIVATION` intent. Runtime decides whether to request microphone permission, begin capture or reject the request.

## 8. Frame packet contract

A frame packet is an immutable, self-contained description for one render frame. It contains:
- frame time and frame index;
- camera/view description;
- viewport dimensions and pixel scale;
- visible scene objects with stable IDs, semantic scene layers and resolved transforms;
- backend-neutral visual parameter snapshots;
- quality profile and diagnostic metadata.

It must not contain Android Views, Compose nodes, Filament entities/materials, OpenGL handles, Activity references, microphone objects or mutable runtime services.

## 9. Responsive orb layout target

The screen-space layout target is approximately 20–25% of the usable viewport area for the orb's allocated visual footprint, subject to safe areas and surrounding UI. Removing the separate “Говорить” button should allow an initial diameter increase target of roughly 15–20%, but diameter and occupied area are separate measurements: a 20% diameter increase produces a 44% circular-area increase.

The layout system must compute a safe fit from actual available bounds, aspect ratio and other UI elements. It must not hard-code Poco X7 Pro pixel coordinates. Scaling must preserve the orb's visual proportions and material intent.

## 10. Quality profiles

Quality is multidimensional, not a single arbitrary shader multiplier. A profile may define:
- render scale and target frame pacing;
- geometry/deformation detail;
- volume integration budget;
- reflection technique;
- glow/scattering approximation;
- particle budget;
- shadow/atmosphere quality;
- update frequency for off-screen or low-priority objects.

Device capability facts are inputs. The governor selects a profile using measured performance and thermal behavior. ULTRA must not be assumed merely because an API is supported.

## 11. Module contract template

Each independently evolving mechanism should document:
- ownership and non-goals;
- typed configuration;
- immutable input parameters;
- runtime state (if any);
- accepted events;
- deterministic update rules;
- immutable output;
- diagnostics and failure/degradation behavior;
- quality-tier behavior;
- unit and device acceptance tests.

Avoid one giant renderer class and avoid seven isolated engines that duplicate clocks or state. Mechanisms are modular responsibilities coordinated by the Graphics Runtime.

## 12. Implementation sequence

1. Architecture and data contracts.
2. Spatial model, transform hierarchy and viewport layout.
3. Scene graph and immutable frame packet.
4. Geometry foundation, Shape Dynamics and Spherical Shape Constraints.
5. Surface Frame Stream and topology-aware synchronization.
6. Independent visual-layer domains and geometry-coupling contracts.
7. Material/transmission and cavity preservation.
8. Lighting, reflections and volumetric approximations.
9. Motion and reactive state mapping.
10. Atmosphere, particles and interaction intents.
11. Quality governor, diagnostics and renderer decision gate.
12. Device validation and only then production integration.
## 13. Acceptance gates

- **Architecture:** no backend or Android UI types in core contracts; no circular ownership.
- **Spatial:** deterministic parent-child composition; correct safe-area fitting; independent transform and deformation.
- **Geometry:** stable organic silhouette, coherent normals, no visible quad.\n- **Surface synchronization:** all surface consumers use one frame/topology revision; deformation updates and topology reallocations are atomic and safe; no stale or mixed-revision attributes.
- **Optics:** depth-separated membranes, readable cavity, controlled reflections and restrained bloom.
- **Motion:** one continuous clock; retargeting without phase resets or discontinuities.
- **Interaction:** intents reach Runtime; graphics never starts platform services directly.
- **Performance:** measured frame pacing, memory, battery and thermal behavior on POCO X7 Pro and lower quality profiles.
- **Integration:** existing production orb remains untouched until all required gates pass.

## 14. Current baseline and known gaps

P1 is a shader-backed optical-volume workbench, not the final engine. Its current renderer uses a radial normal approximation, procedural reflection approximations and bounded shell integration. It does not yet provide the complete spatial hierarchy, viewport layout, particle system, quality governor, live microphone RMS integration, final optical transport or the topology-aware Surface Frame Stream. Successful CI compilation is not visual or performance acceptance.
