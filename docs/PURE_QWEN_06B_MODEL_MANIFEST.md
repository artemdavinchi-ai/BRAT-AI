# Pure Qwen3-TTS 0.6B CustomVoice model manifest

This manifest is the only accepted model package for the Pure C experiment. Do not reuse the existing Serveurperso GGUF pair as a substitute.

## Immutable source

- Hugging Face repository: `Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice`
- Model revision: `84120d3482174bce7756cd4bed7a78a57286cbc6`
- Model family: Qwen3-TTS-12Hz-0.6B-CustomVoice (not Base, not VoiceDesign)
- License: Apache-2.0
- Upstream Pure revision: `gabriele-mastrapasqua/qwen3-tts@ef339be58a778b062e1c14382347964552eae007`

## Required files

All paths are relative to one model root. Preserve the `speech_tokenizer/` subdirectory.

| Path | Expected size | SHA-256 |
|---|---:|---|
| `config.json` | 4.91 kB | pinned by model revision |
| `generation_config.json` | 245 B | pinned by model revision |
| `tokenizer_config.json` | 7.34 kB | pinned by model revision |
| `preprocessor_config.json` | 127 B | pinned by model revision |
| `model.safetensors` | 1,811,626,576 B | `bc3c7e785eb961179c25450d1acff03f839e0002f2f3a5aeb67b5735c0fa2adb` |
| `vocab.json` | about 2.78 MB | pinned by model revision |
| `merges.txt` | about 1.67 MB | pinned by model revision |
| `speech_tokenizer/config.json` | 2.34 kB | pinned by model revision |
| `speech_tokenizer/configuration.json` | 76 B | pinned by model revision |
| `speech_tokenizer/model.safetensors` | 682,293,092 B | `836b7b357f5ea43e889936a3709af68dfe3751881acefe4ecf0dbd30ba571258` |
| `speech_tokenizer/preprocessor_config.json` | 234 B | pinned by model revision |

The two Safetensors weights alone occupy 2,493,919,668 bytes (about 2.32 GiB). The full package is approximately 2.5 GB decimal. This is materially larger than the existing two-file GGUF package.

## Runtime validation requirements

Before calling `qwen_tts_load_ex`, the app must verify:
- every required file exists and is non-empty;
- the two large weight files match the SHA-256 values above;
- metadata identifies `tts_model_size=0b6`, `tts_model_type=custom_voice`, and the 12 Hz tokenizer;
- `speech_tokenizer/model.safetensors` and its three metadata files are present;
- all paths remain canonical children of the selected model root.

The app may compute and persist SHA-256 values for the small metadata/tokenizer files on first installation, but must never silently accept a different model revision. Downloads must use the immutable revision in every URL, not `main`.

## Important format distinction

Pure's `qwen_tts_load_ex(model_dir, silent, use_int8, use_int4)` loads the main Safetensors model and the separate Safetensors speech tokenizer directory. The Pure GGUF Talker override is an optional post-load override; it does not eliminate the Safetensors base model or speech tokenizer requirements. The existing `qwen-talker-0.6b-customvoice-Q4_K_M.gguf` plus `qwen-tokenizer-12hz-Q4_K_M.gguf` pair is therefore not a complete Pure model directory.
