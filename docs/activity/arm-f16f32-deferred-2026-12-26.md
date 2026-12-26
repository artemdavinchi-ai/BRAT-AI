# ARM F16xF32 deferral — 2026-12-26

## Decision

The experimental ARMv8.2 FP16-vector F16 x F32 dot kernel is removed from the active Golden F32 Gate-Up branch. It is not part of the current Talker optimization sequence.

Reconsideration is deferred until the existing Talker optimizations and their directed combinations have been completed and evaluated. Reintroduction is not guaranteed.

## Removed from this branch

- ARM F16xF32 experiment toggle in the diagnostic UI.
- Kotlin runtime/API parameters and JNI boolean dispatch argument.
- Native GGML enable/disable control and per-worker hit/fallback markers.
- Configure-time patch that injected the custom ARM dot implementation into pinned GGML `vec.cpp`.
- ARM-specific profiler marker filtering and JNI reset calls.

## Preserved

- Upstream GGML CPU backend and ordinary CPU dispatch.
- Existing general backend/KleidiAI diagnostics; these are not the removed custom ARM F16xF32 kernel.
- FULL/SUMMARY journal selection and final-dump behavior.
- Gate-Up Branch A experiment and its explicit load/graph markers.
- Golden F32 arithmetic baseline; no DAC precision or arithmetic path was changed by this removal.

## Verification status

Source cleanup has been committed to the working branch. A fresh Android CI build is required to validate Kotlin/JNI signature agreement, CMake configuration and APK assembly. No device performance claim is made until that build passes and the user runs the planned ten phone tests.
