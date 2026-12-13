# BRAT Input & Interaction Arbitration — Architecture Decision

Date: 2026-12-13
Branch: `feature/brat-graphics-foundation`
Status: accepted architectural direction; gesture thresholds and detailed UX remain implementation decisions.

## Problem

The same touchscreen pointer can represent two different intentions:
- contacting the orb as an organic entity;
- manipulating the observer camera around the orb.

A tap on the orb must eventually be interpreted as contact and produce an organism response. A deliberate drag from one side of the orb to the other must rotate the camera, not drag or deform the orb.

These intentions must not be coupled directly to geometry or camera implementation. The orb's projected bounds are not a camera-navigation dead zone.

## Decision

Introduce a backend-neutral **Input & Interaction Arbitration** responsibility between raw platform input and domain systems.

Conceptual flow:

`Platform Pointer Input → Input Normalization → Gesture Recognition → Interaction Arbitration → Domain Intents → Spatial / Organic systems`

The arbitration layer decides which subsystem owns a gesture and emits semantic intents. It does not itself rotate the camera, deform geometry, run physics, or choose the organism's emotional/behavioral response.

## Separate intent domains

### Entity contact
Examples: touch, press/hold, release, future stroke/drag contact, pressure where supported.

Produces semantic contact intents for the Organic Interaction / future BRAT Organic Behavior System. It must not accidentally rotate the camera merely because a pointer landed on the orb.

### Observer manipulation
Examples: camera orbit, zoom, pan, reset viewpoint.

Produces camera/spatial intents consumed by the Spatial Model / camera controller. It does not mutate the orb's local geometry or entity state.

### Future object manipulation
Moving, rotating, or scaling the orb as an object is a separate intent domain. It must not be conflated with either touching the organism or moving the observer.

## Initial interaction policy

The first implementation should establish a conservative and testable baseline:

1. A pointer-down on the visible orb begins as an unresolved interaction candidate; it is not immediately committed to camera rotation or organic contact.
2. A short tap / stationary press on the orb resolves to entity contact.
3. Any deliberate pointer movement that crosses the configured movement threshold resolves to observer camera orbit under the default Graphics Lab navigation policy, including movement that begins and remains entirely within the orb's projected bounds. The pointer does not need to reach or cross the opposite edge of the orb.
4. Direction and path within the orb do not change ownership: center-to-edge, edge-to-center, edge-parallel, diagonal, and other directions all resolve to camera orbit once the threshold is crossed.
5. After the gesture resolves to camera orbit, ownership remains with the camera even if the pointer later leaves the orb's projected bounds.
6. A pointer-down outside the orb can resolve to camera navigation after the same gesture-recognition rules.
5. Multi-pointer gestures are recognized independently (for example, zoom) and must not be misreported as multiple organic touches unless an explicit interaction mode requests that.
6. Once arbitration assigns pointer ownership to a gesture, ownership remains stable for that gesture until all participating pointers are released or cancelled. No mid-gesture ownership flip-flop.
7. Pointer cancellation, lifecycle loss, and interrupted gestures must release ownership cleanly and must not leave the camera or entity in a pressed state.

This baseline intentionally prioritizes reliable camera navigation for a deliberate drag across the orb and reliable contact semantics for a tap/press.

## Important ambiguity: future surface strokes

A single-finger stroke across the orb can mean either:
- a camera drag passing over the orb; or
- a finger moving along the organism's surface.

These are physically similar input trajectories. A classifier cannot always infer intent perfectly from coordinates alone. The architecture must support configurable gesture profiles, explicit modes/modifiers, and recognizer priority so that future surface stroking can be introduced without breaking camera navigation. The initial policy above is the Graphics Lab default, not a permanent limitation on organic interaction.

Do not solve this ambiguity by allowing both camera and organism to consume the same pointer stream simultaneously by default. That would make behavior unpredictable and camera motion contaminate contact interpretation.

## Ownership and subsystem boundaries

- Platform layer: delivers raw pointer events and platform-specific pressure/tool metadata.
- Input normalization: converts platform events to stable pointer IDs, coordinates, timestamps, and cancellation semantics.
- Hit testing: determines whether a pointer intersects the rendered orb, using the current viewport/camera/geometry information available to the input system.
- Gesture recognition: recognizes tap, press, drag, multi-pointer, and cancellation without owning domain behavior.
- Arbitration: selects the winning intent/owner according to the active interaction profile.
- Spatial Model: consumes camera intents and resolves observer/camera transforms.
- Organic Interaction: consumes contact intents and later resolves contact points/forces against the entity.
- Organic Geometry: receives shape contributions/state from its proper upstream systems; it does not inspect Android MotionEvents or decide camera behavior.
- BRAT Organic Behavior System: later interprets stimuli in context and chooses behavioral response; it does not parse raw pointer coordinates.

## Architectural constraints

- No Android MotionEvent, Compose pointer API, Filament, or GPU types in backend-neutral arbitration contracts.
- Camera control must not live inside Organic Geometry or the organism behavior system.
- Contact recognition must not be embedded inside Filament renderer bindings.
- Raw input events and semantic interaction intents are distinct data types.
- Intent ownership must be deterministic and testable without rendering or a device.
- Graphics Lab and future Main Screen may use different interaction profiles, but share the same arbitration architecture.
- User-facing sensitivity/gesture customization can be added later as bounded configuration, not hardcoded forks.

## Required tests before device integration

- tap on orb → entity-contact intent, no camera orbit;
- stationary press/release → correct contact lifecycle;
- drag beginning on orb and moving in any direction beyond threshold, even if it stays within the orb's projected bounds → camera-orbit intent under the default Lab profile;
- short movement from center toward edge, edge toward center, or along an edge → camera-orbit intent after threshold, without requiring the opposite edge to be reached;
- once camera ownership is assigned, moving outside the orb does not change gesture ownership;
- drag beginning outside orb → camera-orbit intent;
- movement below threshold → no premature camera movement;
- pointer cancellation/lifecycle interruption → ownership released;
- multi-pointer zoom → camera zoom, not accidental entity-contact duplication;
- ownership remains stable after classification;
- hit testing remains correct when camera target and orb are away from world origin;
- viewport changes / floating-window resizing do not leave stale hit-test coordinates.

## Implementation order

1. Inspect the actual Android/Compose input entry point and current camera gesture wiring.
2. Identify the smallest platform boundary where raw pointer input can be normalized.
3. Define pure Kotlin pointer/gesture/intent contracts and deterministic arbitration tests.
4. Route existing camera gestures through arbitration without changing accepted Spatial Model behavior.
5. Add tap/press contact intent as an event-only path; no organism reaction yet.
6. Verify build, install on Poco X7 Pro, and test camera drag/tap behavior before accepting the stage.
7. Add richer surface stroke/contact semantics only after the baseline is stable.

## Relationship to Organic Geometry / Surface Data

Input arbitration does not replace the Organic Geometry / Surface Data workstream. It is an adjacent upstream subsystem. Contact intents will eventually need a stable bridge to surface hit testing and surface-local/world-space contact data. The accepted SurfaceData contract and its future frame transport should provide the geometric side of that bridge; arbitration remains responsible only for deciding what the user's gesture means and who owns it.
