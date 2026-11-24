# Client overview

## Runtime shape

V2 is a standalone Minecraft 1.8.9 client using Java 21, Maven and LWJGL 3. It has
no Forge or Mixin bootstrap and does not depend on V1 or Myaulex-Standalone. The
production entry point is `net.minecraft.client.main.Main`; development launches
through `myau.bootstrap.DevLauncher` and `run-dev.sh`.

`myau.Myau` is the integration boundary. `Minecraft` calls `Myau.initialize` during
startup and `Myau.shutdown` during teardown. Initialization constructs services,
registers event listeners and modules, loads configuration, then marks the client
ready and starts modules. Tests use the package-visible `initializeServices`
overloads to inject schedulers, APIs and in-memory token stores instead of production
network and keyring services.

Gameplay mutations and lifecycle transitions belong on the Minecraft client thread.
Account/network work runs off that thread and publishes results through the supplied
scheduler. Do not retain player, world or network-session objects across a world
replacement or reconnect.

## Package boundaries

| Area | Owner |
| --- | --- |
| Lifecycle and shared service access | `src/main/java/myau/Myau.java` |
| Module lifecycle, registration and categories | `myau/module` |
| Event dispatch and event payloads | `myau/event`, `myau/events` |
| Rotation, movement, input, hotbar, combat and targeting ownership | `myau/management` |
| Module and Client settings, profiles and persistence | `myau/config`, `myau/property` |
| Commands | `myau/command` |
| Packet pipeline, player-state tracking and ViaMCP | `myau/network` |
| Myaulex account identity | `myau/account` |
| Minecraft accounts and session selection | `myau/accounts` |
| Desktop, audio and LWJGL adapters | `myau/platform` |
| ClickGUI, menus, native typography and custom characters | `myau/render` |
| WIP terrain/entity/font renderer | `myau/argentum` |
| Direct Minecraft integration hooks | `src/main/java/net/minecraft` |

Do not make a low-level Minecraft hook depend on an individual module when a shared
service can own the behavior. Conversely, keep module-specific policy in the module
rather than growing `Myau` into a collection of feature flags.

## Player update sequence

The hooks in `EntityPlayerSP` and `Myau` establish one scoped update:

1. `beginPlayerUpdate` resets per-update movement policy and dispatches `UpdateEvent`
   with `EventType.PRE`. Modules request silent rotations, movement yaw and resource
   ownership here.
2. `RotationState.begin` resolves the winning server-facing angles.
3. `PlayerActionEvent` runs with those angles applied, before ordinary input/physics.
   Combat, placement and other actions that depend on resolved aim belong here.
4. `beforeWalk` applies the resolved angles and dispatches `PlayerUpdateEvent` before
   movement packet generation. This is not a second rotation-arbitration phase.
5. Vanilla movement and packet generation run. `afterWalk` restores camera state.
6. `endPlayerUpdate` captures render head rotation, dispatches `UpdateEvent.POST`, and
   clears the scope in `finally` paths.

Use `Myau.isCurrentPlayerUpdate(player)` before scoped actions. A successful PRE
request is provisional: another listener can preempt it. Recheck ownership after
arbitration. See [Rotations](rotations.md).

`EntityRenderer` calls `Myau.frame(partialTicks)` for camera interpolation and
`FrameEvent`. `Minecraft` drives tick events, world changes, network attach/detach and
shutdown. World changes call `resetSession`, which releases claims without changing
saved enabled states or settings.

## Ownership and cleanup

Modules use their own instance as the owner for rotations, movement, hotbar,
placement, input, clicks, combat actions and packet queues. `Myau.releaseOwner`
releases only that identity across those services. `Module.stop`, disable transitions
and session resets invoke cleanup, but feature code must still handle partial claims
and lost prerequisites explicitly.

A module's `enabled` preference is not the same as `operational`: operational also
requires manager startup and an unsuspended connection. Gate behavior with
`isOperational()` and, where gameplay policy matters, `Myau.gameplayAllowed(this)`.
Do not use `onDisabled` as a substitute for per-event validity checks.

## Persistence

The game directory's `config/Myaulex/` contains `latest.json`, `keybinds.json`,
`client.json`, `friends.json`, `targets.json`, named profiles and account metadata.
Module `shared-overrides` hold per-module Client policy values. Preserve saved names,
keys, unknown JSON fields and false/zero/empty overrides. Corrupt files must not be
silently replaced with defaults; each file fails independently and writes use
temporary-file replacement.

Minecraft refresh tokens and Myaulex tokens are not ordinary configuration. Access
tokens remain in memory; production refresh tokens use the OS keyring. Tests must use
fake providers and memory stores. Read `docs/accounts.md` before changing this area.

## Rendering and resources

Argentum is integrated through `RenderGlobal` and owns only the paths actually wired
in current source. Terrain has one owner, workers consume immutable captures, stale
generations are rejected, and unsupported paths fall back without double drawing.
`myau.render` remains responsible for native UI typography, menus and optional custom
characters. Do not infer full Core/Extras/Cera parity from class presence. See
`docs/argentum.md`.

Packaged runtime resources belong in `src/main/resources`. `Assets/` preserves design
and preparation inputs. `.assets/`, `.run/`, `.tools/`, `target/` and `.maven-cache/`
are local data, not source. Custom characters are opt-in with `--custom-models` or
`--model-preview`.