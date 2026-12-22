#!/bin/sh
# Fetches llama.cpp at the exact commit the core app was built and tested with (stage 3 offline LLM).
# Usage: tools/fetch_llama.sh   (creates third_party/llama.cpp; the Gradle build reads it from there)
set -e
COMMIT=196ccf48fc73ff16df8fed486071afba1ff71031
DIR="$(cd "$(dirname "$0")/.." && pwd)/third_party/llama.cpp"
if [ ! -d "$DIR/.git" ]; then
  mkdir -p "$(dirname "$DIR")"
  git clone https://github.com/ggml-org/llama.cpp "$DIR"
fi
cd "$DIR"
git fetch --depth 1 origin "$COMMIT" 2>/dev/null || git fetch origin
git checkout --detach "$COMMIT"
echo "llama.cpp at $(git rev-parse HEAD)"
