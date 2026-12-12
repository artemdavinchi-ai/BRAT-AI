# Filament Living Orb Spike

Status: **isolated renderer evaluation**
Branch: `spike/filament-living-orb`
Base: successful Glass Edition validation on `feature/glass-edition-foundation`
Production integration: **not authorized by this spike**

## Why this spike exists

The current `LivingOrbView` is a Canvas-based 2D baseline. It is not to be incrementally decorated into the target Orb. This spike evaluates whether Filament can support the approved volumetric, liquid, refractive visual target on real Android hardware.

Filament is a candidate renderer, not yet a permanent BRAT dependency.

## Confirmed technical fit

The current official Filament project documents:
- Android Java/JNI API and Maven Central artifacts.
- OpenGL ES 3.0+ and Vulkan 1.0 backends on Android.
- PBR materials, HDR, bloom, screen-space reflections/refraction, dynamic resolution, and anti-aliasing.
- Custom material definitions compiled to platform shader packages with `matc`.
- Android samples for transparent rendering, render-to-texture, procedural effects, and frame pacing.
- A dedicated Android `FramePacer` sample that uses expected presentation time and can target 30/60/120 FPS.

The project is Apache-2.0 licensed. The exact runtime version and matching `matc` version must be pinned together. Initial evaluation target: Filament 1.75.1 (pinned from the upstream Filament v1.75.1 build configuration, which declares compileSdk 34; API 36 compatibility will be verified by the consuming app build; runtime and material-builder artifacts use the same exact version). Runtime and material-builder artifacts use the same exact version.

Official references:
- https://github.com/google/filament
- https://google.github.io/filament/
- https://google.github.io/filament/main/materials.html
- https://github.com/google/filament/tree/main/android/samples

## Spike boundaries

- Do not modify `MainActivity`, speech recognition, TTS, memory, command dispatch, or the current Glass UI.
- Do not replace `LivingOrbView` in the production screen.
- Do not add a permanent renderer abstraction until the prototype demonstrates value.
- Keep the renderer entry point isolated and removable.
- Keep the spike off `main` and out of the existing Glass Edition PR until reviewed.

## Prototype sequence

### P0 — Renderer bring-up

**Initial source implementation added:** `FilamentOrbPreviewActivity.kt`, exposed as a separate `BRAT Graphics Lab` launcher entry. It uses a transparent Android `SurfaceView`, Filament engine lifecycle, runtime material compilation, a procedural UV sphere mesh, and three independently transformed material layers. This is a renderer smoke-test / layered-volume scaffold, not the approved final Orb.

Create an isolated Android preview entry point using Filament's Android `UiHelper`, `SurfaceView` or `TextureView`, explicit engine lifecycle, and a single-thread-owned Filament engine.

Acceptance:
- Renderer initializes and shuts down without leaks/crashes.
- Surface recreation and Activity pause/resume are handled.
- The preview can render over a controlled/transparent surface without a rectangular opaque backing.
- Build does not alter current assistant behavior.

### P1 — Volumetric foundation

Replace the sample primitive with procedural geometry:
- inner dark cavity/core;
- two independently deforming translucent membrane surfaces;
- controlled depth separation and camera perspective;
- platinum/pearl monogram positioned behind the front membrane, deep in the volume;
- sparse depth-aware particles.

No mechanical rings, generic bubble clusters, or flat gradient discs.

### P2 — Optical/material proof

Evaluate custom Filament materials and post-processing:
- IOR / transmission / absorption / thickness response;
- view-dependent refraction and controlled reflection;
- cyan/blue liquid highlights over a deep blue-violet interior;
- HDR emission and restrained bloom;
- tone mapping and color consistency.

Important limitation to test: screen-space refraction is view-dependent and cannot provide physically complete multi-layer optical transport in every overlap. If the required look exceeds Filament's material/post-process model, isolate a custom GLES/Vulkan pass for that effect rather than forcing the whole renderer to change.

### P3 — Motion and assistant states

Drive animation from monotonic elapsed time / delta time, not frame count. Add state inputs for idle, listening, thinking, speaking, and error. Smooth audio-level input before it affects membrane deformation or emission.

### P4 — Performance and device validation

Use Filament's Android frame-pacing facilities where compatible with the selected backend. Measure on POCO X7 Pro:
- actual supported display modes;
- frame-time distribution and missed frames;
- CPU/GPU timings where available;
- memory and APK size impact;
- thermal behavior during sustained rendering;
- pause/resume and background behavior.

30/60/120 FPS are targets only when supported by the device/display and sustainable under load. Prefer stable 60 over unstable 120.

## Decision gate

Filament is accepted for BRAT Graphics Core only if the POCO prototype:
1. visibly achieves convincing depth and layered liquid membranes;
2. avoids square alpha artifacts and flat/cartoon-like appearance;
3. supports the intended palette and restrained optical effects;
4. sustains an acceptable frame-time profile without runaway thermal load;
5. remains cleanly isolated behind a BRAT-owned renderer boundary.

A successful compile or a generic rotating sphere is not a pass.

## Current status

- Architecture baseline exists in `docs/BRAT_RUNTIME_ARCHITECTURE.md`.
- Glass Edition validation run #197 completed successfully on the feature branch.
- P0 source scaffold and isolated Filament dependencies have been committed to this spike branch; CI and on-device validation are pending.
- This document does not claim that Filament has been integrated into the production screen or that the approved Orb has been implemented.
