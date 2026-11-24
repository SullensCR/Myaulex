# 04. Item models and presentation

[Implementation order](../client-settings-review.md)

Item Model controls apply to the local first-person view. Two independent
toggles extend Swing Speed to the local third-person model and remote player
entities respectively.

| Setting | Definition |
| --- | --- |
| Item Use Animation | Sword block + swing preset; default is the existing 1.7 transform; additional choices are not specified |
| Item Use Speed | Cosmetic speed control; default 1.0. A speed factor with larger values playing faster is an engineering recommendation |
| Swing Animation / Swing Speed | Ordinary swing preset and its cosmetic speed, independent of use animation |
| Apply Swing Speed to Third Person | Use the Swing Speed value for the local player's rendered third-person swing |
| Apply Swing Speed to Other Players | Use the Swing Speed value when rendering remote player swings, independently of the local third-person toggle |
| Eat Animation | Eating + swing preset; does not shorten consumption |
| Model Scale | Uniform visual scale; neutral 1.0 |
| Model Rotation X / Y / Z | Additive offsets in degrees; each defaults to 0° |

Use Adjust's held-item animations as the source. The local checkout is
`/home/dragon/Repositories/openadjust` at inspected revision `a633f3b`.

- `src/main/java/com/adjustclient/module/impl/render/SwordAnimation.java` lists
  the sword presets. `ItemAnimationsModule.java` in the same directory contains
  the supporting model and blocking transforms.
- `src/mc/java/net/minecraft/client/renderer/ItemRenderer.java` contains the
  sword preset dispatch and the normal swing and eat/drink render paths.
  Use these as references for the corresponding Myaulex controls. Adjust has a
  named sword preset list. Ordinary swing and eating use render paths rather
  than equivalent lists of named presets.

Keep Myaulex's existing 1.7 Item Use Animation default. Import the pertinent
animation behavior and keep the settings in Client. Starting both extension
toggles off is an engineering recommendation.

The toggles extend only the playback speed. Keep swing presets, item use
animations, scale and offsets in the local first-person renderer. Use rendered
swing progress so attack cadence, network events and vanilla entity swing
timers retain their gameplay semantics.

## Camera, visible rotations and overlays

No Hurt Tilt suppresses only the local damage-camera tilt, not hurt state, hit
feedback, death effects, or unrelated camera motion. **Recommended default:** off.

`Rotations` replaces `Hide Rotations` with inverted polarity and preserves the
current value on migration. Render the local player's whole body as if the
server-facing rotations came from normal mouse movement, not just head angles.
This whole-body behavior is part of the original requirement. `Allow Modules on
Overlays` keeps its existing meaning and default; it must not synthesize clicks
into a menu or bypass focus-loss cleanup.

## Theming

Theming includes Glyph Replacements, Sound Effects, Sound Pack and Reduce
Motion. Sound Pack is a selector with one option, **Default**, using the
existing UI sounds. Retain the selector for future additions. A one-option
mode already exists in Phase.

Use [Minecraft Glyph Database](https://github.com/TheWilley/Minecraft-Glyph-Database#generator)
as the source for modern Minecraft glyph mappings and extraction. Its generator
reads the matching Minecraft version JAR supplied locally. Use the generated
mapping with its source assets. Twemoji remains a separate chat shortcode
feature. Preserve outgoing and copied chat text. Unsupported glyphs and
shortcodes retain the normal text fallback.

Move UI Volume to Minecraft Settings > Sounds >
Client Effects, retaining its stored value and avoiding double volume application.
Reduce Motion has Full/Off behavior: false uses full UI motion; true disables
UI motion. **Recommended migration:** FULL -> false, REDUCED/OFF -> true. This
merges the two previous reduced/off preferences. Apply consistently across menus,
server list, ClickGUI, boot screen and renderer lab.

## Acceptance

Check the first-person transforms and compare Adjust presets against their
reference paths. Verify independent local third-person and remote swing speeds,
normal gameplay timing, glyph fallback, Default sounds, Client Effects volume
and Full/Off motion behavior.
