#!/usr/bin/env bash
# Bundle the Stockfish source tree corresponding to the downloaded ARM64 build
# artifact into the Android package assets.
set -euo pipefail

if [[ $# -ne 2 ]]; then
    echo "usage: $0 <artifact-dir> <output-assets-dir>" >&2
    exit 1
fi

src=$1
dst=$2

if [[ ! -d "$src/src" || ! -f "$src/src/Makefile" || ! -f "$src/Copying.txt" ]]; then
    echo "error: '$src' is not a complete Stockfish source tree" >&2
    exit 1
fi

mkdir -p "$dst"

# Keep the placeholder README from the wrapper repository.
placeholder=
if [ -f "$dst/README.md" ]; then
    placeholder="$dst.placeholder"
    cp "$dst/README.md" "$placeholder"
fi
find "$dst" -mindepth 1 ! -name README.md -exec rm -rf {} +

cp -a "$src"/. "$dst"/
rm -f "$dst/stockfish-android-arm64-universal"
rm -rf "$dst/.git" "$dst/.output"

if [ -n "$placeholder" ]; then
    mv -f "$placeholder" "$dst/README.md"
fi

if [[ ! -f "$dst/Copying.txt" || ! -f "$dst/src/Makefile" || ! -d "$dst/src" ]]; then
    echo "error: bundled source tree is incomplete" >&2
    exit 1
fi
