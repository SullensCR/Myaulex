# Gameplay module contracts

Modules live in src/main/java/myau/module/modules/<category>/. Use the surrounding
module/settings/event pattern and register through the existing module manager.
Preserve persisted names, defaults, setting ranges, bindings and registration order
unless the requested behavior requires changing them. Category metadata is
independent of screen rendering.

## Shared ownership

Use the module instance as owner. A rejected request means skip the action;
never bypass the service with direct writes or packets. Release partial claims
if another required resource cannot be acquired.

| Action | Existing API |
| --- | --- |
| Camera rotation | Myau.rotations().requestRotation(owner, yaw, pitch, priority, force) |
| Silent rotation | UpdateEvent.requestRotation(owner, yaw, pitch, priority) during PRE |
| Outgoing timing | Myau.packets().blink or .lag |
| Incoming timing | Myau.packets().delay |
| Physics policy | Myau.movement().claim / .policy |
| Hotbar | Myau.hotbar().select |
| Attack/use | Myau.combatActions().claimAttack / .claimUse / .attack |
| Frame clicks | Myau.clicks().acquire / .emit / .release |
| Held/suppressed keys | Myau.inputs().request / .hold |

Rotation priority is explicit: larger wins, equal priority retains the first
owner. Request acceptance is provisional until arbitration ends. Collect silent
requests in Update PRE before input/physics. Recheck rotation ownership,
isOperational, resource claims and Myau.isCurrentPlayerUpdate(player) before
performing dependent actions in PlayerActionEvent. It runs after arbitration and
before physics; ordinary combat/place actions belong there. PlayerUpdateEvent
runs after physics before movement packets; POST follows packet generation.
Scoped server angles must restore in finally paths.

Timing queues are non-preemptive. Check acquisition results and preserve FIFO,
completion listeners and session guards. BYPASS_EVENTS does not bypass ownership
or session validation. Replays must not re-enter queues. Release claims on disable,
permission/settings changes, world replacement and shutdown.

Hotbar ownership yields to explicit manual selection. Restore only state still
owned by the releasing module. Input claims use KeyBinding identity; focus/screen
changes clear synthetic claims. Do not retain stale player/world references or
claims while inactive. Tests should cover ownership conflict, lifecycle cleanup
and the requested behavior, followed by separate live checks when needed.

Scaffold's placement and rotation do not require movement ownership. Flight and
Phase claim movement in Update PRE; Speed reserves it later in PRE, before
Scaffold's lowest-priority fallback claim. While another owner controls movement
(or vanilla flight is active), Scaffold skips tower motion, input changes,
speed scaling, sprint restrictions and safe-walk, but keeps eligible placement
and rotation actions. Its silent aim must not redirect the movement owner's yaw.

## Aura autoblock

The existing VANILLA, SPOOF, HYPIXEL, BLINK, INTERACT and SWAP modes follow V1's
active combat packet cycles. VANILLA preserves an existing manual sword block.
SPOOF pairs each phased slot switch with a reblock. HYPIXEL flushes at the block
phase before movement; BLINK and INTERACT flush after movement in POST. Their
release or slot-change phase stays buffered until that next block phase.
INTERACT and SWAP end blocking by switching slots, without adding a release
packet. The normal controller update restores the locally selected slot.
HYPIXEL includes V1's random away/back slot pair when NoSlow is operational.
Slot selection uses V1's first empty, first unnamed, then previous-slot fallback.

V2 still requires ownership of attack/use, rotations, buffers and hotbar actions;
it preserves its cleanup on disable, lost eligibility and session changes. NCP
retains its separate Sigma cycle. No V1-only modes are registered. Packet-cycle
tests use in-memory transport; continuous server-side blocking needs live checks.

Force visual block defaults off. While Aura's autoblock conditions hold, it keeps
the local sword's first- and third-person render pose blocked between packet
phases. It does not set item use, alter slowdown, claim actions or send packets;
toggling it does not restart Aura. Remote players retain their actual poses.
