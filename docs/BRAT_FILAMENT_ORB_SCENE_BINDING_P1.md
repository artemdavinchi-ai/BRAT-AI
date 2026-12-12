# Filament Organic Orb Scene Binding — P1

## Purpose

This stage connects BRAT's backend-neutral `IndexedOrbMesh` to the concrete Filament renderer. It is the first bridge from the CPU mesh foundation to a real renderable 3D scene object.

## Responsibilities

- Upload interleaved position, normal and UV vertex data to a Filament `VertexBuffer`.
- Upload triangle indices to a Filament `IndexBuffer`.
- Build a restrained baseline material using Filament MaterialBuilder.
- Create renderable entities for logical `SceneObjectId` values carrying `LivingOrbParameters`.
- Apply each resolved world transform from the immutable `GraphicsFramePacket`.
- Synchronize object visibility and update the material's shared time parameter.
- Own and destroy material instances, renderables/entities, buffers and material in a deterministic order.

## Boundaries and limitations

- The binding borrows `Engine` and `Scene`; it never owns or destroys them.
- Core packages remain free of Filament and Android types.
- The first implementation creates one shared 64 × 96 organic mesh for visible orb objects in a scene.
- The initial mesh is generated from the first visible orb's geometry parameters at time zero. Dynamic vertex-buffer deformation is deferred.
- The baseline material provides a time-varying color field, not the final liquid/optical material system.
- Index upload currently uses 16-bit indices and rejects meshes exceeding 65,535 vertices rather than silently truncating indices.
- Scene layers are not yet mapped to dedicated Filament render passes. Render order is clamped to Filament's supported priority range.
- The renderer camera still uses its existing look-at orientation path; quaternion camera orientation is not part of this milestone.

## Not included

- Production UI integration or automatic creation of a graphics runtime.
- Runtime microphone/audio capture.
- Physical refraction, environment probes, physically based glass, bloom or volumetric scattering.
- GPU deformation, dynamic mesh updates, multi-resolution LOD or quality governance.
- Acceptance of the final visual appearance. The result still requires installation and inspection on Poco X7 Pro.

## Validation sequence

1. Compile and run unit tests in CI.
2. Connect this binding to `FilamentGraphicsRenderer` and feed immutable frame packets.
3. Verify on device that the object is truly 3D, correctly transformed and visible through the transparent surface.
4. Only after visual inspection proceed to camera-orientation mapping and dynamic geometry updates.
