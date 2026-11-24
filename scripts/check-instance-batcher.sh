#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
mkdir -p target/instance-batcher-probe
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/instance-batcher-probe scripts/GlfwProbeContext.java scripts/InstanceBatcherProbe.java
exec "$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" -cp 'target/instance-batcher-probe:target/classes:target/lib/*' myau.argentum.render.entity.instancing.InstanceBatcherProbe "$@"
