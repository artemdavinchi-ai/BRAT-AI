# BRAT Living Orb — Art Direction & Rendering Specification

Status: **design target / implementation specification**
Branch: `feature/brat-graphics-foundation`
Reference policy: the supplied GIF is a quality benchmark, not a tracing source.
Product rule: preserve BRAT's original visual identity; do not redesign it as a generic glowing ball.

## 1. Visual thesis

The Living Orb is a living optical volume: an organic, hollow, translucent body whose shape, internal density, highlights and light transport continuously evolve. It must read as a three-dimensional object even on a nearly black background, without relying on a rectangular glow, a flat billboard, a painted texture or a stack of uniformly rotating spheres.

The reference GIF establishes the minimum bar for transparency, optical depth, highlight quality and material richness. BRAT must develop a distinct silhouette, motion language and state expression that exceed that bar.

## 2. Non-negotiable visual properties

### 2.1 Hollow, readable center
- The center is a genuine visual cavity / low-density region, not a solid opaque fill with a dark decal.
- Opacity and optical density build gradually from the inner cavity toward selected membranes and the outer body.
- The cavity remains readable across camera motion and state changes; effects must not accidentally fill it with bloom.
- Transparency is layered and depth-aware. It must not look like a single alpha-blended flat surface.

### 2.2 Organic body
- The silhouette is subtly asymmetric and continuously deformable.
- Deformation is low-frequency, coherent and spatially correlated; no noisy wobble, random jitter or disconnected ripples.
- The body retains a recognizable overall identity while breathing, flowing and responding to runtime states.
- Avoid the appearance of three identical concentric spheres. Distinct membranes may overlap, but each must have a deliberate role, thickness and motion relationship.

### 2.3 Optical volume and highlights
- Highlights describe curvature and depth: broad soft reflections, narrow bright accents and internal refracted-looking light should coexist at controlled intensities.
- Use view-dependent response (Fresnel-like edge response) so the surface reads as curved glass/liquid rather than a uniformly lit gradient.
- Surface and internal highlights must have different apparent depths and motion.
- Reflections must be anchored to a coherent environment model, not arbitrary moving white streaks.
- Bloom is a restrained finishing effect, never a substitute for geometry, reflections or volume.

### 2.4 Clean composition
- No visible rectangular quad, texture boundary, hard vignette edge, flat halo card or screen-space square.
- The orb must composite cleanly over dark and light-capable UI backgrounds.
- Background atmosphere is subtle and spatially separated from the orb; it must not create a box around it.
- Shadows and occlusion should reinforce volume without producing a muddy outline.

## 3. Material model

Treat the orb as a small family of related optical structures rather than one opaque sphere:

1. **Inner cavity** — low-density, mostly transparent center with controlled internal light.
2. **Inner membrane** — thin, soft, partially transmissive structure defining the cavity boundary.
3. **Primary fluid body** — the main organic volume; spatially varying thickness and absorption provide depth.
4. **Outer optical skin** — sparse, smooth highlights and edge response; it should not become a hard plastic shell.
5. **Internal light structures** — restrained filaments / fluid bands / caustic-like accents embedded at different depths, not painted on the front face.

These are conceptual material regions, not a mandate to render five complete spheres or five separate draw calls. The implementation may use meshes, shader volumes, render targets or a hybrid according to measured device capability.

### Transparency and depth
- Prefer physically motivated transmission/absorption or a stable approximation that accounts for thickness.
- Use correct depth testing and a deliberate transparency strategy; do not depend on accidental draw order.
- Where true refraction is too expensive, use a bounded screen-space/environment approximation with explicit quality tiers.
- Premultiplied-alpha/compositing behavior must be consistent across passes.
- Prevent additive glow from washing out the cavity or erasing the membrane structure.

## 4. Seven graphics mechanisms

The seven mechanisms remain semantic responsibilities, not seven mandatory GPU passes.

### Five primary mechanisms
1. **Organic Geometry** — silhouette, topology, deformation fields and coherent surface motion.
2. **Liquid Material** — cavity, membrane density, transmission, thickness, absorption and layered opacity.
3. **Dynamic Reflections** — environment response, Fresnel edge behavior, broad reflections and sharp accents.
4. **Volumetric Glow** — internal emission, scattering approximation and restrained bloom.
5. **Living Motion** — continuous breathing, drift, flow and coordinated temporal evolution.

### Two auxiliary mechanisms
6. **Atmospheric Depth** — spatial background, subtle particles/haze, depth cues and contact/shadow treatment.
7. **Reactive Dynamics** — mapping immutable BRAT Runtime snapshots/events to visual parameter targets.

The four scene-composition layers are a separate axis: **Background, Midground, Foreground, Stratosphere**. They are not additional mechanisms and do not imply four render passes.

## 5. Motion language

- One monotonic simulation clock drives every animated property.
- State changes retarget parameters; they never restart global motion or reset oscillator phases.
- Motion is continuous, eased and correlated. No independent layer should look like a separate spinning sticker.
- Idle: slow, almost breathing motion with quiet internal drift.
- Listening: attentive contraction / orientation and subtle signal-responsive motion; avoid frantic pulsing.
- Processing: deeper internal circulation and structured convergence, without a generic loading spinner.
- Speaking: controlled outward modulation / wave propagation tied to available audio envelope data.
- Error: a distinct but restrained instability or interruption cue; preserve overall identity.
- Missing audio data must degrade gracefully to state-driven motion, never freeze or jump.

## 6. Rendering and platform strategy

- Keep BRAT-owned graphics contracts independent of Filament, OpenGL ES, Vulkan and Android view classes.
- Filament 1.75.1 remains an evaluation backend until it passes the renderer decision gate.
- No backend-specific type may leak into the public graphics model.
- Separate capability discovery from quality selection. Device facts are inputs; a quality governor chooses a profile.
- Profile dimensions may include render scale, geometry detail, reflection method, volumetric approximation, particle count and target frame pacing.
- The Poco X7 Pro is the first validation target, but the design must allow lower-cost profiles for future devices.
- Measure frame time, missed frames, thermal behavior, memory and battery cost. Do not equate successful compilation with visual or performance acceptance.

## 7. Acceptance gates

### Gate A — silhouette and clean composition
- Recognizable organic form with no visible quad or rectangular halo.
- Stable silhouette at all supported aspect ratios and UI sizes.
- No obvious polygonal faceting or aliasing at normal viewing distance.

### Gate B — transparency and cavity
- Center remains visibly hollow / low-density.
- Overlapping membranes have distinct depth and opacity.
- No sorting flashes, abrupt opacity changes or opaque central patch.

### Gate C — optical quality
- Highlights communicate curvature and depth.
- Reflection response changes coherently with view and form.
- Bloom does not flatten the material or erase the cavity.
- The result reads as liquid/glass-like volume, not plastic, neon or a painted gradient.

### Gate D — living motion and state response
- No jumps when state changes rapidly.
- All layers share a continuous time base.
- Each assistant state is distinguishable without changing the orb into a different unrelated object.

### Gate E — device performance
- Stable frame pacing on Poco X7 Pro under sustained use.
- No uncontrolled thermal escalation or memory growth.
- Lower quality profiles preserve the core visual identity.

No gate is passed solely by a screenshot of a single favorable frame.

## 8. Implementation sequence

1. **Visual contract** — freeze the art direction and measurable acceptance criteria (this document).
2. **Backend-neutral scene/material contracts** — define geometry, material, lighting, motion and diagnostics data without importing renderer types.
3. **Diagnostic preview** — show each mechanism independently and in combination; expose selected quality profile and frame-time telemetry.
4. **Optical prototype** — solve cavity, membrane transparency, thickness and highlights before adding decorative particles.
5. **Motion/state prototype** — validate continuous motion and state retargeting.
6. **Device tuning** — profile quality tiers and thermal/frame pacing on the Poco X7 Pro.
7. **Integration gate** — only after visual, performance and architecture gates pass may the new renderer replace the temporary production orb.

## 9. Explicit non-goals

- Do not copy the reference GIF frame-for-frame.
- Do not replace BRAT's original orb concept with a generic energy sphere.
- Do not polish the current three-layer preview into a pretend final product.
- Do not add a rectangular glow card, flat texture, canned spinner or disconnected rotating shells.
- Do not migrate the production launcher/UI merely because the preview builds.
