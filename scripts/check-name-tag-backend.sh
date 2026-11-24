#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
mkdir -p target/name-tag-backend-probe
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/name-tag-backend-probe scripts/GlfwProbeContext.java scripts/NameTagBackendProbe.java
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" -Dlog4j.configurationFile="$PWD/src/main/resources/log4j2.xml" -cp 'target/name-tag-backend-probe:target/classes:target/lib/*' myau.argentum.render.entity.NameTagBackendProbe
