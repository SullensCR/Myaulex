# 06. Migration, cleanup and final checks

[Implementation order](../client-settings-review.md)

Removal means deleting obsolete controls and their active runtime paths, not
merely hiding controls. Keep migration readers separate from live behavior.

| Existing item | Disposition |
| --- | --- |
| Target Players | Retain through shared resolved targeting |
| Target Mobs / Animals and overlapping per-module species controls | Replace with type whitelist and module overrides; define old category-to-type mapping |
| Teams toggle / ARMOR-TAB-NONE selector | Replace with Ignore Teammates and independent checks |
| Bot Filter SERVER/MOTION/NONE, including server-specific heuristics | Replace with specified NPC checks unless explicitly retained |
| NoHitDelay / NoJumpDelay modules | Migrate to delay controls, then remove registration, old runtime path and obsolete bind entries |
| Always-on legacy item-use patch | Put behind settings; preserve its source/reference evidence and relevant tests |
| Hide Rotations / Allow Modules on Overlays | Replace Hide Rotations with Rotations; retain overlay access as specified |
| UI motion / volume | Replace motion selector with Reduce Motion; move volume to Client Effects in Minecraft sound settings |
| Unsafe Module Override | Remove the setting and the unsafe-module concept, including flags, access gate, operational checks and callers. Preserve unrelated lifecycle and connection rules. |
| Chat Split Cooldown | Remove the setting and custom long-message splitting, queued sends, cooldown and related input limit. Restore the standard 1.8.9 chat path and keep unrelated commands and history. |
| Friends / named targets | Preserve the separate features and commands; define precedence with shared filters |
| Other module settings and client systems | Preserve unless an explicitly specified replacement requires a narrow change; the proposal is not a whole-client feature allowlist |

For explicitly replaced controls, map affected callers/game hooks, UI/config
keys, tests and shared dependencies. Update stale bindings or linked references
only for modules actually retired by these replacements. Preserve independent
module functionality and prevent old config entries from reactivating a retired
duplicate path.

Choose legacy behavior for non-equivalent settings before implementation.
Back up affected configuration files once before a
versioned, repeatable migration. Prefer keeping this settings-only migration
schema in the existing Config implementation rather than adding a framework.

For overlapping targeting settings, preserving old effective choices may require
explicit module overrides. Do not silently turn an old AND of global/local
filters into a broader target set. Build fixtures from the old behavior and
compare migrated effective values. New profiles can default to inheritance.

Preserve unknown JSON fields, malformed originals, private user data and
unrelated module/account/connection/renderer settings. Preserve unrelated binds.
Remove specifically
retired keys from active output after backup; retaining unknown fields does not
mean retaining their runtime functionality. Never migrate private live configs
as part of a test. Document restoring the matching pre-migration files and build.

## Acceptance

Find retired setting keys, commands, module registrations and gameplay hooks
and verify they have no active path. Check chat uses the standard send/length
behavior and existing modules still follow ordinary enablement and connection
rules. Test repeatable migrations with fixtures, including malformed and
unknown data. Run the Java 21 build and runtime check serially. Live gameplay,
rendering and Discord remain separate checks.

## Implemented migration

Before the first write that changes an older configuration, `latest.json`,
`client.json` and `keybinds.json` are copied once into
`config/Myaulex/backup-pre-v3/`. Restoring those files together with the
matching build returns the client to its pre-migration state. `latest.json`
records `config-version` 3.

- `unsafe-module-override`, the module unsafe flag and its access gate are gone.
- `chat-split-cooldown`, the send queue and long-message splitting are gone;
  chat uses the standard 100-character input and one packet per message.
- An enabled `NoHitDelay` / `NoJumpDelay` module becomes `No-click delay` /
  `No-jump delay`. The jump mapping is non-equivalent: an adjustable delay
  becomes the new zero-delay toggle.
- Retired module entries and their bindings are dropped; other unknown fields,
  malformed originals and unrelated settings are preserved.
