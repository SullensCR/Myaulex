#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
mkdir -p target/particle-group-probe
junit=$(find .maven-cache/junit/junit -name 'junit-4*.jar' -print -quit)
"$client_javac" --release 21 -cp "target/test-classes:target/classes:target/lib/*:$junit" -d target/particle-group-probe scripts/GlfwProbeContext.java scripts/TerrainDrawProbe.java scripts/ParticleGroupProbe.java
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" -cp "target/particle-group-probe:target/test-classes:target/classes:target/lib/*:$junit" myau.argentum.render.terrain.compile.pipeline.ParticleGroupProbe
