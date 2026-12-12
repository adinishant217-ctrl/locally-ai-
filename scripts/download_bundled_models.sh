#!/usr/bin/env bash
set -euo pipefail

ASSET_DIR="app/src/main/assets/models"
mkdir -p "$ASSET_DIR"

download_model() {
  local name="$1"
  local url="$2"
  local minimum_bytes="$3"
  local destination="$ASSET_DIR/$name"

  if [[ -s "$destination" ]] && [[ "$(stat -c%s "$destination")" -ge "$minimum_bytes" ]]; then
    echo "Using cached model asset: $name"
    return
  fi

  rm -f "$destination"
  echo "Downloading bundled model: $name"
  curl --location --fail --retry 5 --retry-all-errors \
    --connect-timeout 30 --output "$destination" "$url"

  local actual_bytes
  actual_bytes="$(stat -c%s "$destination")"
  if [[ "$actual_bytes" -lt "$minimum_bytes" ]]; then
    echo "Model download is incomplete: $name ($actual_bytes bytes)" >&2
    exit 1
  fi
  sha256sum "$destination"
}

# The app ships the model weights inside its APK assets. On first launch,
# BundledModelInstaller copies the selected model into app-private storage.
download_model \
  "bitnet1582b4t-iq2_bn.gguf" \
  "https://huggingface.co/tdh111/bitnet-b1.58-2B-4T-GGUF/resolve/main/bitnet1582b4t-iq2_bn.gguf" \
  900000000

download_model \
  "SmolLM2-360M-Instruct-Q2_K.gguf" \
  "https://huggingface.co/tensorblock/SmolLM2-360M-Instruct-GGUF/resolve/0f5adbb/SmolLM2-360M-Instruct-Q2_K.gguf" \
  190000000

download_model \
  "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf" \
  "https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf" \
  450000000

download_model \
  "Qwen3-0.6B-Q2_K.gguf" \
  "https://huggingface.co/tensorblock/Qwen_Qwen3-0.6B-GGUF/resolve/40d7f04/Qwen3-0.6B-Q2_K.gguf" \
  300000000

download_model \
  "ggml-base-q5_1.bin" \
  "https://huggingface.co/khoben/whisper-ggml/resolve/main/ggml-base-q5_1.bin" \
  55000000

download_model \
  "supertonic-duration_predictor.int8.onnx" \
  "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4/duration_predictor.int8.onnx" \
  3000000

download_model \
  "supertonic-text_encoder.int8.onnx" \
  "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4/text_encoder.int8.onnx" \
  30000000

download_model \
  "supertonic-vector_estimator.int8.onnx" \
  "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4/vector_estimator.int8.onnx" \
  70000000

download_model \
  "supertonic-vocoder.int8.onnx" \
  "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4/vocoder.int8.onnx" \
  20000000

download_model \
  "supertonic-tts.json" \
  "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4/tts.json" \
  1000

download_model \
  "supertonic-unicode_indexer.bin" \
  "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4/unicode_indexer.bin" \
  100000

download_model \
  "supertonic-voice.bin" \
  "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4/voice.bin" \
  100000

mkdir -p app/libs
SHERPA_AAR="app/libs/sherpa-onnx-2.0.4.aar"
if [[ ! -s "$SHERPA_AAR" ]]; then
  curl --location --fail --retry 5 --retry-all-errors \
    --connect-timeout 30 \
    --output "$SHERPA_AAR" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
fi
test "$(stat -c%s "$SHERPA_AAR")" -gt 50000000
sha256sum "$SHERPA_AAR"

download_model \
  "indim-intent-model.onnx" \
  "https://huggingface.co/CobuildX-AI/cbx-indim-intent-classifier-32M/resolve/main/onnx/model.onnx" \
  100000000

download_model \
  "indim-tokenizer.json" \
  "https://huggingface.co/CobuildX-AI/cbx-indim-intent-classifier-32M/resolve/main/tokenizer.json" \
  1000000

download_model \
  "indim-cbx_config.json" \
  "https://huggingface.co/CobuildX-AI/cbx-indim-intent-classifier-32M/resolve/main/cbx_config.json" \
  1000

download_model \
  "indim-config.json" \
  "https://huggingface.co/CobuildX-AI/cbx-indim-intent-classifier-32M/resolve/main/config.json" \
  1000
