#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
project_dir="$PWD"
mkdir -p target/platform-probe
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/platform-probe scripts/WindowLifecycleProbe.java scripts/OpenALProbe.java
cd target/platform-probe
options=(-Djava.awt.headless=true -Dmyau.projectDir="$project_dir" -Dorg.lwjgl.librarypath="$project_dir/target/natives"
    -Dlog4j.configurationFile="$project_dir/src/main/resources/log4j2.xml"
    -cp "$project_dir/target/platform-probe:$project_dir/target/classes:$project_dir/target/lib/*")
"$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" "${options[@]}" WindowLifecycleProbe
"$client_java" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" -Dorg.lwjgl.opengl.maxVersion=intentionally-invalid \
    "${options[@]}" WindowLifecycleProbe context-failure
ALSOFT_DRIVERS=myau-unavailable-audio-driver "$client_java" "${options[@]}" OpenALProbe failure
ALSOFT_DRIVERS=null "$client_java" "${options[@]}" OpenALProbe "$@"
