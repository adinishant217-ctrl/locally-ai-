# BitNet Assistant — A17 resource-aware test build

An Android-first, offline text assistant for the Samsung Galaxy A17 5G (8 GB RAM), currently built around Microsoft's BitNet b1.58 2B4T model. This branch establishes the resource-management foundation for the larger local-agent architecture.

## Target device

- Android 11 or newer (minSdk 30)
- ARM64 (arm64-v8a)
- Samsung Galaxy A17 5G, 8 GB RAM target
- Java 17 / Android Gradle Plugin build configured in the project

## Current model and runtime

- Android inference: [llmedge 0.4.7.2](https://github.com/Aatricks/llmedge)
- Native runtime: ik_llama.cpp
- Model preset: `ModelPresets.bitnet`
- Model: [tdh111/bitnet-b1.58-2B-4T-GGUF](https://huggingface.co/tdh111/bitnet-b1.58-2B-4T-GGUF)
- Quantization: IQ2_BN
- Approximate model download: 988 MB

The current app downloads BitNet on first use and stores it in app-private storage. Subsequent inference can run offline. This branch does **not yet bundle every proposed specialist model inside the APK**; those models must pass runtime, license, language-quality, memory and thermal validation before being added.

## Resource-aware inference

The new `DeviceResourcePolicy` samples Android's available-memory and thermal signals whenever a BitNet session is created. It selects one of three CPU profiles:

| Tier | Context | Prompt threads | Generation threads | Micro-batch |
|---|---:|---:|---:|---:|
| Normal | 1536 | 4 | 2 | 256 |
| Warm | 1024 | 3 | 2 | 128 |
| Hot / memory pressure | 768 | 2 | 1 | 64 |

The normal micro-batch starts from the best repeatable A17 measurement recorded in project testing. Warm/hot profiles intentionally trade some speed for lower resource use. The app does not force GPU execution, kill other apps, or change their process priority.

The existing runtime also:
- Keeps the prepared BitNet session across Activity recreation.
- Serializes inference so two native sessions are not created for overlapping requests.
- Releases the native runtime when Android reports serious memory pressure.
- Preserves the model file in app-private storage so it can be reloaded offline.

These policies are starting points, not guarantees of a fixed temperature or memory footprint. Physical-device testing is required.

## Current functionality

- Local BitNet text generation and streaming output
- Multi-turn chat in the current app session
- One-time model download with progress reporting
- Fast deterministic greetings and arithmetic handling
- On-device CPU/GPU capability benchmark controls
- Adaptive RAM/thermal inference profile selection
- Android memory-pressure handling
- ARM64 debug APK through GitHub Actions

## Not implemented in this milestone

The following are architecture targets, not features in this APK yet:

- Bundled writing, coding and search specialist models
- Hindi/English/Hinglish speech recognition and TTS
- Wake-word detection and real-time barge-in
- Persistent cross-session conversation memory
- Agent planning and multi-step task execution
- Native phone-control tools and Accessibility automation
- Integrated Wireless ADB pairing/client and approved shell actions
- Full permission, confirmation and action-verification UI

Each feature will be added only after compatibility, safety and device tests. Integrated ADB must be validated on the A17 and remains subject to Android shell restrictions; it does not provide root or unrestricted system access.

## Build and CI

GitHub Actions builds and runs unit tests on pushes to `main`, `fix/**`, `phone/**`, and `release/**`, and on pull requests targeting `main`.

The debug artifact is named `locally-ai-bitnet-a17-debug`.

## Test checklist for the Galaxy A17

1. Install the CI APK and confirm it launches.
2. Confirm the existing BitNet model is found or downloads once.
3. Run several short and long prompts and note first-token latency and tokens/sec.
4. Run the CPU benchmark with the phone initially cool.
5. Repeat after sustained use to compare thermal throttling.
6. Switch between the assistant and other apps; check that multitasking remains responsive.
7. Check that the app releases its native model session after Android memory pressure.
8. Report crashes, force closes, excessive heat, battery drain or unusually slow model reloads.

A successful CI build proves compilation, unit tests and APK packaging only. It does not prove native inference, thermal behaviour or model quality on the physical phone.
