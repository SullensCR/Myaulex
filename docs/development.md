# Development

## Build and tests

Use Java 21. ./build.sh generates the Linux x86_64 FreeType/HarfBuzz bridge,
runs JUnit and packages the client, runtime libraries and natives into target/.
It requires a C compiler, pkg-config and FreeType/HarfBuzz development libraries.
./build.sh clean removes generated output first. Use ./check-runtime.sh after
packaging to check native loading, logging and networking linkage headlessly.

For a focused Java test after building the bridge:

```sh
./mvnw -B -Dmaven.repo.local="$PWD/.maven-cache" -Dtest=TestClass test
```

Maven's local cache is .maven-cache/. Keep build/probe invocations serial because
they share target/. Read target/surefire-reports/ for actual test results.

## Graphics checks

scripts/check-*.sh are executable checks backed by Java probes in scripts/.
Run the checks relevant to the changed subsystem after a successful build.
Read the selected script for arguments and output location. Examples:

```sh
bash scripts/check-renderer.sh
bash scripts/check-clickgui.sh
bash scripts/check-search-picker.sh
bash scripts/check-blur-points.sh
bash scripts/check-accounts.sh
bash scripts/check-celeritas.sh
bash scripts/check-terrain-owner.sh
bash scripts/check-terrain-draw.sh
bash scripts/check-living-entities.sh
bash scripts/check-skull-terrain.sh
```

These use hidden contexts/generated fixtures. They do not prove live game behavior
or performance. Where supported, repeat with MYAULEX_WINDOW_BACKEND=wayland and
MYAULEX_WINDOW_BACKEND=x11; availability depends on the host session.

## Launch and packaging

./run-dev.sh launches an offline development game using .assets/ and .run/.
MYAULEX_GAME_DIR selects isolated game data. MYAULEX_WINDOW_BACKEND accepts auto,
wayland or x11. MYAULEX_INITIAL_HEAP and MYAULEX_MAX_HEAP accept sizes such as
512m and 2g, with a supported range of 128m to 16g.

After a build, python3 scripts/package-beta.py packages a Prism/MultiMC instance
under target/beta/. Inspect its output before distribution. Native font support
and bundled libraries still need validation on the recipient's platform.

## Performance diagnostics

Use .benchmark start 60 label in an explicitly launched session. Compare repeated
runs using scripts/compare-benchmarks.py --baseline <directories...> --candidate
<directories...>. Its self-check is python3 scripts/test_compare_benchmarks.py.
Keep world, camera route, packs, heap, graphics settings and warmup consistent.
Compare p95/p99 frame time and run-to-run spread alongside FPS. Timer-query
coverage can be incomplete; hidden graphics probes are not benchmark evidence.

scripts/setup-async-profiler.sh installs optional tooling under .tools/;
.profile start cpu 30 records a profile when that tooling is available. Do not
attach a second profiler to a process already recording. Keep captures private
until inspected. Neither profiler nor Blender is a normal build requirement.
