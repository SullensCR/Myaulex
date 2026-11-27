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
| Incoming timing | Myau.packets().blinkIncoming or .delay |
| Physics policy | Myau.movement().claim / .policy |
| Hotbar | Myau.hotbar().select / .selectMatching / .selectBest / .hold |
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

For a visual-only hotbar override, claim `Myau.hotbar().spoofRenderSlot(owner, slot)` and release it through the normal owner lifecycle. It affects the local player held-item render and pose, not inventory selection or packets. Claims are exclusive and expire on session replacement.

Hotbar ownership yields to explicit manual selection. Modules may select a slot by
index, by a slot predicate or by a score; the manager performs the scan, so
restoration and manual-selection precedence stay in one place. A module that must
keep the slot for its whole session claims with `.hold`: physical scroll and
number keys are then remembered and applied when it releases, while a plain claim
still yields immediately. Restore only state
still owned by the releasing module. Input claims use KeyBinding identity; focus/screen
changes clear synthetic claims. Do not retain stale player/world references or
claims while inactive. Tests should cover ownership conflict, lifecycle cleanup
and the requested behavior, followed by separate live checks when needed.

Sprint control has one arbitration point: `SprintManager`. Modules declare a
permit (mirror the physical key), a force (Always Sprint), a retention or a
suppression for the sprint binding instead of claiming it directly. Suppression
outranks holding, so InventoryMove's `allow-sprint` gate and cancel-on-action,
Scaffold's sprint-blocking policy, and Keep Sprint's attack retention cannot be
overridden by a forced sprint. Keep Sprint asks for retention through
`Myau.sprint().retain` instead of returning a bare decision, and retention never
presses the binding. Claims apply once per tick after the PRE handlers, so
registration order does not decide the winner, and a foreign owner of the binding
is never overridden.

Blink owns each direction independently. Inbound traffic uses `blinkIncoming`
and bypasses keep-alive, join/respawn, position-look, health and disconnect
packets; outbound traffic retains the existing `blink` queue shared with Aura.
Each direction can pulse on its own 25-500 ms timer. Disabling the module, leaving
gameplay, interacting with a block/entity or detecting local damage releases the
queues with replay; session teardown discards them through `PacketPipeline.reset`.

Scaffold's placement and rotation do not require movement ownership. Flight and
Phase claim movement in Update PRE; Speed reserves it later in PRE, before
Scaffold's lowest-priority fallback claim. While another owner controls movement
(or vanilla flight is active), Scaffold skips tower motion, input changes,
speed scaling, sprint restrictions and safe-walk, but keeps eligible placement
and rotation actions. Its silent aim must not redirect the movement owner's yaw.

Scaffold's non-SNAP turns request continuous packet yaw through
`UpdateEvent.requestContinuousRotation`. Equivalent angles resolve against the
previous reported yaw so crossing +/-180 degrees does not insert a forward reset.
Keep-Y Telly retains its forward takeoff turn and airborne return to placement aim.

## Criticals

Rewound prepares attacks immediately, without a timer, pending attack or later-tick
release. Grounded attacks retain the existing three-position sequence. While
descending, it reports the actual current position as airborne before the attack;
this is a movement report, not confirmation that the server has registered a fall.
While ascending, it reports the current position followed by a small downward offset,
then lets the original attack proceed in the same call. These reports leave the
local position, velocity, fall distance and collision ground flag unchanged.

The Rewound-only `ascend-offset` child of `mode` controls the experimental downward
offset in millionths of a block: `100` (the default) means 0.0001 blocks, `1000`
means 0.001 blocks, and `0` disables ascent preparation. Its range is 0 through
100000 (0.1 blocks). Integer units keep small offsets readable in the existing GUI.
For example, `.module Criticals ascend-offset 1000` changes the next ascending
attack's offset. Larger offsets may cause server corrections or movement-check
failures; none guarantees critical damage.

Rewound skips preparation for an obstructed ascent dip, hovering without vertical
motion, invalid player/target sessions, blindness, its existing environmental
exclusions, operational Flight or disallowed gameplay. Another movement owner must
explicitly allow attack position reports; Speed opts in without surrendering its
physics ownership. Skipping preparation never holds or cancels the original attack.
All preparation packets use normal packet events and queues, so existing cancellation
and buffering policies still apply; Criticals adds no buffering of its own. New
airborne preparation does not emit forced critical particles.

Criticals retains Groundless and Rewound and adds Motion, adapted from OpenRise's
Edit mode. Motion arms on a grounded attack against a living entity, excluding
ladders, with a fixed 500 ms delay between triggers. Its next two eligible walking
updates report Y offsets of 0.0005 and 0.0001 blocks and an airborne ground flag.
The local position, velocity and ground flag remain unchanged. It edits ordinary
walking updates without adding movement packets or delaying the attack; the normal
position-update threshold still determines whether coordinates are sent.

Motion yields to another movement owner and drops its pending sequence on lost
eligibility, disable, mode change or session reset. Its immediate critical-hit
particles are client feedback, not confirmation of server-side critical damage.

Criticals has a temporary `debug` toggle, off by default. It prints local chat
diagnostics for attack eligibility, the Motion cooldown, movement-owner conflicts,
prepared steps, and outgoing attack/movement requests. Motion reports when the
normal stationary threshold omitted its Y offsets. Repeated skip reasons are
limited to once per second per reason. Turning diagnostics on or off preserves
the pending sequence and cooldown. Packet observations happen before buffering
and do not establish delivery or server-side critical damage.

## Aura autoblock

The existing VANILLA, SPOOF, HYPIXEL, BLINK, INTERACT and SWAP modes follow V1's
active combat packet cycles. An existing manual sword block is adopted only after
the selected mode acquires its required resources. Adoption adds no release or
block packet: phased modes resume after their opening block, including the normal
buffered release or slot switch. VANILLA keeps the block and holds use; NCP keeps
its normal server-release and POST reblock cycle. NONE and failed takeovers leave
manual item use untouched, including when Aura is disabled before taking ownership.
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
