#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
mkdir -p target/ui-assets-probe
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/ui-assets-probe scripts/GlfwProbeContext.java scripts/UiAssetsProbe.java
exec "$client_java" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" -cp 'target/ui-assets-probe:target/classes:target/lib/*' myau.render.ui.UiAssetsProbe
