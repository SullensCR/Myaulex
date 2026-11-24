#!/usr/bin/env bash
# Render every baked clip through the hidden model preview and build a
# front-facing phase sheet per clip for visual review.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
project_dir="$PWD"
out="$PWD/target/clip-review"
mkdir -p "$out"
for clip in "$@"; do
    dir="$out/$clip"
    rm -rf "$dir"; mkdir -p "$dir"
    "$client_java" -Dmyau.projectDir="$project_dir" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" \
        -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$project_dir/target/natives" \
        -Dlog4j.configurationFile="$project_dir/src/main/resources/log4j2.xml" \
        -cp "$project_dir/target/classes:$project_dir/target/lib/*" myau.bootstrap.DevLauncher \
        --model-preview --walk-check "$dir" --clip "$clip" --width 320 --height 420 >/dev/null
    montage "$dir"/cycle-{0,2,4,6,8,10,12,14}-0.png -tile 8x1 -geometry +2+2 -background black "$out/$clip-sheet.png"
    echo "rendered $clip"
done
