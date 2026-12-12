# BRAT Platform Compatibility Layer

Status: **Architecture baseline — approved for implementation**
Branch: `spike/filament-living-orb`

## 1. Core rule

BRAT is one application with one set of product behavior and stable internal contracts. It must not be forked into separate applications for different Android SDK levels.

The build uses a modern Android SDK to compile the application. At runtime, BRAT detects the actual device API level and hardware capabilities, then selects the safest available implementation for each feature.

**A newer compile SDK does not upgrade the Android version on the device.** It only makes newer compile-time APIs available to the build. Every API introduced after the minimum supported level must be guarded and have a fallback or be explicitly unavailable.

## 2. Version policy

Initial project policy for this renderer spike:

| Setting | Value | Meaning |
|---|---:|---|
| `minSdk` | 26 | Lowest Android API level the APK may install on |
| `compileSdk` | 37 | API surface used to compile the project and satisfy the current Filament AAR metadata |
| `targetSdk` | 36 | Android behavior contract currently selected for the app; do not raise without a behavior and permission audit |

These values are intentionally independent. Do not set `minSdk` equal to `compileSdk`, and do not assume that compiling against API 37 means API 37-only features are available on API 26–36 devices.

The CI workflow must install the exact compile platform. If the platform is distributed on a non-stable SDK channel, CI may include that channel when resolving the package, but it must verify that `platforms/android-37` actually exists before starting Gradle.

## 3. Compatibility Registry

The registry describes requirements per capability, not just one global Android version.

Each capability entry must declare:

- stable capability key;
- minimum Android API level, if the Android API is involved;
- required hardware or system feature;
- preferred implementation;
- fallback implementation;
- whether the capability is optional or required;
- diagnostic reason when unavailable.

Example capability keys:

- `platform.audio.capture`
- `platform.audio.focus`
- `platform.notifications`
- `graphics.vulkan`
- `graphics.gles3`
- `graphics.filament`
- `graphics.high_refresh`
- `graphics.depth_effects`
- `device.thermal_status`
- `device.memory_budget`

A capability is enabled only when both its API requirements and hardware requirements are satisfied.

## 4. Runtime Capability Detection

At startup, BRAT Core asks the Device & Platform Layer for an immutable capability snapshot.

The snapshot should include:

- Android API level and, where safely available, full/minor SDK level;
- supported graphics APIs and relevant GPU features;
- display size, density, refresh-rate modes and safe window bounds;
- memory class and available runtime memory signals;
- thermal status where the platform exposes it;
- audio input and output capabilities;
- supported system integrations.

All newer platform calls must be protected by API-level checks. Newer fields such as full/minor SDK identifiers must not be referenced on older Android versions without first checking the base API level.

Capability detection is evidence, not a promise: renderer initialization must still handle backend creation failures and fall back safely.

## 5. Graphics backend selection

The renderer is selected by capability, not by Android version alone.

1. Prefer the validated high-quality backend when its API and GPU requirements are met.
2. Fall back to a compatible OpenGL ES path when Vulkan or the preferred backend is unavailable or fails initialization.
3. Fall back to a lightweight 2D/Canvas presentation if neither accelerated path is usable.
4. If a backend fails after startup, transition to the fallback without crashing the assistant.

Filament remains behind a BRAT Renderer Adapter. BRAT scene data, materials, animation states and visual identity must not depend on Filament-specific types.

The actual backend support matrix must be filled from device tests; do not infer Vulkan support solely from an Android API level.

## 6. Adaptive quality profiles

Quality is independent from feature availability. A device may support a feature but need a lower-cost quality profile.

Initial profiles:

- **Ultra** — full validated effects, highest supported resolution and frame target.
- **High** — full visual language with reduced expensive sampling or particle density.
- **Balanced** — fewer particles, lower render scale and restrained post-processing.
- **Lite** — simplified materials and effects, stable low-power presentation.
- **Safe** — basic fallback renderer with essential assistant interaction preserved.

The Performance Governor chooses a profile from measured frame times, memory pressure, thermal signals, display mode and user preference. It uses hysteresis so quality does not oscillate every few frames.

Reducing quality must preserve the orb silhouette, palette, state language, transitions and interaction semantics. Visual identity is invariant; implementation cost is adaptive.

## 7. API compatibility rules

- Compile against the current project compile SDK.
- Keep the minimum API at the lowest version the project is prepared to test and support.
- Guard calls to newer Android APIs with explicit version checks.
- Put version-specific behavior behind adapters rather than scattering checks across UI and logic code.
- Prefer capability checks over device-model allowlists.
- Never assume that two devices with the same Android API have the same GPU, memory, refresh rate or vendor behavior.
- Keep target SDK changes separate from compile SDK updates and validate permission, background execution, notification, media and service behavior before raising it.
- Treat missing optional capabilities as a normal operating condition, not an application failure.

## 8. Validation matrix

The compatibility matrix is a test plan, not a claim that every row has already passed.

| Device class | Android/API range | Required validation |
|---|---|---|
| Legacy baseline | API 26–28 | Install, launch, voice/assistant core, Lite/Safe rendering |
| Mid-generation | API 29–32 | Permissions, media, lifecycle, GLES fallback |
| Modern | API 33–35 | Notifications, audio, background behavior, graphics |
| Current | API 36 | Main integration target and performance baseline |
| Newest | API 37+ | New API guards, SDK minor-level handling, renderer validation |

The first physical-device target remains POCO X7 Pro. Additional Android versions and GPU families are added to the matrix as actual devices or emulators become available.

## 9. Implementation sequence

1. Keep the CI compile platform installation deterministic.
2. Add typed platform capability contracts to Device & Platform Layer.
3. Add a Compatibility Registry with minimum API and hardware requirements.
4. Add runtime capability detection and diagnostics.
5. Put Filament and GLES behind renderer adapters.
6. Add backend fallback and Safe profile.
7. Add adaptive quality selection using measured performance and thermal signals.
8. Add automated tests for API gates and capability resolution.
9. Validate on real devices before claiming support for a matrix row.

No changes to the production `main` branch are authorized by this document. The renderer and compatibility work remains isolated until build, automated tests and device validation pass.
