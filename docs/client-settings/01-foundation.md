# 01. Shared settings and Client UI

[Implementation order](../client-settings-review.md)

Client becomes the common source of behavior for settings shared by modules.
Modules inherit those settings unless the user deliberately overrides them.
Changing Client affects inheriting modules immediately, across configurations.
It does not implicitly turn modules on, change keybinds, or select their modes.

V2 is the implementation target. Client is currently a built-in settings page,
not an ordinary toggleable module; keep that distinction.

Policy applicability never depends on a module's name or being named in an
example. An entity-targeting module resolves shared target eligibility; an
interaction-producing module resolves shared interaction policy; a module that
does neither does not acquire unrelated targeting/interaction options. The same
contracts apply when adding modules later. Examples do not determine module
survival or restrict policy applicability to named modules.

**Revised scope:** rework Client and the duplicated settings/runtime paths it
explicitly takes over. Preserve unrelated module-specific settings, modes and
features. A setting's absence from this shared-settings proposal is not grounds
to delete its module or functionality elsewhere in the client. Do not extend
this work to removing accounts, connections, renderer systems, commands or More
features such as locking/linking merely because they are not described here.

For an explicitly replaced setting, replace its old active runtime path as
well as its control; hiding a duplicate control alone leaves conflicting logic.
Preserve unrelated source/prepared assets and private user data.

Use Miscellaneous for the four delay controls, as in the selected project plan.
Color-scheme/font-size editors and configurable shadow/blur effects from the
attachment are not requirements. This does not require deleting the ordinary
fonts, shadows or rendering needed to draw the retained interface.

## Client subcategories

Client already presents subcategory cards that open settings pages. Reuse that
structure and its existing Back control, search, scrolling, input/focus handling
and setting-row components. Rework the current General/Motion/Sound grouping;
do not build a second settings screen or a different navigation system.

Use the proposal's categories in this exact order:

| Existing-style Client subcategory | Contents |
| --- | --- |
| Interactions | Unlock interactions, its modes, Item Use Animations, Send Animations, Allow Multi Actions, Multi Module Actions, shared Raycast and shared Movement correction |
| Item Model | First-person use/swing/eat animations, speeds, scale and X/Y/Z rotation, plus local third-person and remote player Swing Speed toggles |
| Discord Rich Presence | Enabled, advertisement, server sharing and server icon |
| Targeting | Players (with teammate checks, visual exception, through-teammate options and NPC detection/checks nested under it), entity whitelist/selector and per-entity conditions |
| Miscellaneous | Health source, No Hurt Tilt, four delay controls, visible Rotations and Allow Modules on Overlays |
| Theming | Glyph replacements, Sound Effects/Sound Pack and Reduce Motion |

Conditions and NPC checks are dependent groups within those pages, not extra
top-level subcategories. Teammate filters stay nested under Players on the
Targeting page. Delay controls belong to Miscellaneous, not a new Delay Remover
page. Move existing Motion/Sound controls into Theming as specified; UI Volume
moves to Minecraft's
Sounds > Client Effects. Per-module overrides stay in that module's More popup.

Extend the current section-to-page definitions in `ClickGuiState`; reuse the
existing scene and control layout. New selectors/condition editors should open
within the existing popup/input ownership pattern. Preserve the current visual
style and surrounding module-category navigation.

## Inheritance and overrides

Overrides are per setting, inside each relevant module's More popup.
**Recommended presentation:** each entry offers `Use Client settings` or
`Override`, with a local value when overridden. Show the effective value so inheritance is understandable.
Only list settings the module actually uses.

Example: Client targets players and zombies. Aura inherits both. An Aura override
can select players only. Changing Client's list later updates inheriting modules
without changing Aura's explicit override.

Rules:

1. Resolve the module override, otherwise the current Client value.
2. Apply dependency rules to those resolved values.
3. Check module capability, target validity, and action ownership before acting.

Never implement inheritance by copying Client values into every module. Never
combine the old global filter and local override as two independent vetoes;
that would prevent an override from actually overriding Client.

Client values live in `client.json`. Module overrides live with module settings
in `latest.json` and named profiles. Loading a profile changes its overrides but
does not replace Client values. Disabling an override resumes live inheritance.
More keeps its existing Apply/Cancel behavior, including nested picker changes.

| Context | Effective settings |
| --- | --- |
| Module chooses targets or reads target health | Use its effective Targeting and health-source settings. For example, one module can read Predict while another reads Below Name Tag for the same target. |
| Module requests an action | Use the requesting module's applicable interaction, Raycast, overlay and delay settings. An action requested by a module in response to a key still belongs to that module. If another module owns the winning rotation, use that rotation as the action context while retaining the requesting module's settings. |
| Player clicks, moves or jumps directly | Use Client values. The active rotation owner does not supply overrides for direct player input. |
| A delay hook runs for a module action | Carry the action's module identity to the hook. A module can override No Use Delay to off while direct player use still gets the Client-wide setting. Apply cooldown decisions at the affected action or physics hook so unrelated input does not inherit the override. A hook without a module-owned action uses Client values. |
| Client-wide presentation and services | Item Model and both Swing Speed rendering toggles, No Hurt Tilt, visible rotations, Discord and Theming use Client values. More exposes a setting when the module consumes it for its own behavior. |

Override scalar settings independently. An empty entity whitelist, false or zero
can be an explicit override. A module's overridden whitelist replaces the
inherited list, and its conditions resolve per entity type and condition. Types
outside that module's effective list have inactive conditions. If Client has
Raycast on and a module overrides it off, the through-teammate options resolve
using Raycast off for that module. A saved child stays inactive while an
effective parent is off and resumes when the parent is re-enabled.

Pass ownership through shared action hooks, including deferred execution. Apply
normal constraints such as valid targets, reach and resource ownership after
resolving settings. A delay override removes the specified vanilla cooldown
while the module's own action cadence still applies.

## Dependencies

These are different states. A hidden or unavailable setting can retain its saved
value while its behavior is inactive. Re-enabling its parent restores that value.
Commands and configuration loading must obey the same rules as the GUI.

Enabling a parent makes its children available without changing
their saved values. Disabling a parent makes dependent behavior inactive without
clearing its saved choices. A saved true child becomes effective again when its
dependencies are satisfied; an unset/false child is not automatically enabled.

| Setting | Available when | Effective rule |
| --- | --- | --- |
| Send Animations | Item Use Animations is on | Item Use Animations AND Send Animations |
| Allow Multi Actions | Effective Send Animations is on | Both ancestors AND Allow Multi Actions |
| Discord advertisement and server sharing | Rich Presence is on | Parent must remain on |
| Server icon | Rich Presence and server sharing are on | With all three settings on, start upload when a valid image exists and display it when the URL is ready |
| Entity selector and per-type conditions | Entities targeting is on | Only selected entity types participate |
| Associated-name options | A nonempty name condition exists | No unrelated nearby label may satisfy it |
| Teammate checks, visual exception and through options | Ignore Teammates is on | Visual exception applies only to visual selection |
| Attack / Interact Through Teammates | Ignore Teammates is on and relevant Raycast is off | Force effective value off when Raycast is on; retain saved preference |
| NPC checks | NPC Detection is on | Enabled checks combine with OR |
| Sound pack | Sound Effects is on | Muted while off; retain chosen pack |

When an active setting becomes unavailable, cancel its pending action and release
only its owned resources. GUI focus, pointer capture and open popups must also
stop editing controls that have disappeared. Dependency rules must be acyclic.

The [interactions phase](02-interactions.md) defines how effective Raycast and rotation ownership affect actions.

## Current implementation boundary

The foundation provides shared-value resolution, dependency handling, per-module
profile storage, the seven Client pages and transactional More overrides. Allow
Modules on Overlays is the first connected policy: direct input uses Client,
while module tick/frame handlers and queued actions use the requesting module.

Feature-specific shared policies connect during phases 2–5. Existing targeting,
filtering and motion controls remain active until their replacements are verified.
Empty pages identify the phase that supplies their controls. UI Volume is now
Minecraft Sounds > Client Effects, retaining its existing client.json key and default.

More edits boolean overrides and codec-validated numeric, text and mode-token
scalars. Enter or Tab commits a field into the nested draft; nested Save stages
that draft, and outer Apply commits it. Invalid values block Save, while Escape
first discards the active field edit. Entity dialogs remain in phase 3.

Typed dependency conditions cover parent-on, parent-off, choices and nonempty
text without clearing inactive saved values. Effective-policy or availability
changes release only the affected module's owned resources.

## Acceptance

Verify all seven existing-style pages and their navigation, saved child values
across parent changes, explicit false/zero/empty overrides, immediate inheritance,
module ownership through deferred actions, profile round-trips and Apply/Cancel.
Use isolated configurations. Final migration and cleanup are in [phase 6](06-migration-and-cleanup.md).
