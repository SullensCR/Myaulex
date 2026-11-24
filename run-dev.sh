#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
source scripts/java-env.sh
[[ -d target/lib && -d target/natives ]] || { echo "Run ./build.sh first." >&2; exit 1; }
model_preview=false
for arg in "$@"; do [[ "$arg" == "--model-preview" ]] && model_preview=true; done
if [[ "$model_preview" != true ]]; then
    [[ -f .assets/indexes/1.8.json ]] || { echo "Missing development assets; see README.md." >&2; exit 1; }
fi

heap_mb() {
    local value=${1,,} amount unit
    [[ $value =~ ^([1-9][0-9]{0,4})(m|g)$ ]] || return 1
    amount=${BASH_REMATCH[1]}; unit=${BASH_REMATCH[2]}
    (( 10#$amount > 0 )) || return 1
    if [[ $unit == g ]]; then echo $((10#$amount * 1024)); else echo $((10#$amount)); fi
}

initial_heap=${MYAULEX_INITIAL_HEAP:-512m}
max_heap=${MYAULEX_MAX_HEAP:-2g}
initial_mb=$(heap_mb "$initial_heap") || { echo "Invalid MYAULEX_INITIAL_HEAP (use e.g. 512m or 1g)." >&2; exit 2; }
max_mb=$(heap_mb "$max_heap") || { echo "Invalid MYAULEX_MAX_HEAP (use e.g. 2g or 4096m)." >&2; exit 2; }
(( initial_mb >= 128 && max_mb <= 16384 && initial_mb <= max_mb )) || {
    echo "Heap must be 128m..16g and initial heap must not exceed maximum heap." >&2; exit 2;
}

classpath='target/classes:target/lib/*'
profiler_jar="$PWD/.tools/async-profiler/async-profiler.jar"
profiler_library="$PWD/.tools/async-profiler/native/lib/libasyncProfiler.so"
profiler_options=()
if [[ -f $profiler_jar && -f $profiler_library ]]; then
    classpath="$classpath:$profiler_jar"
    profiler_options+=("-Done.profiler.libraryPath=$profiler_library")
fi

exec "$client_java" "-Xms$initial_heap" "-Xmx$max_heap" -XX:+UseG1GC \
    -Dmyau.projectDir="$PWD" -Djava.library.path="$PWD/target/natives" "${profiler_options[@]}" \
    -cp "$classpath" myau.bootstrap.DevLauncher "$@"
