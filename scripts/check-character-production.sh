#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/java-env.sh
captures=$(realpath -m -- "${1:-target/character-production}")
mkdir -p target/character-production-classes "$captures"
"$client_javac" --release 21 -cp 'target/classes:target/lib/*' -d target/character-production-classes \
    scripts/GlfwProbeContext.java scripts/CharacterProductionProbe.java
pack_args=()
[[ $# -lt 2 ]] || pack_args=("$2")
exec "$client_java" -Xmx1g -Dmyau.projectDir="$PWD" -Dmyau.window.backend="${MYAULEX_WINDOW_BACKEND:-auto}" \
    -Djava.awt.headless=true -Dorg.lwjgl.librarypath="$PWD/target/natives" \
    -cp "$PWD/target/character-production-classes:$PWD/target/classes:$PWD/target/lib/*" CharacterProductionProbe "$captures" "${pack_args[@]}"
