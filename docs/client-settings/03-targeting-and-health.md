# 03. Targeting, filtering and health

[Implementation order](../client-settings-review.md)

Keep a Players toggle plus an Entities toggle, entity-type whitelist and per-type
conditions. **Recommended defaults:** Players on, Entities off with an empty list.
Persist stable entity type identifiers, not display names or menu indexes.

Resolve shared eligibility once, then let each module apply its own capabilities,
required range, FOV and action checks. Preserve module-specific controls unless
an explicit shared-setting replacement takes them over. A visual module asks for visual eligibility so the
teammate exception can work. Selecting an entity type does not make every module
capable of targeting it. Define the applicable types per retained module; do not
accidentally limit the shared selector to living entities if retained consumers
need other types. A module's presence or absence in examples does not determine
its survival. Block placement/mining does not become entity targeting.

All enabled conditions on a selected type must pass (AND). A Zombie with both a
name condition and Has Attacked You must satisfy both. A type with no enabled
conditions passes this stage. Formatting-insensitive and case-insensitive
matching and the handling of empty name text are implementation recommendations.

Follow the supplied two-dialog mockup in the existing Client style:

- **Entity Targets** has search, a selected count, a scrollable list, checkboxes,
  and a **Conditions** button on each selected row. Search only filters the list
  on screen. Save applies the selection and condition edits together. Cancel
  discards the draft.
- **Entity Conditions – Zombie** illustrates the per-type dialog. Use the
  actual condition labels on checkbox rows and put the text field with Includes
  String. The associated-name option extends that check. Save returns changes
  to the outer draft. Cancel returns to Entity Targets with the previous draft
  intact. When opened from More, the outer save stages edits for More's Apply.

"Check names outside of an entity" should mean a label associated with that
entity, including an armor stand. A nearby unrelated stand must not qualify it.
The association rule and maximum search bounds are not specified. Cache
associations per update rather than rescanning the world for every module/frame.

**Has Attacked You** records an entity after the local player takes damage in
the current world session. Use the attacker's identity when the event provides
one. When identity is unavailable, infer a match from nearby entities whose
aim intersects the local player model at the damage event. Ignore the event
when none match. This fallback can identify an entity that merely happened
to be aiming at the player. If multiple entities qualify, the implementation
needs a deterministic attribution rule.

## Filtering

Ignore Teammates has the three named modes from the design. Vanilla Team uses
scoreboard team membership; name color uses
matching a meaningful formatted-name color; armor as at least one matching dyed
leather piece. Default/undyed armor and missing colors should not match everybody.
The current armor logic is broader than this and needs replacement.

The three checks can be enabled independently. Any matching enabled check
identifies a teammate (OR). With none enabled, this feature adds no teammate
matches. For example, matching dyed armor is sufficient when Armor and Vanilla
Team are enabled even if the players are on different scoreboard teams.

The teammate visual exception does not permit attacks. Through options skip
teammate entity hitboxes only; they must not ignore blocks or extend reach.
Module actions use the resolved policy. Physical-input coverage is not separately
specified by the design.

NPC Detection rejects player entities when any enabled check matches, as requested.
Replace the existing SERVER/MOTION/NONE selector with the three independent checks:
missing from tablist, no observed motion, and spawned within three blocks.
Define a spawn grace period for tablist/motion, movement threshold, and when the
close-spawn flag expires. Stationary real players and close-spawning players can
match these rules; expose them as heuristics. Observe movement across entity life,
not just the current tick. Reset records on unload, entity replacement and reconnect.

Friends and explicit player target lists already affect eligibility. Preserve
these separate features; their omission from the shared-settings proposal does
not remove them. Define their precedence relative to the new filters without
implicitly replacing them with the entity-type whitelist, which selects types
rather than named player exceptions.

## Health sources and Predict

Use one shared health-reading path for module ranking and visual display, without
overwriting entity metadata. Track source/availability internally. Missing
objective data is not zero health. In Predict mode, spoofed health metadata must
not re-enter through target validity checks such as getHealth() or health-based
isEntityAlive(); use applicable death/removal/session lifecycle evidence. An
estimated zero alone is not proof that the server has killed the entity.

| Health mode | Required behavior |
| --- | --- |
| Entity Metadata | Use the entity health value available to this client; not a guarantee that a remote server reveals accurate health |
| Tablist Objectives | Read the player's score in display slot 0; a tab objective may represent something other than health |
| Below Name Tag | Read a numeric player score from display slot 2; distinguish this from arbitrary armor-stand text |
| Predict | Initialize from the local player's max HP, track absorption separately and subtract estimated vanilla damage from matched local hits |

Predict is intended for servers with unreliable reported health, including
the Polar setup described by Sullens. The target's reported health never seeds,
corrects or replaces the estimate.

1. Seed the target's estimated base HP from the local player's current maximum
   HP when tracking begins. Reset the estimate and observations for a new
   target life or world session.
2. Grant four points in a separate absorption pool after continuously observing
   the target hold a golden apple for its vanilla use duration. Use the item's
   duration (32 ticks in 1.8.9). Switching away or losing observation before the
   threshold restarts the count. A new continuous hold after the previous hold
   ends can grant absorption again. A single uninterrupted hold qualifies once.
   Holding for that duration is a proxy for consumption.
3. Associate a local attack with its target and the server-facing yaw and pitch
   in effect for the outgoing action, using the order in which rotation and
   attack updates are sent. Include an action-specific rotation when one
   precedes the attack. Use those angles for the attack's aim assessment. The
   camera may point elsewhere. Apply the effective Raycast policy separately.
4. Deduct vanilla-estimated damage only when a fresh hurt event from the server
   updates that target's hurt time and matches a pending local attack. Consume
   each match once. Ticks spent in an existing hurt animation do not count as
   fresh hits. Discard an expired or ambiguous match. Use observable combat
   inputs such as weapon, enchantments, armor and effects in the damage
   calculation. Spend estimated absorption before base HP.
5. Ignore healing and damage from other players. A hurt event establishes that
   the target was hurt and carries no attacker identity. A simultaneous hit can
   still be misattributed, so the result remains an estimate. A server hit
   without a fresh hurt event also leaves the estimate unchanged.

**Engineering recommendation:** each qualifying hold refreshes the remaining
absorption pool to four points, with a four-point cap. The grant leaves base
HP unchanged. Show the sum of the pools where effective health is needed.

For Tablist/Below Name Tag modes, falling back to metadata when a score is
missing is an optional recommendation, not specified behavior. It may be wrong
on the same spoofing servers. Predict has no metadata fallback. Reading an
objective must not create a new score entry. Non-player source applicability and
missing-score presentation are implementation parameters.

## Acceptance

Verify nested Save/Cancel, independent filters, AND/OR matching, damage with an
identified attacker, aim-based fallback and no-match rejection. For Predict,
check max-HP initialization, continuous hold and regrant, no repeated grant
during the same hold, one deduction per matched hurt event, camera versus
server-facing aim, resets and missing health sources.
