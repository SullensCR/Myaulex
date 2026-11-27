# Rotations and movement correction

V2 has two related but distinct rotation systems. Confusing them causes camera snaps,
incorrect movement physics or packets that disagree with the action that produced them.

## 1. Visible camera rotation: `RotationManager`

`myau.management.RotationManager` changes the local player's rendered yaw/pitch in
increments. `requestRotation(owner, yaw, pitch, priority, force)` computes deltas from
the current camera angles. `frame(partialTicks)` interpolates those deltas, and
`applyCameraRotation` applies an elapsed step immediately. Tick PRE completes the step
and resets the claim.

Rules:

- Larger priority wins. A different owner with equal or lower priority is rejected;
  equal priority therefore keeps the first claimant. The current owner may update its
  own request.
- Owner identity uses `==`; pass the stable module/service identity, not a new wrapper.
- Yaw and pitch must be finite. Pitch is clamped to [-90, 90].
- `force` controls the manager's rotated flag; it does not bypass an existing owner.
- A rejected request means the caller must skip or defer its dependent action.
- `InteractionManager.aim` uses temporary high-priority camera requests for the Client
  interaction rotation modes. `SNAP` can return false after taking a bounded step so
  the action waits for a later call. `TICK` applies the requested aim directly.
- `cancelOwner`/`release` affects only the matching owner. Reset also occurs through
  session and tick lifecycle; do not manually restore angles that the manager owns.

AimAssist's non-silent modes, Aura's camera path, Phase's camera lock and shared
interaction aiming are examples. Read their call sites before changing timing.

## 2. Silent server rotation: `UpdateEvent` + `RotationState`

During `Myau.beginPlayerUpdate`, modules receive `UpdateEvent.PRE` with the previous
reported angles and current camera angles. Call:

```java
event.requestRotation(this, targetYaw, targetPitch, priority);
```

This arbitrates server-facing angles without permanently rotating the player's camera.
The same larger-priority/first-equal-owner rule applies. A new winner invalidates any
previous `movementOwner`. Requests are valid only in PRE.

If movement must follow the winning aim, the same owner can additionally call
`event.requestMovementYaw(this, movementYaw)`. It fails unless that owner currently
owns the rotation. Never leave movement correction tied to a module that was later
preempted.

After PRE dispatch, `RotationState.begin` captures camera angles and resolves wrapped,
clamped server angles. `Myau` temporarily applies those server angles around the
relevant action/update phases and restores camera angles in `finally` paths.

Scaffold's non-SNAP turns use `requestContinuousRotation` to resolve equivalent yaw
angles against the previous reported yaw rather than the camera. This preserves
packet continuity across the camera's +/-180-degree boundary without inserting a
camera-facing tick. Ordinary requests retain camera-relative resolution; pitch
refinement preserves the winning request's choice, and preemption or release clears
it. Telly still turns forward at takeoff and returns toward placement aim in the air.

### Phase contract

| Phase | Appropriate work |
| --- | --- |
| `UpdateEvent.PRE` | Select targets, request rotations/movement yaw, claim movement and other resources |
| `RotationState.begin` | Resolve final owner and server angles; not a module event |
| `PlayerActionEvent` | Attacks, placements and actions that require resolved aim, before ordinary physics |
| `PlayerUpdateEvent` | Walking/update work with resolved angles before movement packet generation |
| Movement packet hooks | Observe or modify packet state only through existing ownership/session contracts |
| `UpdateEvent.POST` | Post-packet cycles and cleanup that specifically belongs there |

Acceptance in PRE is provisional. In `PlayerActionEvent` or later work, verify all of
the following as applicable:

- `Myau.isCurrentPlayerUpdate(player)`;
- `Myau.rotationState().ownsRotation(this)`;
- `Myau.movement().owns(this)` or the other required resource claim;
- `isOperational()` and `Myau.gameplayAllowed(this)`.

`RotationState.movementYaw(vanillaYaw)` returns a corrected yaw only while the same
owner still holds both claims. `MoveInputEvent` consumers such as AimAssist and
Scaffold recheck this before calling `MoveUtil.fixStrafe`.

## Pitch refinement and SNAP

`RotationState.refinePitch(owner, pitch)` and `UpdateEvent.refinePitch` allow only the
winning owner to adjust pitch while retaining its current yaw. Yaw must remain fixed
once movement integration has used it. Scaffold's SNAP helper explicitly preserves
this boundary: later placement aiming may refine pitch, not rewrite yaw after physics.

Do not emulate SNAP by directly assigning `EntityPlayerSP.rotationYaw` or by issuing a
new unrelated owner request after arbitration. Keep transport observations,
placement attempts and camera/server state consistent with `ScaffoldSnapRotation`.

## Restoration and session safety

Scoped server angles are temporary. Preserve the existing `try/finally` restoration
in `Myau.beginPlayerUpdate`, `beforeWalk`, `afterWalk` and `endPlayerUpdate`. An
exception, death, world replacement or stale player must not leak server angles into
the rendered camera or send actions for an old session.

`Myau.releaseOwner` releases visible and silent rotation ownership, movement-yaw
ownership and render head-rotation state for that identity. Feature code still needs
to clear its own cached targets and pending aim state.

## Validation

Rotation tests should cover strict preemption, equal-priority stability, same-owner
updates, invalid numbers, movement-yaw invalidation, pitch-only refinement, camera
restoration, cleanup and stale sessions. Relevant consumers include AimAssist, Aura,
AntiFireball, Phase and Scaffold; run their tests and shared ownership tests together
when changing arbitration. Hidden rendering probes do not prove server rotation or
live movement correctness.
