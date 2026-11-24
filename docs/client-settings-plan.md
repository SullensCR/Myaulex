# Client settings proposal

See the [ordered implementation documents](client-settings-review.md) for the
implementation rules and verification for each phase.

Reuse and rework the existing Client subcategory cards and settings pages.
Each category below becomes a subcategory in the listed order, using the current
navigation, Back control, search, scrolling and setting controls. Module-specific
overrides remain under each module's More menu.

## Interactions

- Unlock interactions [Boolean]

> When on, Scaffold does not limit manual interactions while it is enabled:
> clicks, hits, attack and use go through instead of being cancelled by the
> module. When off, Scaffold limits manual interactions again.
>
> If a module is taking control of rotations, interactions should still be sent.
>
> Example: `Aura` is attacking its target, but the user interacts with a `CHEST` block, that interaction should still happen even if `Aura` is using rotations elsewhere
>
> Rotationless keeps the winning aim. Snap quickly interpolates the aim
> linearly to the action target. Tick sets the aim directly on the action tick
> without intermediate rotation steps. These modes cover direct input and
> module actions.

- Item Use Animations [Boolean]

> Performs animations when using an item like a consumable, sword while blocking or using a bow but only done client side. (Currently as a patch, but must be changed to a setting here)

- Send Animations [Boolean]

> Modifies the earlier `Item Use Animations` setting to actually send the animations as well so its not only client side however it does NOT allow interactions.

- Allow multi actions [Boolean]

> Allows concurrent actions across interaction types while other actions are
> already in progress. Ordinary action validation and the effective Raycast
> setting still apply.
> Example: While eating if the user attempts to break a block it will actually perform the `START_DIGGING` action to break the block, and such while also keep eating.

- Multi Module Actions [True]

> When enabled, modules will perform their actions regardless of other modules that take control of the shared systems being enabled.
> 
> Example: `Aura` will attack normally when `Scaffold` is also enabled, but the last module to be enabled will take priority over areas of the client which cannot function multiple at once, on this example, if `Scaffold` was enabled after `Aura`, `Scaffold` will take control of rotations as it was enabled last.

**These settings govern all modules on all configurations unless manually overriden in the "More" module settings of every module**

Each applicable setting under **More** inherits the live Client value until the
module sets its own override. Resolve dependencies using that module's effective
values. An action requested by a module uses its overrides even when the player
triggers it with a key. Direct player actions and global presentation settings
use Client values. See [override coverage](client-settings/01-foundation.md#inheritance-and-overrides)
for examples.

## Item Model

Use the held-item animations from the local Adjust checkout at
`/home/dragon/Repositories/openadjust`. The
[presentation phase](client-settings/04-presentation.md) identifies the relevant
source paths. Myaulex keeps its 1.7 sword animation default.

- Item Use Animation [Variable]

> Lists animations to replace the animation played while blocking + swinging a sword, default = 1.7 (1.7's animation is present in the client as a patch)

- Item use speed [Variable]

> Modifies the item use animation speed, default = 1.0

- Swing Animation [Variable]

> Modifies the swing animation (different from the item use animation)

- Swing Speed [Variable]

> Modifies the swing speed (different from the item use animation)

- Apply Swing Speed to Third Person [Boolean]

> Applies the same swing speed to the local player's third-person animation.

- Apply Swing Speed to Other Players [Boolean]

> Applies the same swing speed to remote player entities independently of the
> local third-person toggle. The remaining Item Model controls are local and
> first-person only. All swing speed controls affect rendering.

- Eat Animation [Variable]

> Modifies the eating animation played while eating + swinging

- Model Scale [Variable]

> Modifies how big the hand item model is, default = 1.0

- Model Rotation [Variables]

> Modifies the rotation of the hand item model with additive X, Y, Z offsets in degrees, all default = 0°.

## Discord Rich Presence

- Enabled [Boolean]

> Enables the feature to connect with Discord on the Host's machine

- Show Myaulex Advertisement [Boolean]

> Includes a button on the Rich Presence that will redirect to https://myaulex.sullens.cloud

- Include currently playing server [Boolean]

> Includes "Playing on {server-ip}"

- Show server icon [Boolean]

> Replaces Myaulex's icon on the Rich Presence with the Favicon of the server
>
> Keep the default Myaulex icon hosted directly in the Discord application's
> assets. Upload server favicon PNGs through Uguu's multipart endpoint
> `https://uguu.se/upload` (`files[]`; [API documentation](https://uguu.se/api))
> and use the returned image URL. Cache uploads by image content, refresh before
> Uguu's [three-hour expiry](https://uguu.se/faq), and fall back to the default
> icon while a favicon is missing, uploading, expired or unavailable.

## Targeting

- Players [Boolean]

> Target Player entities

- Entities [Variables]

> Target entities on the list (Whitelist)

- Entity list [Variables]

> Open **Entity Targets** with search, a selected count, checkboxes, and a
> **Conditions** button on each selected type. Save commits the draft and Cancel
> discards it.

- Entity specific conditions [Variables]

> **Conditions** opens a dialog for that entity type with checkboxes and a text
> field for the name condition. Save returns the edits to the Entity Targets
> draft and Cancel discards them. All enabled conditions for the type must pass.

##### Conditions

- Includes string [Variable]

> Allows to set a text to be compared to the name of an entity

- Check names outside of an entity

> Aplies the name condition to other entities inside the entity such as Armor Stands

- Has attacked you [Boolean]

> When the player takes damage, use the attacker's identity if the event
> provides it. Otherwise use an entity whose aim intersects the player model.
> Ignore the event when no entity matches.

## Filtering

- Ignore Teammates [Boolean, Variables]

> Players considered as teammates won't be considered by any module (Except Visual modules when `Show teammates in visuals` = true)

> Teammate modes:
> Vanilla Team
> Name matches color
> Same color in armor (leather armor, at least one piece of armor matches HEX color)
>
> Enable multiple teammate checks at once. A player counts as a teammate if
> any enabled check matches.

- Allow teammates in visuals [Boolean]

> Modules under `Visuals` will target teammates

- Attack through teammates (Disabled if Raycast = true) [Boolean]

> Ignores teammates when performing attacks to entities, attacks go through teammates

- Interact through teammates (Disabled if Raycast = true) [Boolean]

> Ignores teammates when interacting with blocks or other entities, interactions go through teammates

- NPC Detection [Boolean]

> If true, player entities with one or more conditions will be blacklisted from all module targets (eg. Aura will not attack)

- Tablist detection [Boolean]

> Player entity not present in the tab list

- Motion detection [Boolean]

> Player entity has not had any kind of motion. (eg. Walking, Sprinting or Jumping)

- Spawned close to player [Boolean]

> Player entity has spawned in a radius of 3 blocks of the player

## Miscellaneous

- Entity health detection [Variables]

> Modifies how modules read player health
> 
> Modes:
> 
> Entity Metadata
> 
> > Regular health detection from entity data
> 
> Tablist Objectives
> 
> > Reads entity health from the tab list
> 
> Below name tag
> 
> > Reads entity health as a number in the target's below name tag
> 
> Predict
> 
> > Start each tracked target at the local player's maximum HP when tracking begins.
> > Add 4 points to a separate absorption pool after continuously observing the
> > target holding a golden apple for its vanilla use duration (32 ticks in 1.8.9).
> > A new qualifying hold can grant absorption again. The hold duration is a
> > proxy for consumption.
> >
> > Count the local player's attacks using the server-facing rotation for each
> > attack. Subtract estimated vanilla damage only when a fresh target hurt-time
> > event supports the hit, spending absorption first. Ignore healing and damage
> > from other players. Hurt time indicates that the target was hurt, but does
> > not identify the attacker. Predict uses its own estimate on servers that
> > spoof reported health.

- No Hurt Tilt [Boolean]

> Prevents the camera from tilting on damage

- No Jump Delay [Boolean]

> Removes Vanilla's delay between jumps to 0. (Currently as a module)

- No Click Delay [Boolean]

> Removes Vanilla's click per second limitation. (Currently as a module)

- No Use Delay [Boolean]

> Removes Vanilla's delay between item uses such as using consumables or throwables (not block placements)

- No Break Delay [Boolean]

> Removes Vanilla's delay between block breaks. Minecraft 1.8.9 has a separate block-hit delay; this does not remove block hardness or make blocks break instantly.

- Rotations [Boolean]

> Replaces `Hide Rotations`
> 
> Allows server-side rotations to be rendered by the client, rotations should also affect the player body model as if the rotations were performed by the client with a real mouse, not just the head rotation.

- Allow modules on overlays [Boolean]

> Allow modules to perform their actions over screens or containers, already implemented under the same name.

## Theming

- Glyph Replacements
  -- Use Modern Minecraft Glyphs
  > Replaces Unicode characters with modern Minecraft glyphs using the
  > [Minecraft Glyph Database](https://github.com/TheWilley/Minecraft-Glyph-Database).

  -- Use Twemoji Emojis
  > Replaces `:emoji:` text in chat with the equivalents on Twemoji

- Sound Effects [Boolean]
  -- Sound Pack [Variable]

> Sound Pack has a single option, **Default**, using the existing UI sounds.
> Keep the selector for future sound packs.

> `UI Volume` should be placed under Minecraft Settings > Sounds > Client Effects

- Reduce Motion [Boolean]

> Replaces `Motion mode` with `Full` and `Off` as a single toggle

## Legacy removals

Remove Chat Split Cooldown and the custom chat-splitting feature. Remove Unsafe
Module Override and the unsafe-module concept. See
[migration and cleanup](client-settings/06-migration-and-cleanup.md).
