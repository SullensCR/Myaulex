# Module and subsystem scope map

`Myau.initializeServices` is the authoritative registration list. `ModuleCatalog`
provides category metadata, and packages organize source; neither alone activates a
module. This table describes current responsibilities, not promised V1 parity.

## Combat

| Module | Controlled scope and coordination |
| --- | --- |
| AimAssist | Target scoring and camera aim in Regular/Linear/Lock-on modes; Silent requests server rotation and optional movement yaw. Detects competing ownership in `PlayerActionEvent`. |
| AntiFireball | Finds fireballs, requests aim and claims attack ownership. Coordinates with digging/placing state and other rotation owners. |
| Aura | Target selection, attack/use timing, camera/silent rotations, autoblock, hotbar/input actions and packet buffers. Every mode retains ownership and session cleanup. |
| AutoClicker | Click generation/suppression through the shared click path rather than competing mouse writes. |
| Backtrack | Network timing through packet-delay infrastructure. Preserve queue order, session guards and cleanup. |
| Criticals | Attack-related critical behavior; coordinate with combat ownership instead of sending duplicate attacks. |
| Velocity | Velocity/knockback handling around incoming packets and player movement. Distinct from the per-update movement-policy claim. |

## Movement

| Module | Controlled scope and coordination |
| --- | --- |
| Flight | Flight physics through movement ownership and walking/update hooks; yields when it does not own movement. |
| KeepSprint | Sprint preservation around combat/action hooks; does not own the whole movement system. |
| NoSlow | Item-use slowdown and use/release packet cycles through shared use ownership and player-state tracking. |
| Phase | NCP phase physics, camera lock and correction. Requires movement and resolved rotation; releases partial claims when either is lost. |
| Speed | Speed policy and motion helpers. Reserves movement during PRE and coexists with Flight, Phase and Scaffold through ownership. |
| Sprint | Sprint key/state behavior using shared input/state paths where required. |

## Player and utilities

| Module | Controlled scope and coordination |
| --- | --- |
| AutoTool | Tool/slot selection through hotbar ownership. Manual selection wins; restoration applies only to state still owned. |
| ChestStealer | Chest filtering, pacing and shift-click actions; observes window clicks to pace subsequent actions. |
| InventoryManager | Inventory sorting/moving and hotbar interactions with container/session validity and ownership checks. |
| InventoryMove | Movement input on inventory screens through key identity and input claims. Focus/screen changes clear synthetic holds. |
| Scaffold | Block selection, support/aim search, rotation, placement, safe-walk/tower and correction. Placement may continue without movement ownership; movement extras may not. |
| Bridge Assist | Bridging assistance, sneak input and block/placement selection through shared claims. |
| FastPlace | Item-use/place timing within interaction policy; not a general ownership bypass. |

`ScaffoldSnapRotation`, `ScaffoldSnapMovement` and `ScaffoldSnapHeight` are
package-private Scaffold helpers, not separately registered modules. Preserve their
packet-phase, input-restoration and height-lock responsibilities.

## Visuals

| Module | Controlled scope and coordination |
| --- | --- |
| Zoom | Eased camera FOV and wheel consumption through `Myau.cameraFov` and `zoomScroll`. |
| Fullbright | Source implements gamma/night vision, but is not currently registered by `Myau.initializeServices`. A catalog entry alone does not activate it; verify intended status before changing that. |

NoHitDelay and NoJumpDelay are retired modules. Client interaction settings and
configuration migration replace their standalone registration.

## Shared managers: the real boundaries

| Service | Scope |
| --- | --- |
| `RotationManager` | Visible camera deltas and frame/tick application |
| `UpdateEvent` + `RotationState` | Silent server rotation arbitration and movement yaw |
| `MovementManager` | One physics owner per update: safe-walk, sprint blocking, phase/flight and walking Y offset |
| `CombatActionManager` | Exclusive attack and item-use claims |
| `HotbarManager` / `PlacementManager` | Owned slot selection, placement state and manual-selection precedence |
| `InputManager` | Synthetic key state by `KeyBinding` identity |
| `ClickActionManager` | Frame clicks and physical-click suppression |
| `PacketPipeline` | Network binding, player-state tracking and blink/lag/delay queues |
| `InteractionManager` | Effective per-module Client interaction policies and temporary interaction aim |
| `TargetManager` | Shared target eligibility and module-specific target policy |
| `HealthManager` | Shared health reads without rewriting entity metadata |
| `PropertyManager` / `ClientSettings` | Module properties, Client policies and per-module overrides |
| `BindManager` / `ModuleManager` | Keybinds, registration order, linked toggles and connection suspension |

Owning rotation does not imply owning attack, movement, hotbar, input or packet timing.
Acquire each required claim and release partial claims on failure.

## Rendering scope

`myau.render` owns ClickGUI, menus, native UI text, server list and optional custom
characters. `myau.argentum` owns wired WIP terrain/entity/block-entity/font paths;
`RenderGlobal` selects terrain ownership and fallback. `myau.platform` owns desktop,
input/audio and LWJGL adaptation. Keep gameplay policy out of renderers and renderer
resource lifetime out of gameplay modules.

For persistence/accounts, read `docs/architecture.md` and `docs/accounts.md`. For
renderer ownership and validation, read `docs/argentum.md`.