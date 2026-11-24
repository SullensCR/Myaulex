#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
mkdir -p target/baked-atlas-probe
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/baked-atlas-probe scripts/GlfwProbeContext.java scripts/BakedAtlasProbe.java scripts/SignTextChecks.java
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" -Dlog4j.configurationFile="$PWD/src/main/resources/log4j2.xml" -cp 'target/baked-atlas-probe:target/classes:target/lib/*' myau.argentum.render.blockentity.BakedAtlasProbe
