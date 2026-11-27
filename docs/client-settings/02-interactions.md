# 02. Interactions and delays

[Implementation order](../client-settings-review.md)

Item Use Animations controls extra swings while already using an item. It is
separate from the Item Model animation preset. Turning it off must not disable
ordinary eating, bow draw, sword blocking, or normal attack swings.
Extra swings follow actual attack clicks, including module-generated clicks.
Holding attack and use together must not generate repeated swings by itself.
Concurrent mining, when Allow Multi Actions is enabled, retains its normal swings.

Optimized Block-hits queues a physical attack made during item use and performs
it on the next valid unblocked tick, including avoiding the extra release-tick
delay. The queued attack clears the stale missed-click cooldown so that it is
not delayed after item use ends. It is unavailable and has no effect while Item
use animations is enabled. It remains visible but disabled in Client settings,
and its saved choice is retained so it becomes active again if Item use
animations is turned off.

Allow outside of block faces is a child of Item use animations and defaults on,
preserving unrestricted extra swings. When disabled, the camera's crosshair
must hit a non-air block with a valid face and hit point within the controller's
current block interaction reach, measured from the camera's eyes. An entity,
miss, empty block, invalid face or out-of-range hit does not qualify. This gate
also applies to Send Animations and Allow Multi Actions, so those children
cannot bypass it. Their saved choices are unchanged when a hit is ineligible.
Ordinary item use and swings outside item use are unaffected, as is the Item
Model animation preset. The gate itself neither mines nor interacts with a block.

| Effective mode from the three toggles | Local extra swing | Animation packet | Additional attack / dig / use action |
| --- | --- | --- | --- |
| Item Use Animations off | No | No | No |
| Animations on, Send Animations off | Yes | No | No |
| Send Animations on, Multi Actions off | Yes | Yes | No |
| All three on | Yes | Yes | Allow concurrent attack, mining, placement and other interactions |

With Allow Multi Actions enabled, an action already in progress does not block a
new action. Apply this to manual input and module-owned actions. For example,
starting to mine while eating sends the dig action and keeps the local eat
action running. Sword blocking, drinking and bow draw also allow concurrent
actions. Keep each action's ordinary target, reach and session checks plus
its effective Raycast setting. The server can independently reject an action
or end its existing item use.

Unlock interactions governs manual interactions while Scaffold is enabled.
When on, clicks, hits and attack/use go through instead of being cancelled,
and Scaffold does not hold attack/use claims. Scaffold still selects and holds
a block slot, restoring the previous or deferred selection when released.
When off, Scaffold limits manual interactions as before.

Unlock interactions also governs rotation conflicts for
manual interactions and module-originated actions. Aura/Scaffold illustrate
the rule; they do not define special-case consumers. Relevant modules inherit
both the toggle and its selected mode, with per-setting overrides in More.

Multi Module Actions defaults on. The last-enabled eligible
module keeps priority over conflicting persistent rotations; other modules
still attempt their actions using the winning aim rather than being blocked
solely because they lost rotation ownership. Do not automatically alternate
aim between modules. Retain target/session/range checks, resolved Raycast and
action attribution. Attempting a packet does not guarantee server acceptance.

Unlock interactions supplies the explicit handling of a competing
action, including in that multi-module case:

| Mode | Rotation behavior |
| --- | --- |
| Rotationless | Keep the winning aim while attempting the action. |
| Snap | Move the aim quickly toward the action target using linear yaw/pitch interpolation, then perform the action. |
| Tick | Set the aim directly to the target on the action tick and perform the action with no intermediate rotation steps. |

Snap and Tick temporarily apply the action's aim. The last-enabled winner
keeps persistent ownership and resumes after the action. Rotationless is the
recommended default. Exact Snap duration, visible camera presentation,
restore scheduling and precedence when the rotation toggle is off are
implementation parameters.

For manual input the requested hit comes from the camera's interaction point.
For a module action it comes from that module's intended target/block/face.
The precise action coverage of each mode is an implementation parameter; a
module action must not be routed to an unrelated camera target.

Snap/Tick need packet-order contracts: look before the dependent interaction,
then restore the persistent rotation state. Two packets in one client tick are
still ordered packets, not a promise of processing in one server tick.
Last-enabled priority needs a stable tie-break for profile load, linked
activation and restarts. Extend the shared arbitration/action services to
preserve ownership and packet-state cleanup. Actions that require a particular
held item still need the correct slot when they run. This resource rule is
separate from the Allow Multi Actions concurrency rule.

## Raycast

Raycast is a shared Client setting inherited by relevant
modules, with per-setting overrides under More. It requires the action's aim to
intersect its intended target. Evaluate it against the actual orientation used
for that action after rotation policy resolves, not the losing module's desired
orientation. Resolve teammate-through dependencies from the same effective
per-module Raycast value. Wall visibility and entity hit testing are different
checks; do not reuse Aura's Through Walls option as a substitute for Raycast.

Raycast is an action eligibility check, not ownership of rotations. With Multi
Module Actions enabled, losing rotation ownership alone does not stop an action;
effective Raycast may still reject it if the winning aim does not hit its target.
Turning Raycast off does not expand reach or bypass unrelated validity checks.
Its fresh-install default and exact hit/occlusion rules are implementation
parameters not supplied by the design.

## Movement correction

Movement correction is a shared Client setting inherited by Aura, AntiFireball
and Scaffold, with a per-module override under More. Default on. When on, the
physics frame uses the yaw the module sent to the server and the pressed keys
are remapped to that yaw, so holding forward still moves away from the camera.
When off, physics stays on the camera yaw and the packet carries only the aim.
Scaffold's Snap rotation and Aura's Lock view already compute physics from the
packet yaw; the setting then only governs key remapping. A module that restores
the camera at disable time must not leave its last silent frame in place.

The retired per-module move-fix mode migrates per module: NONE becomes off and
SILENT or STRICT becomes on, because both corrected the movement frame.

## Delay controls

All four controls are booleans. **Recommended fresh-install defaults:** off.

| Setting | Contract | Existing behavior / migration issue |
| --- | --- | --- |
| No Jump Delay | Set local player's jump cooldown to zero; retain normal jump eligibility | NoJumpDelay currently uses a configurable reduced delay, not true zero |
| No Click Delay | Remove the vanilla missed-click lockout | NoHitDelay already supplies this hook; this is not a general server CPS limit |
| No Use Delay | Remove repeat-use input delay for eligible non-block items | Must distinguish use, block placement and block/entity interaction despite their shared timer; must not shorten eating or bow draw duration |
| No Break Delay | Remove the controller's delay between block breaks | V2's PlayerControllerMP has `blockHitDelay = 5`; this does not remove block hardness or make every block break instantly |

Retire the standalone NoHitDelay and NoJumpDelay modules after migration. Preserve
their old state for rollback. The adjustable jump delay cannot map exactly to a
boolean. Preserving an enabled state under the new zero-delay toggle changes
that old reduced-delay behavior; migration must record this non-equivalence.

FastPlace's non-block path currently overlaps No Use Delay. Resolve that overlap
through the new setting while preserving FastPlace's separate block-placement
behavior. No Use Delay must not accelerate placement.

## Acceptance

Check manual and module-owned actions. Verify the winning aim, linear Snap
steps, Tick's direct aim, Raycast and the three swing/action toggle levels.
Exercise starting a dig while eating and concurrent actions during block,
drink and bow use. Preserve ordinary block-placement timing and verify cleanup
when ownership changes.
