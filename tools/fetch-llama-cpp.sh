#!/bin/bash
# v1.5.7: llama.cpp (MIT) kaynağını sabit etikette indirir (git'e girmez; voice-cache/ içine).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TAG="${LLAMA_TAG:-b12904}"
DST="$ROOT/voice-cache/llama.cpp"
mkdir -p "$ROOT/voice-cache"
if [ -f "$DST/CMakeLists.txt" ] && [ "$(git -C "$DST" describe --tags 2>/dev/null || true)" = "$TAG" ]; then echo "var: $DST ($TAG)"; exit 0; fi
rm -rf "$DST"
git clone -q --depth 1 --branch "$TAG" https://github.com/ggml-org/llama.cpp.git "$DST"
echo "llama.cpp $TAG → $DST"
