# BitNet Assistant

An Android-first, offline chat assistant built around Microsoft's BitNet b1.58 2B4T model.

## Target device

This development branch is tuned as a first test build for the Samsung Galaxy A17 5G with 8 GB RAM:

- Android 11 or newer (minSdk 30)
- ARM64 (arm64-v8a)
- 2,048-token context window to keep memory use conservative
- Four inference threads for the first device test

Other devices may install the APK, but this branch is currently built for ARM64 phones.

## AI runtime and model

- Android inference: [llmedge 0.4.7.2](https://github.com/Aatricks/llmedge)
- Runtime: ik_llama.cpp
- Model preset: ModelPresets.bitnet
- Model weights: [tdh111/bitnet-b1.58-2B-4T-GGUF](https://huggingface.co/tdh111/bitnet-b1.58-2B-4T-GGUF)
- Quantization: IQ2_BN
- Model download: approximately 988 MB

The preset is important: it selects the IQ2_BN file supported by the bundled runtime and supplies the BitNet chat template. Do not replace it with the Microsoft I2_S GGUF file unless the runtime is changed and validated for that quantization.

## First launch

1. Install the debug APK from the GitHub Actions artifact.
2. Connect to Wi-Fi or another reliable internet connection.
3. Send the first message. The app downloads the model and then loads it into memory.
4. Keep the app open while the first download and model load finish.
5. Subsequent chat inference runs locally and does not need an internet connection.

Keep roughly 1.5–2 GB of free storage available for the model and temporary download/cache overhead.

## Current scope

- Local BitNet text generation
- Multi-turn chat within the current app session
- Model download progress
- Conservative context and thread settings
- ARM64 debug APK produced by GitHub Actions

Voice input/output, web search, app launching, calls, and message-sending tools are not enabled in this milestone. Phone actions will need explicit Android permissions and confirmation flows before they are added.

## Build

GitHub Actions builds the debug APK on pushes to main, fix/**, and phone/**, pull requests targeting main, or manual workflow dispatch.

The artifact is named locally-ai-bitnet-a17-debug.

## Validation note

A successful CI build verifies that the Android project compiles and packages. It does not prove native inference works on every physical phone. The first on-device run on the Galaxy A17 5G is still required to validate model download, native loading, memory use, temperature, and generation speed.
