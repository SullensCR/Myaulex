#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

version=4.5
base="https://github.com/async-profiler/async-profiler/releases/download/v${version}"
target=.tools/async-profiler
mkdir -p "$target"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT

curl --fail --location --proto '=https' --tlsv1.2 "$base/async-profiler.jar" -o "$tmp/async-profiler.jar"
curl --fail --location --proto '=https' --tlsv1.2 "$base/async-profiler-${version}-linux-x64.tar.gz" -o "$tmp/async-profiler.tar.gz"
jar tf "$tmp/async-profiler.jar" | grep -q '^one/profiler/AsyncProfiler.class$' || { echo 'Official async-profiler API jar is invalid.' >&2; exit 1; }
tar -tzf "$tmp/async-profiler.tar.gz" > "$tmp/archive-files.txt"
grep -q '/bin/asprof$' "$tmp/archive-files.txt" || { echo 'Official async-profiler native archive is invalid.' >&2; exit 1; }
mkdir -p "$target/native"
tar -xzf "$tmp/async-profiler.tar.gz" -C "$target/native" --strip-components=1
install -m 0644 "$tmp/async-profiler.jar" "$target/async-profiler.jar"
echo "Installed official async-profiler ${version} under ${target}."
