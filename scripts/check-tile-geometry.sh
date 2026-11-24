#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
mkdir -p target/tile-geometry-probe
junit=$(find .maven-cache/junit/junit -name 'junit-4*.jar' -print -quit)
"$client_javac" --release 21 -cp "target/test-classes:target/classes:target/lib/*:$junit" -d target/tile-geometry-probe scripts/GlfwProbeContext.java scripts/BakedAtlasProbe.java scripts/SignTextChecks.java scripts/TileGeometryProbe.java
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" -Dlog4j.configurationFile="$PWD/src/main/resources/log4j2.xml" -cp "target/tile-geometry-probe:target/test-classes:target/classes:target/lib/*:$junit" myau.argentum.render.blockentity.TileGeometryProbe
