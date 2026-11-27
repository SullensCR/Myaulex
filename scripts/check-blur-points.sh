#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
project_dir="$PWD"
mkdir -p target/renderer-probe
"$client_javac" -proc:none --release 21 -cp 'target/classes:target/lib/*' -d target/renderer-probe scripts/GlfwProbeContext.java scripts/BlurPointsProbe.java scripts/BlurBufferReuseProbe.java
"$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true \
    -Dorg.lwjgl.librarypath="$project_dir/target/natives" \
    -cp "$project_dir/target/renderer-probe:$project_dir/target/classes:$project_dir/target/lib/*" myau.BlurPointsProbe
"$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true \
    -Dorg.lwjgl.librarypath="$project_dir/target/natives" \
    -cp "$project_dir/target/renderer-probe:$project_dir/target/classes:$project_dir/target/lib/*" myau.render.ui.BlurBufferReuseProbe
