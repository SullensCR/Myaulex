# Consistency checklist

Apply these rules to new features and modifications. The nearest current source is
the style reference; do not introduce a parallel pattern merely because V1 or an
upstream project used one.

## Source and naming

- Keep client code in `src/main/java/myau`; direct game hooks stay in
  `src/main/java/net/minecraft`. Tests mirror packages under `src/test/java`.
- Put classes at the layer that owns their state: feature policy in modules,
  cross-module arbitration in managers, resource lifetime in renderers.
- Preserve module saved names, property/JSON keys, defaults, ranges and registration
  order unless an intentional migration changes them.
- Use Java 21 features already present nearby, but do not rewrite unrelated code just
  to modernize style. Reuse existing utilities and property/event types.

## Events and threading

- Handlers use `@EventTarget`, return `void` and accept one exact event subtype.
  Filter PRE/POST or SEND/RECEIVE explicitly.
- Disabled modules still receive events; gate with `isOperational()` and relevant
  gameplay/session checks.
- Mutate client/player/world state on the Minecraft client thread. Schedule background
  account/network results onto it.
- Do not retain old player, world, network, target or GPU references after teardown.
- Registration order and event priority affect arbitration; do not reorder them as
  cosmetic cleanup.

## Ownership and lifecycle

- Use `this` as a module's ownership identity and check every acquisition result.
- Never bypass a rejected rotation, movement, attack/use, input, hotbar, click or
  packet-queue claim with direct mutation.
- Release partial claims when a later prerequisite fails. Recheck claims after PRE
  arbitration and before dependent actions.
- Clean up on disable, lost eligibility, world replacement, disconnect and shutdown.
  Reset transient state without changing saved preferences.
- Preserve FIFO/completion behavior in timing queues. `BYPASS_EVENTS` is not an
  ownership/session bypass; replays must not re-enter queues.
- Restore only state still owned by the releasing module. Manual actions and newer
  owners take precedence over stale restoration.

## Settings and persistence

- Use existing property types and stable lowercase kebab-case keys for new ordinary
  settings. Keep legacy keys when compatibility requires them.
- Enforce dependent-value invariants in `verifyValue`; use visibility suppliers and
  `childOf` for UI behavior without changing stored keys.
- Register Client policies with `useClientSettings` before start, parents before
  children. Resolve values for the requesting module, not the current action winner.
- Absent overrides inherit; explicit false, zero and empty values are real overrides.
  Unavailable children retain saved choices.
- Preserve unknown JSON fields and independent file failure behavior. Never overwrite
  malformed configuration with defaults merely to continue startup.
- Keep credentials and access tokens out of ordinary config, logs, tests, docs and Git.

## Rotations and actions

- Choose visible `RotationManager` or silent `UpdateEvent` rotation deliberately; do
  not mix them to force an action through arbitration.
- Larger priority wins and equal priority retains the first owner. Recheck the winner
  after PRE because early acceptance is provisional.
- Movement yaw belongs only to the winning silent-rotation owner. Preemption must
  invalidate correction and dependent actions.
- Keep server-angle scopes inside existing `try/finally` camera restoration. After
  movement consumes yaw, only the winning owner's pitch refinement is allowed.
- Check `Myau.isCurrentPlayerUpdate(player)` before scoped gameplay actions.

## Rendering and assets

- Preserve single-owner terrain scheduling, immutable worker snapshots, generation
  invalidation and conservative fallback. Never draw Argentum and native geometry
  for the same object.
- Capture worker inputs on the client thread. Upload/discard GPU outputs exactly once
  and release partial atlas/resource pins on failure.
- Restore OpenGL driver state and Minecraft's cached state. Reload/world replacement
  must retire dependent resources.
- Keep packaged resources in `src/main/resources`; preserve source/prepared material
  in `Assets/` with provenance. Runtime code must not depend on `.run/`, `.assets/`
  or `.tools/`.
- Custom characters remain opt-in. Use ordinary Minecraft entities for Argentum
  acceptance unless the task specifically concerns custom characters.

## Validation and documentation

- Tests must prove behavior, contention, migration or cleanup, not restate code.
- Use fake providers, memory token stores and packet transport. Never invoke real
  credentials or login from tests.
- Run focused tests, then `./build.sh` and `./check-runtime.sh` for shared/integration
  changes. Run relevant graphics probes serially after a build.
- State validation limits. Hidden contexts do not prove gameplay, visual acceptance,
  server compatibility or FPS improvements.
- Update `docs/` and this handbook when durable contracts change. Do not add dated
  reports, historical pass counts or implementation diaries.
- Update the [request map](request-map.md) when entry points or ownership change, or
  when a new recurring task needs a starting point.

## Final review

Inspect `git diff`, `git status` and staged versus unstaged changes. Exclude logs,
crash dumps, bytecode, credentials, runtime captures, caches, downloaded tools and
`target/`. Keep unrelated user changes intact and report validation not run.
