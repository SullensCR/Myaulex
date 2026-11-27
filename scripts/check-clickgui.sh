#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
project_dir="$PWD"
captures=$(realpath -m -- "${1:-target/clickgui}")
mkdir -p target/renderer-probe "$captures"
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/renderer-probe scripts/GlfwProbeContext.java scripts/ClickGuiProbe.java
cd target/renderer-probe
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true \
    -Dorg.lwjgl.librarypath="$project_dir/target/natives" -Dlog4j.configurationFile="$project_dir/src/main/resources/log4j2.xml" \
    -cp "$project_dir/target/renderer-probe:$project_dir/target/classes:$project_dir/target/lib/*" myau.ClickGuiProbe "$captures" "${@:2}"
