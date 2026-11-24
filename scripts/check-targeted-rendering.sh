#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
if [[ $# -lt 1 ]]; then
    echo "Usage: $0 <pre-patch.jar> [output-directory]" >&2
    exit 1
fi
baseline=$(realpath -- "$1")
output=$(realpath -m -- "${2:-target/targeted-rendering}")
project_dir="$PWD"
mkdir -p target/targeted-rendering-probe "$output"
"$client_javac" --release 21 -proc:none -cp 'target/classes:target/lib/*' \
    -d target/targeted-rendering-probe scripts/GlfwProbeContext.java scripts/TargetedRenderingProbe.java
options=(-Xmx1g -Djava.awt.headless=true
    -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}"
    -Dorg.lwjgl.librarypath="$project_dir/target/natives"
    -Dlog4j.configurationFile="$project_dir/src/main/resources/log4j2.xml")
cd -- "$output"
"$client_java" "${options[@]}" -cp "$project_dir/target/targeted-rendering-probe:$baseline:$project_dir/target/lib/*" \
    TargetedRenderingProbe "$output/baseline"
"$client_java" "${options[@]}" -cp "$project_dir/target/targeted-rendering-probe:$project_dir/target/classes:$project_dir/target/lib/*" \
    TargetedRenderingProbe "$output/candidate"
"$client_java" "${options[@]}" -cp "$project_dir/target/targeted-rendering-probe:$project_dir/target/classes:$project_dir/target/lib/*" \
    TargetedRenderingProbe --compare "$output/baseline" "$output/candidate"
