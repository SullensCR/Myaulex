#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
project_dir="$PWD"
captures=$(realpath -m -- "${1:-target/glow-squid-probe}")
mkdir -p target/glow-squid-probe "$captures"
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/glow-squid-probe scripts/GlfwProbeContext.java scripts/GlowSquidProbe.java
cd target/glow-squid-probe
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$project_dir/target/natives" \
    -Dlog4j.configurationFile="$project_dir/src/main/resources/log4j2.xml" \
    -cp "$project_dir/target/glow-squid-probe:$project_dir/target/classes:$project_dir/target/lib/*" myau.render.ui.GlowSquidProbe "$captures"
