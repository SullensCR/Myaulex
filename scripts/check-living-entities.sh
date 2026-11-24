#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
mkdir -p target/living-entity-probe
junit=$(find .maven-cache/junit/junit -name 'junit-4*.jar' -print -quit)
"$client_javac" --release 21 -cp "target/test-classes:target/classes:target/lib/*:$junit" -d target/living-entity-probe scripts/GlfwProbeContext.java scripts/TerrainDrawProbe.java scripts/TerrainOwnerProbe.java scripts/EntityCullingProbe.java scripts/LivingEntityProbe.java scripts/ItemEntityChecks.java scripts/TileEntityChecks.java scripts/ShadowEntityChecks.java scripts/NameTagCaptureChecks.java scripts/TextBatcherChecks.java scripts/FontRendererChecks.java scripts/NamedEntityChecks.java scripts/PreparationChecks.java
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" -Dlog4j.configurationFile="$PWD/src/main/resources/log4j2.xml" -cp "target/living-entity-probe:target/test-classes:target/classes:target/lib/*:$junit" myau.argentum.render.terrain.compile.pipeline.LivingEntityProbe
