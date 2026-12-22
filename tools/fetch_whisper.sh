#!/bin/sh
# Fetches whisper.cpp at the exact commit the core app was built and tested with (v16 offline Whisper).
# Only src/whisper.cpp + include/ are compiled; they are linked against llama.cpp's ggml (tools/fetch_llama.sh).
# Usage: tools/fetch_whisper.sh   (creates third_party/whisper.cpp; the Gradle build reads it from there)
set -e
COMMIT=c331e9ca30b539cb5104150cabd654b6d6cd011c
DIR="$(cd "$(dirname "$0")/.." && pwd)/third_party/whisper.cpp"
if [ ! -d "$DIR/.git" ]; then
  mkdir -p "$(dirname "$DIR")"
  git clone https://github.com/ggml-org/whisper.cpp "$DIR"
fi
cd "$DIR"
git fetch --depth 1 origin "$COMMIT" 2>/dev/null || git fetch origin
git checkout --detach "$COMMIT"
echo "whisper.cpp at $(git rev-parse HEAD)"
