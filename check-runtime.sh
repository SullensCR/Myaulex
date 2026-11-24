#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
source scripts/java-env.sh
project_dir="$PWD"
mkdir -p target/runtime-check
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/runtime-check scripts/MyaulexRuntimeProbe.java
cd target/runtime-check
exec "$client_java" -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$project_dir/target/natives" \
    -Dmyau.text.native.path="$project_dir/target/classes/assets/myau/renderer/font/native/linux-x86_64/libmyau_text.so" \
    -Dlog4j.configurationFile="$project_dir/src/main/resources/log4j2.xml" \
    -cp "$project_dir/target/runtime-check:$project_dir/target/classes:$project_dir/target/lib/*" MyaulexRuntimeProbe
