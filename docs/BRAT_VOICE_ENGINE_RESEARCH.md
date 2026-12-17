# BRAT Voice System — Engine Research Notes

**Status:** Preliminary research; no engine/model selected  
**Branch:** `feature/brat-voice-system`  
**Updated:** 2026-12-18

## Executive summary

The strongest first technical candidate to prototype is **sherpa-onnx as the Android/Kotlin inference runtime**, with Russian VITS/Piper-derived voices evaluated as candidate model resources.

This is a candidate for an isolated proof of concept, not an approved production dependency or final voice selection.

Reasons:
- sherpa-onnx documents Android support for arm64 and Kotlin/Java APIs;
- it exposes offline TTS and has a dedicated Android TTS sample/application path;
- its Kotlin API includes model configuration types for multiple offline TTS families;
- its model catalogue includes Russian VITS/Piper-derived voice packages.

Important caveat: the runtime's Apache-2.0 license does not automatically grant rights to every model it can load. Each voice/model and its training-data provenance must be reviewed independently.

## Candidate A — sherpa-onnx runtime

**Preliminary status:** Strongest Android integration candidate; validate in a small isolated prototype.

Evidence:
- The project documents local/offline TTS and Android support, including arm64, plus Kotlin and Java APIs.
- The Kotlin API exposes offline TTS model configuration types, including VITS, Matcha, Kokoro, ZipVoice and Kitten configurations.
- The project maintains Android TTS examples and an Android TTS engine source tree.

Potential benefits:
- Kotlin integration is aligned with the existing Android application.
- Model files are separate from the runtime, which fits the BRAT Model Registry / Resource Manager architecture.
- A single runtime family can potentially load different registered model resources.
- It provides a path to test synthesis independently of MainActivity.

Risks / validation:
- Confirm the exact runtime artifact, ABI packaging, Android minimum API, native library size and maintenance/version policy.
- Confirm model load/unload behavior, cancellation limits, threading and memory release.
- Measure CPU/RAM/thermal behavior on the target POCO rather than assuming GPU/NPU acceleration.
- Verify that the runtime can support the desired output streaming and stop semantics.
- Do not use the standalone sherpa TTS APK as a dependency; BRAT should integrate the library/runtime directly.

## Candidate B — Russian Piper-derived VITS voices

**Preliminary status:** Useful audition/prototype candidates; licensing must be resolved per exact voice before bundling or redistributing.

The sherpa-onnx Android TTS catalogue currently lists arm64 packages for Russian Piper-derived VITS voices including:
- `ru_RU-irina-medium`
- `ru_RU-ruslan-medium`
- `ru_RU-denis-medium`
- `ru_RU-dmitri-medium`

The Piper voice catalogue reports approximately 63 MB for the Irina medium ONNX model alone. A Russian medium voice therefore may have a meaningful storage footprint; two such models could add roughly 126 MB of model weights before runtime/configuration overhead. Exact sizes must be read from the selected model manifests, not inferred from this estimate.

Important licensing findings:
- The current Piper engine repository states that its engine code is GPL-3.0-or-later.
- The sherpa-onnx runtime code is Apache-2.0, but its documentation explicitly warns that supported models have their own licenses.
- Piper voice model cards carry dataset/provenance information and can have different or unclear licensing.
- The Irina model card reports the RHVoice dataset with license marked Unknown.
- Piper's commercial-use page lists `ru_RU-denis-medium` as CC0 at the dataset-chain level, but there is also a public clarification thread questioning the Lessac initialization/provenance for Russian Denis/Dmitri. This needs resolution before any redistribution decision.

Therefore:
- Do not bundle Irina based solely on a repository-level MIT label.
- Do not assume a Piper voice is freely redistributable because the model repository or catalogue has an MIT label.
- Obtain and archive the exact model card, source revision, file hashes, license and provenance for each selected model.
- Treat voice audition and production redistribution approval as separate gates.

## Candidate C — XTTS-v2

**Preliminary status:** Research-only / likely not the first Android implementation path.

Positive:
- Official Coqui documentation lists Russian among supported languages.
- It supports multilingual synthesis and voice cloning from a short reference sample.

Concerns:
- The official material describes the model and Python inference workflow; it does not establish a straightforward native Android/Kotlin deployment path.
- Model/runtime footprint, memory use, startup latency and CPU performance on Android remain unverified.
- Coqui Public Model License terms require separate review.
- A short voice sample does not itself settle rights to the cloned speaker's voice.

Do not choose XTTS-v2 for the first implementation without a demonstrated Android-native or realistically embeddable runtime and measured target-device results.

## Candidate D — Kokoro

**Preliminary status:** Do not prioritize for the initial Russian voice line until Russian language support is confirmed.

sherpa-onnx has a Kokoro model configuration and distributes multilingual/English Kokoro packages. This proves runtime support for the model family, not that the required Russian language is supported by a particular checkpoint. The exact model's language list and license must be checked before considering it for Leon/Amelia.

## Provisional direction

1. Build a minimal isolated sherpa-onnx Kotlin proof of concept, without touching MainActivity or BRAT core.
2. Load one Russian model from an app-managed directory rather than packaging it into the APK.
3. Exercise initialization, synthesis, audio output, cancellation, release and repeated requests.
4. Benchmark at least two male and two female Russian candidates by listening to the same fixed test corpus.
5. Collect model size, cold-start time, warm synthesis speed, peak memory, CPU load and thermal behavior.
6. Resolve redistribution rights for each exact candidate before designating Leon or Amelia as bundled profiles.
7. Only then freeze the production engine/model choice and delivery strategy.

## Audition corpus

All candidates must be evaluated using identical text, including:
- ordinary conversational phrases;
- longer compound sentences;
- numbers, dates, times and abbreviations;
- Russian names and inflections;
- questions, emphasis and punctuation;
- short command confirmations and longer assistant responses.

Evaluation dimensions:
- naturalness and absence of robotic artifacts;
- Russian stress and pronunciation;
- intelligibility at normal and faster playback;
- prosody, pauses and sentence endings;
- perceived age/timbre/character suitability;
- latency and resource consumption.

Do not assign a model to Leon, Amelia, Yana or Tessa based on filename, gender assumption or a single sample. Profile identity assignment follows actual audition and technical/legal validation.

## Sources

- sherpa-onnx project README: https://github.com/k2-fsa/sherpa-onnx
- sherpa-onnx Android TTS engine and model catalogue: https://k2-fsa.github.io/sherpa/onnx/tts/apk-engine-cn.html
- sherpa-onnx Kotlin TTS API: https://github.com/k2-fsa/sherpa-onnx/blob/master/sherpa-onnx/kotlin-api/Tts.kt
- Piper voice catalogue: https://huggingface.co/rhasspy/piper-voices
- Piper voice licensing: https://github.com/OHF-Voice/piper1-gpl/blob/main/docs/LICENSING.md
- Piper commercial-use voice list: https://github.com/OHF-Voice/piper1-gpl/blob/main/docs/COMMERCIAL_USE.md
- Russian Irina model card: https://huggingface.co/rhasspy/piper-voices/blob/main/ru/ru_RU/irina/medium/MODEL_CARD
- XTTS-v2 documentation: https://docs.coqui.ai/en/stable/models/xtts.html
