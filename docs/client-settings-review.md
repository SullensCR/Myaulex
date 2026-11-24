# Client settings implementation order

The [original proposal](client-settings-plan.md) records the feature design.
The phase documents below include later clarifications and define the current
implementation scope for Myaulex V2. These are planning documents.

| Phase | Read for |
| --- | --- |
| [01. Shared settings and Client UI](client-settings/01-foundation.md) | Existing category pages, per-setting More overrides, dependencies and profile storage |
| [02. Interactions and delays](client-settings/02-interactions.md) | Rotationless/Snap/Tick, Multi Actions, Multi Module Actions, Raycast and delay hooks |
| [03. Targeting, filtering and health](client-settings/03-targeting-and-health.md) | Entity dialogs, teammate and NPC rules, attacker attribution and Predict |
| [04. Item models and presentation](client-settings/04-presentation.md) | Adjust animations, swing-speed scopes, camera and overlay settings, glyphs, sound and motion |
| [05. Discord Rich Presence](client-settings/05-discord.md) | Application assets, Uguu favicon lifecycle and desktop validation |
| [06. Migration, cleanup and final checks](client-settings/06-migration-and-cleanup.md) | Legacy settings, chat splitting and unsafe-module removal, regression coverage |

Implement the shared settings first and the action context before Predict.
Complete and test each replacement before retiring its old path. The phase
order is independent of the seven in-game category pages.

Preserve unrelated modules, features and user data. Core owners and build
instructions are in [Architecture](architecture.md) and [Development](development.md).
