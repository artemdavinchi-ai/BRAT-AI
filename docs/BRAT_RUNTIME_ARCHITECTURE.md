# BRAT Runtime & Graphics Architecture

Status: **Architecture baseline / implementation plan**
Branch: `feature/glass-edition-foundation`
Scope: Android-first runtime, adaptive graphics environment, Living Orb, future device ecosystem.

This document records the architectural decisions made for BRAT AI. It is a design baseline, not a claim that the runtime or renderer has already been implemented.

## 1. Product and engineering direction

BRAT is not to be a thin wrapper around a chat service or a collection of unrelated Android screens. It is an extensible assistant platform with its own runtime, data contracts, visual environment, and device integration.

Guiding principles:

- Use the strongest suitable existing technologies; do not reinvent mature infrastructure for its own sake.
- Own BRAT's architecture, behavior, data contracts, visual language, shaders, simulations, and integration.
- Integrate or fork third-party components only under their actual licenses and preserve required notices.
- Keep platform-specific implementations behind stable BRAT interfaces.
- Preserve working voice recognition, TTS, memory, command dispatch, and app-launch behavior while the runtime is introduced incrementally.
- Do not merge experimental work into `main` until it builds and passes device validation.

## 2. BRAT Runtime

### 2.1 Core modules

- **BRAT Core** — application lifecycle, startup/shutdown, subsystem coordination, capability discovery, diagnostics.
- **BRAT Data Hub** — typed message/event routing and read models for cross-subsystem state. It is not a universal owner of every datum.
- **Logic Layer** — speech, intent, command dispatch, conversation context, short/long-term memory, assistant state.
- **Visual Layer** — scene descriptions, layout, visual state, animation intent, rendering requests.
- **Device & Platform Layer** — Android APIs, display/window insets, audio input, GPU/backend capabilities, thermal and power signals, external devices.
- **Feature Registry** — typed feature definitions, defaults, scopes, capability requirements, persistence policy, and runtime overrides.

### 2.2 Data ownership

Each subsystem remains the source of truth for the data it owns. The Data Hub routes events and commands and exposes explicitly published state; it must not become an unstructured global mutable object.

Communication rules:

1. Cross-layer communication uses typed contracts (Kotlin interfaces and immutable data classes initially).
2. Commands request an action; events report that something happened; state snapshots describe current state.
3. Subscribers do not mutate another subsystem's private state.
4. Avoid cyclic dependencies. Dependencies point toward contracts, not concrete implementations.
5. Every event has an owner, a stable type, and a documented lifecycle.
6. Persisted configuration is separate from ephemeral runtime state and transient event history.

### 2.3 Information categories

- **Configuration** — user preferences, palette selection, quality policy, persistent feature settings.
- **Runtime State** — current assistant mode, orb mode, active scene, window geometry, selected rendering quality.
- **Event Stream** — speech level samples, command lifecycle, state transitions, user interactions, performance/thermal notifications.

Events are not automatically permanent memory. Retention and persistence must be explicit.

### 2.4 Feature Registry

A feature definition includes: key, type, default, scope, persistence, required capabilities, minimum quality tier, and fallback behavior.

Initial examples:

- `graphics.backend.filament`
- `graphics.refraction`
- `graphics.particle_field`
- `graphics.depth_compositing`
- `graphics.target_frame_rate`
- `orb.audio_reactive`
- `ui.boot_sequence`
- `ui.adaptive_layout`

Scopes may include global default, device capability, user preference, session override, and scene override. Effective values are resolved centrally and are observable in diagnostics. A flag cannot enable a feature unsupported by the device/backend.

## 3. BRAT Graphics Core

The Graphics Core is a BRAT-owned subsystem. It may use a third-party renderer as its low-level engine while keeping BRAT's scene model, materials, simulation, layer semantics, feature policy, and public API independent of that engine.

### 3.1 Candidate rendering technology

**Google Filament is the first candidate for a device prototype, not yet an unconditional permanent dependency.**

Reasons to evaluate it:

- Android Java/JNI integration and Android samples.
- OpenGL ES and Vulkan backends.
- Physically based material and lighting model.
- HDR rendering and bloom.
- Screen-space reflections and refraction.
- Custom material/shader workflow.
- Dynamic resolution and anti-aliasing options.

Known evaluation questions and risks:

- The exact target look may require custom materials, meshes, render passes, and shader work.
- Screen-space refraction is view-dependent and cannot reproduce every optical effect in every overlap.
- Transparency sorting, overdraw, memory use, shader compilation, and thermal behavior must be measured on target devices.
- Native libraries and engine lifecycle increase APK size and integration complexity.
- Filament must be tested against the reference animation before it is adopted as the default renderer.

If Filament cannot meet the reference's visual or performance requirements, evaluate a custom GLES/Vulkan rendering path for specific effects or a different engine. Do not bind the whole runtime to one backend.

Official references:
- https://github.com/google/filament
- https://google.github.io/filament/
- https://google.github.io/filament/main/materials.html

### 3.2 BRAT-owned graphics modules

- **Scene Graph** — nodes, transforms, parent/child relationships, visibility, depth, bounds, and coordinate spaces.
- **Layer Compositor** — schedules scene layers and render passes; logical layers do not have to map one-to-one to GPU passes.
- **Geometry & Simulation** — meshes, procedural surfaces, deformation fields, particle systems, time-based simulation.
- **Material & Lighting** — BRAT material definitions, parameters, light sources, environment lighting, exposure and color grading.
- **Atmosphere** — volumetric or screen-space atmosphere, depth-aware particles, light shafts, haze and post effects.
- **Renderer Adapter** — lifecycle and API boundary around Filament or a future backend.
- **Performance Governor** — frame timing, quality tiers, thermal adaptation, diagnostics.

## 4. Four visual environment levels

The four levels describe semantic and spatial roles, not necessarily four independent GPU passes.

### 4.1 Background

The environment and visual foundation: background image or scene, ambient illumination, environmental gradients, depth cues, and optional parallax.

### 4.2 Midground

Primary spatial objects: Living Orb, energy structures, scene objects, and local effects. Objects have transforms, depth, material, and interaction with scene lighting.

### 4.3 Foreground / upper layer

Interactive UI: glass panels, controls, text, indicators, menus, and focus/interaction feedback. UI may be depth-aware and may intentionally occlude or be occluded by selected scene objects.

### 4.4 Stratosphere

The atmospheric envelope connecting the whole scene: fine particles, haze, rays, glows, optical distortion, and depth-aware environmental effects.

**Important:** Stratosphere is not simply a flat overlay above everything. Its elements may occupy multiple depth ranges and be composited around scene objects, while selected final post-processing effects may be applied at the end.

### 4.5 Spatial interaction

A scene object must not look pasted onto the screen. The scene model must support:

- shared environment lighting;
- object emission that contributes to nearby visual elements where technically feasible;
- correct depth ordering and occlusion;
- shadows/contact cues where appropriate;
- reflections/refraction and local distortion where supported;
- consistent color management and tone mapping;
- coordinated transitions between boot, assistant states, and the main interface.

## 5. Living Orb — visual and simulation target

The approved reference GIF is the primary visual and motion reference. The implementation must reproduce its principles, not copy individual frames.

Target characteristics:

- deep, non-uniform internal volume;
- organic translucent liquid membranes;
- layered cyan/blue foreground structures and a darker blue-violet interior;
- platinum/pearl monogram located perceptually deep inside the core;
- fine, sparse, intentional particles;
- refractive highlights and believable light interaction;
- no mechanical rings/discs, no generic bubble appearance, no flat gradient disc;
- distinct but coherent states: idle, listening, thinking, speaking, error.

Simulation time must be independent of render frequency. Use delta time or a fixed-step simulation with interpolation; never advance visual state by a fixed amount per rendered frame. Audio input is smoothed and normalized before driving deformation or emission.

The existing Canvas `LivingOrbView` is a temporary baseline only. It is not the target renderer and must not constrain the new geometry or material model.

## 6. Frame pacing and performance

Target presentation modes:

| Target | Frame interval |
|---|---:|
| 30 FPS | 33.33 ms |
| 60 FPS | 16.67 ms |
| 120 FPS | 8.33 ms |

These are frame budgets for the entire pipeline, not budgets for one shader.

Requirements:

- synchronize presentation to the display; avoid tearing and uncontrolled frame queues;
- measure CPU and GPU frame time separately where available;
- record frame-time distributions and missed/deadline frames, not average FPS alone;
- keep simulation independent of display refresh rate;
- select supported frame rates based on display modes and measured device capability;
- adapt rendering quality before sustained thermal throttling;
- prefer stable frame pacing over a higher but unstable FPS number;
- pause or reduce work when the app is backgrounded or the scene is not visible.

Android Frame Pacing (Swappy / Android Game SDK) is an evaluation candidate for native GLES/Vulkan rendering. Its integration must be validated against the chosen renderer and Android lifecycle rather than assumed.

Useful references:
- https://developer.android.com/games/sdk/frame-pacing/
- https://source.android.com/docs/core/graphics/frame-pacing
- https://developer.android.com/games/optimize/display-refresh-rate-change

### 6.1 Quality governor

Quality is resolved from device capabilities, current display mode, measured CPU/GPU timings, memory pressure, and thermal state.

Possible scalable parameters:

- render resolution / dynamic resolution;
- shader and material complexity;
- refraction and reflection quality;
- particle count and simulation frequency;
- shadow and post-processing quality;
- target presentation rate.

The governor must use hysteresis and minimum hold times to prevent rapid quality oscillation. It must not change the visual identity or palette when reducing quality.

## 7. Adaptive window and coordinate model

The app remains in normal windowed mode and respects system bars, cutouts, gesture areas, and display changes.

- Use actual window bounds and WindowInsets, not device-model or OS-brand assumptions.
- Keep window, screen, scene, and local-object coordinate spaces explicit.
- Separate layout bounds from visual overflow bounds.
- Backgrounds may extend behind system bars; interactive controls stay within safe bounds.
- Scene and UI scale from available geometry and constraints, not fixed pixel dimensions.

## 8. Boot Sequence and Living Environment

Boot is a transition within one persistent visual scene, not a chain of unrelated screens.

1. **Awakening** — the core emerges from darkness.
2. **Stabilization** — the same core expands and its material/light structure resolves; “БРАТ на связи” appears.
3. **Environment reveal** — the background and interface emerge around the same scene and object.
4. **Ready** — the scene becomes interactive without recreating the orb or causing a visual jump.

Initialization progress must reflect real subsystem readiness. If startup completes quickly, do not force an unnecessary delay.

## 9. Integration strategy

Keep current assistant behavior intact while replacing the visual foundation in controlled steps.

1. **Architecture baseline** — record contracts, ownership, layers, performance requirements, and renderer decision criteria.
2. **Runtime contracts** — introduce small Kotlin interfaces and immutable models for events, state, features, scene descriptions, and device capabilities.
3. **Renderer spike** — build an isolated Android Filament prototype with a transparent/controlled background, a refractive layered orb, and frame-time instrumentation.
4. **Reference comparison** — compare the prototype to the approved GIF for depth, material response, color, motion, and composition.
5. **Graphics Core adapter** — only after the spike passes, introduce the selected renderer behind BRAT-owned interfaces.
6. **Layer compositor and scene graph** — implement the four semantic levels and spatial relationships.
7. **Living Orb integration** — connect simulation to assistant state and audio events through typed contracts.
8. **Boot / Living Environment** — implement the continuous scene transition.
9. **Device validation** — build and test on POCO X7 Pro first, then additional devices and refresh-rate classes.
10. **Merge gate** — tests, successful release build, device validation, and explicit review before merging to `main`.

Do not migrate the existing app to Compose as part of this work. Do not rewrite speech, memory, or command handling merely to introduce the runtime.

## 10. Acceptance criteria

A graphics milestone is not accepted because it compiles.

- Visual comparison against the reference GIF is reviewed.
- No rectangular background artifacts or unintended opaque surfaces.
- Orb reads as a volumetric object embedded in the application environment.
- Layer ordering, depth, and occlusion are intentional.
- 30/60/120 targets are tested only when supported by the device/display; frame pacing and frame-time percentiles are recorded.
- No sustained runaway CPU/GPU load or thermal degradation in the test window.
- State transitions do not recreate or visibly jump the scene.
- Existing voice, memory, commands, and app launching continue to work.
- Renderer/backend failure has a graceful fallback rather than a blank screen or crash.

---

**Current implementation status:** The architecture above is documented as the target. Filament is an evaluation candidate. No renderer migration or Filament dependency is implied until the isolated prototype demonstrates the required visual quality and performance.
