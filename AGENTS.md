# Working on Myaulex V2

## Scope

V2 is the active standalone Minecraft 1.8.9 recode and migration, using Java 21,
Maven and LWJGL 3. Argentum is the new WIP rendering implementation. Its scope
includes Core, Extras and Cera; partial integration is not upstream parity.
V1 is deprecated Forge code and lives outside this workspace. V2 has its own Git
metadata and must build without V1 or Myaulex-Standalone.

V2's current files are the source of truth; do not restore V1 code or turn old
migration plans into requirements.

Read README.md, then the [agent handbook](agent-documentation/README.md). Use its
task index to find the architecture, lifecycle, rotation and scope contracts relevant
to the change. The [engineering docs index](docs/index.md) contains deeper subsystem
and validation guides. Inspect the current source before relying on any documentation;
source and tests are authoritative when they disagree with prose.

For a new module, follow [the module pattern](agent-documentation/module-pattern.md)
and [scope map](agent-documentation/scope-map.md). For camera, movement or interaction
work, also read [rotations](agent-documentation/rotations.md). Before finishing, run
the [consistency checklist](agent-documentation/consistency.md).

## Working rules

- Assume that Sullens (the user asking questions and requesting changes) does not
  knowledge on Java as well as knowledge on Minecraft Packet definitions, so attempt
  to explain in a different way.

- Preserve unrelated staged/unstaged changes. Do not reset, bulk restore, commit,
  push or rewrite history as part of routine implementation.

- Preserve all assets, source downloads, prepared models, fonts and sounds.

- Ask Sullens when product direction is unclear. Explain decisions in plain language.

- Reuse existing services and conventions. Keep changes at the responsible layer;
  avoid speculative systems and unrelated refactors.

- README.md is a human project description and quick start. Put engineering
  contracts in docs/ and agent workflow here. Do not append session reports,
  benchmark results, completed batches or dated implementation diaries.

- Keep generated output in target/, development data in .run/, and credentials
  outside version control. Do not clean .run/ wholesale: it contains worlds,
  source references and asset preparation inputs as well as disposable captures.

## Build and validation

Run commands from this directory. Use Java 21 via JAVA_HOME or PATH.

```sh
./build.sh
./check-runtime.sh
# When a clean build is needed:
./build.sh clean
# Focused JUnit tests after the native bridge has been built:
./mvnw -B -Dmaven.repo.local="$PWD/.maven-cache" -Dtest=TestClass test
```

build.sh generates the native font bridge and packages dependencies as well as
running tests. Direct Maven clean/package omits bridge generation. Linux x86_64
needs a C compiler, pkg-config, FreeType and HarfBuzz development libraries.
Serialize builds, runtime probes and graphics probes because they share target/.
Use task-relevant existing tests; do not add tests that merely duplicate code.

Tests must inject fake providers and in-memory token stores. Never invoke the
production keyring or real login from a test. MinecraftIntegrationTest uses the
Myau.initializeServices injection path rather than Myau.initialize.
Graphics probes use hidden GLFW contexts; they do not establish live gameplay,
physical input, visual acceptance, server compatibility or FPS improvements.
./run-dev.sh launches a game and is a separate, explicit validation action.

## Source conventions

Client code belongs in src/main/java/myau; direct game hooks are in
src/main/java/net/minecraft. There is no Forge/Mixin bootstrap. Shared module
actions use Myau's ownership services rather than competing field writes or
unattributed packets. Preserve saved names, settings and defaults across moves.
Shared Client policies use `myau/config/SharedSetting` and module `shared-overrides`;
resolve the requesting module's settings, not the winning rotation owner's.
Register additional consumed policies with `Module.useClientSettings`, with parents
before children and before the module starts. Use `SharedSetting.requiring` for typed
dependency conditions; retain saved values when unavailable. Effective-policy snapshots
invalidate only affected module owners. The base module's overlay policy governs its
tick/frame lifecycle.

Argentum work must preserve single-owner terrain scheduling, immutable worker
snapshots, generation invalidation, native/GPU resource lifetime and conservative
fallbacks. See [Argentum](docs/argentum.md) before changing renderer ownership.

Custom characters and their preparation tools/assets are preserved but disabled
by default. --custom-models and --model-preview explicitly opt in. Use ordinary
Minecraft entities for Argentum acceptance. Full builds may run existing isolated
character tests; do not treat those tests as a live character launch.
