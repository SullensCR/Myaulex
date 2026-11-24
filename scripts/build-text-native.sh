#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

output_root="${1:-target/classes}"
case "$(uname -s):$(uname -m)" in
  Linux:x86_64|Linux:amd64) platform=linux-x86_64 ;;
  *) echo "Native text bridge currently supports Linux x86_64 only." >&2; exit 1 ;;
esac

if ! command -v cc >/dev/null || ! command -v pkg-config >/dev/null || ! pkg-config --exists freetype2 harfbuzz; then
  echo "Building native text support requires cc, pkg-config, FreeType, and HarfBuzz development files." >&2
  exit 1
fi

out="$output_root/assets/myau/renderer/font/native/$platform"
mkdir -p -- "$out"
read -r -a cflags <<<"$(pkg-config --cflags freetype2 harfbuzz)"
read -r -a libs <<<"$(pkg-config --libs freetype2 harfbuzz)"
cc -std=c11 -O2 -fPIC -shared "${cflags[@]}" native/textbridge.c -o "$out/libmyau_text.so" "${libs[@]}" -lm
echo "Built $out/libmyau_text.so against host FreeType $(pkg-config --modversion freetype2) and HarfBuzz $(pkg-config --modversion harfbuzz)."
