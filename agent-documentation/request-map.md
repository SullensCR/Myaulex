# Request map

Use this table to choose a starting point, not as a substitute for reading current
source. Paths are relative to the V2 repository. Open the relevant guide, trace the
callers and hooks, then select tests for the behavior being changed. Test examples
are starting points, not a promise that they cover the entire request.

| Request | Start in source | Context and validation |
| --- | --- | --- |
| Add a module, change a module's modes or settings | `src/main/java/myau/module/modules/`, `myau/Myau.java` (`initializeServices`), `myau/module/ModuleCatalog.java` | [Module pattern](module-pattern.md), [Scope map](scope-map.md), `docs/modules.md`; look for the module's integration test in `src/test/java/myau/` |
| Aim, rotations, movement correction or placement | `myau/management/RotationManager.java`, `RotationState.java`, `MovementManager.java`, `PlacementManager.java`; relevant module and `net/minecraft/client/entity/EntityPlayerSP.java` | [Rotations](rotations.md), [Scope map](scope-map.md); `PlayerUpdateLifecycleTest`, `SharedOwnershipTest`, relevant module integration test |
| Attacks, clicks, input or hotbar actions | `myau/management/CombatActionManager.java`, `ClickActionManager.java`, `InputManager.java`, `SprintManager.java`, `HotbarManager.java` | [Overview](00-overview.md), [Consistency](consistency.md); `CombatFoundationIntegrationTest`, `ClickActionIntegrationTest`, `FrameInputIntegrationTest`, `SharedOwnershipTest` |
| Client policies, module overrides or saved profiles | `myau/config/ClientSettings.java`, `SharedSetting.java`, `SettingOverrides.java`, `Config.java`; `myau/property/` | [Overview: persistence](00-overview.md#persistence), [Consistency](consistency.md); `ClientSettingsFoundationTest`, `ConfigurationRecoveryTest` |
| ClickGUI, module options or search pickers | `myau/render/clickgui/ClickGuiScreen.java`, `ClickGuiState.java`, `ModuleOptionsState.java`; `myau/render/ui/` | [Overview](00-overview.md); tests in `src/test/java/myau/render/clickgui/` and `src/test/java/myau/render/ui/` |
| Main menu or server list | `myau/render/menu/`, `myau/render/serverlist/` | [Overview](00-overview.md); `MenuScreenIntegrationTest`, `ServerListPersistenceTest`, tests under `src/test/java/myau/render/` |
| Packets, delay, blink or protocol compatibility | `myau/network/PacketPipeline.java`, `PacketQueue.java`, `ViaMCP.java`; `myau/management/BlinkManager.java`, `DelayManager.java`, `LagManager.java` | [Overview](00-overview.md), [Scope map](scope-map.md); `PacketPipelineTest`, `BacktrackPacketTimingTest` |
| Myaulex login or Minecraft accounts | `myau/account/`, `myau/accounts/`, `myau/render/accounts/` | `docs/accounts.md`; `AccountPersistenceTest`, tests in `src/test/java/myau/account/` and `accounts/` |
| Terrain, entities, fonts or block-entity rendering | `myau/argentum/`, `net/minecraft/client/renderer/RenderGlobal.java`; `myau/render/font/` for native UI fonts | `docs/argentum.md`, [Agent guide](agent-guide.md); tests in `src/test/java/myau/argentum/` and relevant probes in `scripts/` |
| Commands | `myau/command/CommandManager.java`, `myau/command/` | [Overview](00-overview.md); trace the command registration and dispatch before changing behavior |
| Startup, shutdown, world changes or event flow | `myau/Myau.java`, `myau/event/`, `myau/events/`; relevant hooks in `net/minecraft/` | [Overview](00-overview.md); `MinecraftIntegrationTest`, `PlayerUpdateLifecycleTest` |
| Build, launch, runtime or assets | `build.sh`, `check-runtime.sh`, `run-dev.sh`, `src/main/resources/`, `Assets/` | `docs/development.md`, `docs/assets.md`, [Agent guide](agent-guide.md); do not treat an isolated probe as live-game validation |

Source paths beginning with `myau/` or `net/minecraft/` are under
`src/main/java/`. Unqualified test names are under `src/test/java/myau/`.
Several areas may apply to one request: for example, a placement module can need
rotation, movement, hotbar and packet ownership. Read all affected boundaries.
