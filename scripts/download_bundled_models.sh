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
