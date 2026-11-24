#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
mkdir -p target/instanced-geometry-probe
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/instanced-geometry-probe scripts/GlfwProbeContext.java scripts/InstancedGeometryProbe.java
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" -Dlog4j.configurationFile="$PWD/src/main/resources/log4j2.xml" -cp 'target/instanced-geometry-probe:target/classes:target/lib/*' InstancedGeometryProbe
