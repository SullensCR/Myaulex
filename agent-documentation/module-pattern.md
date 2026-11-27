# Module implementation pattern

## Before adding a module

Read the closest existing module's complete lifecycle, not just its main handler.
Decide which shared resources it needs and which modules can preempt it. Check whether
the behavior is actually a Client setting or shared manager responsibility.

Useful references:

- `visuals/Zoom.java`: self-contained renderer hook, easing state and session reset.
- `player/ChestStealer.java`: properties, Update PRE gating and property validation.
- `movement/Phase.java`: movement/rotation claims, post-arbitration checks and cleanup.
- `combat/Aura.java`: complex target, rotation, attack/use, hotbar and packet-buffer
  coordination. Do not use it as a template for a simple feature.

## Required integration steps

1. Create the class under `src/main/java/myau/module/modules/<category>/` and extend
   `Module`. Keep it `final` unless inheritance is intentional.
2. Call `super("SavedName", false)` with the stable persisted name and intended default.
   Existing names, defaults and registration order are compatibility contracts.
3. Add the exact saved name to `ModuleCatalog.CATEGORIES`. Package location alone does
   not supply category metadata.
4. Register the instance in `Myau.initializeServices`. Registration order is lifecycle
   and linked-map iteration order; choose it deliberately. A catalog entry alone does
   not register the class.
5. Declare settings as fields on the concrete module. `ModuleManager.register` finds
   `Property` fields through `getDeclaredFields`, assigns their owner and registers
   them with `PropertyManager`. Inherited or computed properties are not discovered.
6. Add `@EventTarget` methods only for required events. A handler returns `void` and
   accepts exactly one `Event` subtype. Dispatch uses the exact event class, not
   superclass subscriptions. Reflection runs at registration; invocation uses handles.
7. Add focused behavior and integration tests, including category/registration for a
   new module. Update `docs/modules.md` and the scope map when contracts change.

## Lifecycle rules

`enabled` is the saved preference. `operational` also requires manager startup and an
unsuspended connection. `onEnabled` and `onDisabled` are operational transitions.

- Listeners remain registered while disabled. Every handler must check
  `isOperational()` before doing module work.
- Check `event.getType()` for phased events. Most requests belong in `UpdateEvent.PRE`;
  resolved actions belong in `PlayerActionEvent`.
- Use `Myau.gameplayAllowed(this)` for gameplay affected by overlays/pause policy.
  Tick/frame dispatch can skip disallowed paused modules, but other events still need
  feature-level gates.
- Override `resetSession` to drop transient targets, timers, captures and cached
  player/world state. Call `super.resetSession()` and retain saved properties.
- Release partial claims when a later prerequisite fails. Do not wait for global
  cleanup to hide a failed acquisition.
- `verifyValue(name)` runs after a property edit. The base implementation restarts an
  operational module; override it to enforce invariants and call super when required.
- `getSuffix()` supplies display metadata only and must not mutate feature state.

## Properties and persistence

Use existing `BooleanProperty`, `IntProperty`, `FloatProperty`, `PercentProperty`,
`ModeProperty` and `EntityTargetsProperty` types. Property names are persistence and
command keys; use stable lowercase kebab-case for new ordinary settings. Preserve
legacy names when old data requires them. Display labels belong in `setDisplayName`.

Constructors supply bounds/modes and optional visibility or enabled suppliers. Use
`childOf(parent)` for UI hierarchy without replacing visibility rules. Validate
dependent values in `verifyValue`.

For Client policies, call `useClientSettings` in the constructor before module start,
parents before children. Resolve effective values through the requesting module, not
the current rotation owner. `SharedSetting` and `SettingOverrides` retain unavailable
child choices and distinguish absent inheritance from explicit false/zero/empty values.

## Shared actions

Use the module instance as owner and honor every acquisition result:

| Need | API |
| --- | --- |
| Visible camera rotation | `Myau.rotations().requestRotation` |
| Silent server-facing rotation | `UpdateEvent.requestRotation` in PRE |
| Movement correction for winning silent aim | `UpdateEvent.requestMovementYaw` |
| Local physics policy | `Myau.movement().claim`, then its policy methods |
| Hotbar/placement selection | `Myau.hotbar()` / `Myau.placements()` |
| Attack or item-use ownership | `Myau.combatActions()` |
| Frame click injection/suppression | `Myau.clicks()` |
| Synthetic key state | `Myau.inputs()` |
| Sprint input and state | `Myau.sprint()` |
| Outgoing/incoming timing | `Myau.packets()` queues |

Do not bypass a rejected claim with direct writes or packets. Ordinary cleanup goes
through `Myau.releaseOwner(this)` and module lifecycle, but features must also reset
their own transient fields.

## Test expectations

Prove disabled handlers do nothing, invalid sessions do not act, ownership conflicts
resolve correctly, edits retain invariants, and disable/session paths release claims.
Avoid tests that only restate implementation lines. Use in-memory packet transport and
fake providers; keep live server and visual acceptance separate.