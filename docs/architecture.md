# Architecture

V2 is a standalone client. Bootstrap, game hooks, platform adapters and rendering
are owned here; there is no runtime dependency on V1 or Myaulex-Standalone.

| Area | Source owner |
| --- | --- |
| Development entry point | src/main/java/myau/bootstrap/DevLauncher.java |
| Production entry point | src/main/java/net/minecraft/client/main/Main.java |
| Client lifecycle and service access | src/main/java/myau/Myau.java |
| Modules, events and shared action ownership | myau/module, myau/event, myau/events, myau/management |
| Config, profiles, friends and targets | myau/config, myau/management |
| Packet integration and protocol translation | myau/network and net/minecraft/network/NetworkManager.java |
| Server status ping queue and cache | myau/network/server/ServerPingService.java |
| New WIP world renderer | myau/argentum and net/minecraft/client/renderer/RenderGlobal.java |
| UI, menus and font rendering | myau/render; native/ contains the native font bridge |
| Optional custom characters | myau/render/character and myau/render/model |
| Myaulex identity | myau/account |
| Minecraft identities and sessions | myau/accounts |
| Desktop, input and audio | myau/platform and the org/lwjgl platform adapters |

Paths without a prefix above are relative to src/main/java/. Tests mirror the
subsystems under src/test/java/. Standalone graphics probes live in scripts/.

## Server status pings

`ServerPingService` owns the boot-lifetime status queue and its in-memory cache.
Saved servers are enqueued at boot; opening the server browser shows cached
results immediately and enqueues a refresh without clearing them. Pings start on
a single worker thread, responses are pumped from the client tick, and the cache
is not persisted.

## Persistence

The selected game directory contains config/Myaulex/. latest.json stores module
state, keybinds.json stores binds, client.json stores shared settings, and
friends.json/targets.json store player lists. Named profiles have their own JSON
files; loading a profile must not replace unrelated binds/client settings.
Per-module Client policy overrides live in each module's `shared-overrides`
object in latest.json and named profiles. An absent key inherits the current
Client value; false, zero and empty values are explicit overrides. Shared policy
parents resolve before children using typed conditions without clearing saved
child choices. Changes to a consumed policy's effective value or availability
release only the affected module's owned resources. More validates scalar edits
through each policy's codec; nested Save stages overrides, and outer Apply commits
them. Minecraft Sounds > Client Effects edits the existing `ui-sound-volume` key
in client.json rather than a separate Minecraft sound category.

Preserve saved keys and unknown JSON fields. Writes use temporary-file replacement.
Malformed or unreadable configuration must be retained rather than overwritten
with defaults. Each file should fail independently. Back up and repair a damaged
file, or move it aside deliberately before restarting.

The development launcher uses .run/ for local game data. .assets/ contains the
Minecraft asset index and hashed objects. Neither is source code or safe to wipe
indiscriminately. Token stores and private session files are separate from ordinary
settings. See [Accounts](accounts.md).

## Shared search pickers

`UiSearchPicker<T>` owns immediate text filtering, cursor/scroll state, pointer versus
keyboard focus, and selection activation. Menus supply stable items, labels, icons,
a selection predicate, and a draft mutation callback. `UiSearchPickerScene` draws
all picker surfaces from the Figma references in `Assets/design-references/search-picker/`.
Space and Enter activate the current row; Up/Down keep it visible. Escape confirms
multi-selection if there are selections or edits (including clearing the final item),
and otherwise dismisses. Outside clicks follow the same closing rule.

Entity targets and their conditions use this picker. Entity rows use face UVs from
`EntityPickerTextures`, sampled directly from Minecraft's texture objects. Loaded
entities supply their renderer's current texture (including skin/variant); unloaded
types use their standard texture through the active resource manager. No copied
icon images or per-frame GPU readback is used. The gear on a selected entity,
right-click, or Right arrow opens that entity's condition draft. A name condition
opens a text field; Enter/Escape leaves the field, then Escape confirms the picker.
Module linking stages its selections on Escape, while the parent More dialog still
requires Apply. Client Overrides uses a single-choice settings picker, followed by
the existing value editor and Save/Apply transaction. The ClickGUI has no search bar.

The surface fill alpha is 35%; it does not fade the text or icons. `blurPoints`
converts Figma's 40-point effect radius to Gaussian sigma 20 in logical coordinates,
so GUI scaling preserves the intended strength. Filtered downsampling precedes dense
Gaussian taps; sampling the full-size image at widely spaced offsets creates repeated
bright bands and dots. Picker corners temporarily use
Figma's zero smoothing and restore the renderer's normal smoothing afterward.

## Scrolling and search backdrops

Scrollable menus share the ClickGUI's 120 ms spatial transition through `UiScroll`
(or the equivalent `UiMotion` track). Search pickers use pixel offsets, draw both
partial edge rows, and hit-test the displayed positions inside the list clip.
Minecraft's `GuiSlot` supplies the same behavior to standard menu lists. Dragging
and explicit page resets snap; Reduce motion completes pending scrolling immediately.
Creative inventory row replacement and map zoom remain their discrete inventory/zoom operations.

Chat history uses the same scroll transition. Drawing and message/link hit tests use
the presented fractional row position; incoming messages shift the scroll anchor so
an older message stays in place. Chat clipping includes the partial edge rows, and
closing/clearing chat resets both the displayed position and pending target.

Every search picker draws `UiDialog.Overlay.DIM` behind its own surface. Its enclosing
modal composition supplies the opening/closing fade, keeping the panel's 35% fill
independent from the full-screen dim layer.
