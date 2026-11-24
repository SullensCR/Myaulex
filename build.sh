#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
source scripts/java-env.sh
export MAVEN_USER_HOME="$PWD/.maven-cache"
if [[ "${1:-}" == clean ]]; then
    shift
    ./mvnw -B -Dmaven.repo.local="$PWD/.maven-cache" clean
fi
# Only generated distribution files are replaced; old LWJGL natives must not survive a rebuild.
rm -rf -- target/lib target/natives target/dependency-maven-plugin-markers
scripts/build-text-native.sh target/classes
exec ./mvnw -B -Dmaven.repo.local="$PWD/.maven-cache" "$@" package
