# BRAT Living Orb — P1 Optical Volume Workbench

Status: first shader-backed visual prototype; not production-integrated.

## What P1 implements

- BRAT-owned OpenGL ES 2.0 renderer, compatible with the project's minSdk 26 baseline.
- A ray/sphere intersection followed by front-to-back integration through a deforming liquid shell.
- A hollow center protected from internal emission and atmospheric glow.
- Separate density contributions for the outer optical skin, inner membrane and primary fluid band.
- View-dependent Fresnel edge response, broad specular response and narrow highlights.
- A shared monotonic GraphicsClock; state changes retarget five smoothed state weights without restarting time.
- A separate in-app workbench, opened from the main navigation drawer. It does not replace the production LivingOrbView or the Filament evaluation screen.

## State controls

IDLE, LISTENING, PROCESSING, SPEAKING and ERROR can be selected in the workbench. Audio input is exposed through the renderer boundary but is not yet wired to live microphone RMS in this preview.

## Known limitations — intentionally not claimed as solved

- The current normal is a radial approximation; a later pass should derive a deformed surface normal.
- Reflections are procedural lighting approximations, not captured environment reflections or physically correct refraction.
- The volume integration is a bounded shell approximation, not a full participating-media solver.
- Particle/stratosphere composition and quality-tier governor are not yet implemented.
- Shader compile/link and visual/performance acceptance still require device validation on POCO X7 Pro.

## Next passes

1. Compile and run on the target device; fix shader/compiler/device issues.
2. Tune silhouette, cavity readability, membrane separation and specular placement against the approved art direction.
3. Add depth-separated filaments/caustic structures and controlled atmospheric particles.
4. Add quality tiers and GPU/frame-time telemetry before increasing ray-march cost.
5. Keep production integration blocked until the visual and performance gates are met.
