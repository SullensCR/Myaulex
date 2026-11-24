# Working on the client

## Change workflow

1. Confirm the current branch and inspect `git status`. Preserve unrelated staged and
   unstaged work; never use wholesale reset or restore to make a change easier.
2. Read the responsible source and its tests before editing. Search for all callers,
   persistence keys, direct Minecraft hooks and ownership interactions.
3. Make the smallest coherent change at the responsible layer. Avoid unrelated
   formatting, broad renames and speculative abstractions.
4. Update source-linked documentation when changing a contract. Do not document an
   intended feature as though it were already wired.
5. Run focused tests, inspect failures, then run the full build and runtime check when
   the change affects integration or shared code.
6. Review the final diff and status. Generated output, credentials, logs, local game
   data and downloaded tools must not enter the commit.

## Build and validation

Run commands from the repository root with Java 21 selected through `JAVA_HOME` or
`PATH`:

```sh
./build.sh
./check-runtime.sh
# Clean generated output first when required:
./build.sh clean
# Focused test after the native bridge has been built:
./mvnw -B -Dmaven.repo.local="$PWD/.maven-cache" -Dtest=TestClass test
```

`build.sh` builds the Linux x86_64 FreeType/HarfBuzz bridge before Maven packaging.
Direct `mvn clean package` is not equivalent because it omits that generation step.
The build needs a C compiler, `pkg-config`, and FreeType/HarfBuzz development headers.
It runs JUnit tests and produces the jar, `target/lib/` and `target/natives/`.

Serialize builds and probes: they share `target/`. Read `target/surefire-reports/` for
actual results rather than inferring success from a command that started. Do not claim
live gameplay, server compatibility, visual acceptance or performance from unit tests
or hidden GLFW probes.

## Choosing tests

- Module changes: add or update focused lifecycle, settings and ownership tests;
  include contention and disable/session cleanup where shared claims are involved.
- Config changes: test round trips, absent values, explicit false/zero/empty values,
  unknown fields and malformed input preservation.
- Rotation changes: test strict priority, equal-priority stability, preemption,
  movement-yaw ownership, camera restoration and stale-session rejection.
- Account changes: inject fake APIs, inline/controllable executors and memory token
  stores. Never call a real keyring or login endpoint from a test.
- Argentum changes: run relevant `src/test/java/myau/argentum` tests, then the matching
  `scripts/check-*.sh` graphics checks after a successful build.
- Minecraft hook changes: include the corresponding integration test and runtime
  linkage check; use a live launch only as a separate explicit validation action.

`run-dev.sh` opens an offline development session using `.assets/` and `.run/`.
`MYAULEX_GAME_DIR` isolates game data. `MYAULEX_WINDOW_BACKEND` accepts `auto`,
`wayland` or `x11`. Custom models remain disabled unless explicitly requested.

## Tools and repository hygiene

- Keep reusable source generators and probes in `scripts/` or `tools/`; keep their
  generated reports in `target/` or ignored development storage.
- `.tools/` may contain Blender and async-profiler. Neither is a normal build
  dependency. Do not commit downloaded distributions.
- Preserve source and prepared assets, including disabled character work. Asset
  preparation is deliberate and not part of repository cleanup.
- Keep licenses and provenance with third-party resources. `third-party/NOTICE.md`
  is the attribution entry point.
- Logs, Python bytecode, crash dumps, IDE state, `.secrets/`, `.run/` captures and
  `.maven-cache/` are disposable/local and ignored. Do not delete `.run/` wholesale;
  it can contain worlds and preparation inputs alongside disposable captures.
- Do not commit, push or rewrite history during routine implementation unless the
  user explicitly requests that release operation.

When uncertain about a behavior, inspect the current call path and tests. Do not copy
V1, upstream or old migration code without reconciling it with V2 ownership,
threading and persistence contracts.