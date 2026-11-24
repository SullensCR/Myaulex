package myau.render.model;

/**
 * Milestone D locomotion state and procedural motion for walk/sprint/jump/sneak.
 *
 * <p>Reads vanilla movement inputs (velocity, on-ground, sprinting, sneaking,
 * vertical velocity, limbSwing/limbSwingAmount, partial ticks) and produces
 * bounded model-space rotations for legs, body/spine, tail, ears, and hair.
 * All motion is deterministic functions of the current state; no per-frame
 * accumulators, springs, or world-time dependence.</p>
 *
 * <p>Cosmic contract: feet stay anchored at the neutral ground plane; the
 * character does not drift, rescale, or double-apply jump displacement. Leg
 * lifts are gait-phased and bounded; transitions back to neutral are exact
 * when motion stops. Action limbs (arms) take priority; free limbs and body
 * continue locomotion where they don't conflict.</p>
 */
public final class GlaceonLocomotion {
    /** Movement mode derived from vanilla state. */
    public enum Mode {
        NONE,        // stationary / idle
        WALK,        // walking on ground, slow
        SPRINT,      // sprinting on ground
        JUMP_UP,     // ascending (positive vertical velocity, airborne)
        JUMP_FALL,   // falling (negative vertical velocity, airborne)
        LANDING,     // just landed: brief recovery posture
        SNEAK,       // crouched/sneaking on ground
        AIRBORNE     // airborne without clear up/fall (neutral air control)
    }

    /** Per-leg gait phase. Walk and sprint use 2-phase gait; jump/sneak use different timing. */
    public static final float WALK_PHASE_SPEED = 5.5f;   // radians per second at walk
    public static final float SPRINT_PHASE_SPEED = 8.5f;  // radians per second at sprint
    public static final float SNEAK_PHASE_SPEED = 3.0f;   // slower, more deliberate

    /** Leg lift amplitude in degrees (upper leg swing). */
    public static final float WALK_LIFT_DEG = 12f;
    public static final float SPRINT_LIFT_DEG = 18f;
    public static final float SNEAK_LIFT_DEG = 6f;

    /** Body bob parameters. */
    public static final float WALK_BOB_AMPLITUDE = 0.015f;  // body vertical oscillation
    public static final float SPRINT_BOB_AMPLITUDE = 0.025f;
    public static final float SNEAK_BOB_AMPLITUDE = 0.005f;

    /** Tail/ear/hair follow-through: damped response to motion. */
    public static final float TAIL_SWING_AMPLITUDE = 6f;     // tail yaw swing
    public static final float TAIL_VERTICAL_AMPLITUDE = 3f;  // tail pitch bob
    public static final float EAR_FLUTTER_AMPLITUDE = 4f;    // ear yaw follow
    public static final float HAIR_SWING_AMPLITUDE = 5f;     // hair follow through

    /** Landing recovery duration in seconds. */
    public static final float LANDING_DURATION = 0.3f;

    /** Sneak body crouch amount (degrees, spine pitch). Independent of horizontal movement. */
    public static final float SNEAK_CROUCH = 4f;

    /** Stationary knee flexion for sneak, in model-space degrees about +X. */
    public static final float SNEAK_KNEE_BEND = 1f;

    /** Airborne leg tuck amplitude in degrees (per side). */
    public static final float AIR_TUCK_DEG = 5f;

    private GlaceonLocomotion() { }

    /**
     * Resolve the movement mode from vanilla state. This is a pure function
     * of the current frame's inputs; it does not persist state between frames.
     */
    public static Mode resolveMode(boolean onGround, float verticalVelocity,
                                   boolean isSprinting, boolean isSneaking,
                                   float limbSwingAmount) {
        if (isSneaking && onGround) {
            return Mode.SNEAK;
        }
        if (!onGround) {
            if (verticalVelocity > 0.1f) {
                return Mode.JUMP_UP;
            } else if (verticalVelocity < -0.1f) {
                return Mode.JUMP_FALL;
            }
            return Mode.AIRBORNE;
        }
        if (isSprinting && limbSwingAmount > 0.01f) {
            return Mode.SPRINT;
        }
        if (limbSwingAmount > 0.01f) {
            return Mode.WALK;
        }
        return Mode.NONE;
    }

    /**
     * Gait phase in radians for the given mode and time. Deterministic.
     */
    public static float gaitPhase(Mode mode, float timeSeconds, float partialTicks) {
        float phaseSpeed;
        switch (mode) {
            case SPRINT: phaseSpeed = SPRINT_PHASE_SPEED; break;
            case SNEAK: phaseSpeed = SNEAK_PHASE_SPEED; break;
            case WALK: phaseSpeed = WALK_PHASE_SPEED; break;
            default: return 0f;
        }
        float t = timeSeconds + partialTicks / 20f;  // 20 ticks per second
        return t * phaseSpeed;
    }

    /**
     * Leg upper rotation (bip_hip) for a given leg side and phase.
     * Returns model-space Euler degrees: rx about +X (forward/back), ry about +Y (abduction), rz about +Z (twist).
     *
     * <p>Airborne tuck is driven by {@code verticalVelocity} (blocks/tick), not by
     * the walking gait phase, so jump and fall produce a nonzero tuck even when
     * {@code gaitPhase} returns zero for those modes.</p>
     */
    public static void legRotation(Mode mode, float phase, boolean leftLeg, float moveFactor,
                                   float verticalVelocity, float[] out) {
        if (out == null) throw new IllegalArgumentException("Output must not be null");
        out[0] = 0f;
        out[1] = 0f;
        out[2] = 0f;

        float lift = 0f;
        float swing = 0f;

        switch (mode) {
            case WALK:
                lift = WALK_LIFT_DEG * moveFactor;
                swing = (float) Math.sin(phase) * lift;
                // Left leg is 180 degrees out of phase
                if (leftLeg) swing = -swing;
                out[0] = -swing * 0.6f;  // rx: forward/back component
                out[1] = swing * 0.3f;   // ry: slight abduction
                break;
            case SPRINT:
                lift = SPRINT_LIFT_DEG * moveFactor;
                swing = (float) Math.sin(phase * 1.2f) * lift;
                if (leftLeg) swing = -swing;
                out[0] = -swing * 0.7f;
                out[1] = swing * 0.4f;
                break;
            case SNEAK:
                lift = SNEAK_LIFT_DEG * moveFactor;
                // Sneak has very subtle leg motion
                swing = (float) Math.sin(phase) * lift;
                if (leftLeg) swing = -swing;
                out[0] = -swing * 0.4f;
                // Stationary knee bend: legs always slightly bent when crouching,
                // independent of horizontal movement (refined pelvis/grounding integration
                // is the next step).
                out[2] = SNEAK_KNEE_BEND;
                break;
            case LANDING:
                // Both legs absorb impact: slight backward then settle
                float landing = Math.max(0f, 1f - (phase / (LANDING_DURATION * SPRINT_PHASE_SPEED)));
                out[0] = -8f * moveFactor * landing;
                out[1] = 3f * moveFactor * landing;
                break;
            case JUMP_UP:
            case JUMP_FALL:
            case AIRBORNE:
                // Airborne tuck is velocity-driven, not derived from the walking gait
                // phase (which returns 0 for airborne modes). Derived air pose from a
                // zero walking phase would leave jump/fall with no tuck.
                float airAmount = airTuckAmount(verticalVelocity);
                if (leftLeg) {
                    out[0] = -AIR_TUCK_DEG * airAmount;
                } else {
                    out[0] = AIR_TUCK_DEG * airAmount;
                }
                break;
            default:
                break;
        }
    }

    /**
     * Normalized air-tuck amount from vertical velocity (blocks per tick, positive up).
     * Jump-up uses a fixed small tuck; falling uses a velocity-scaled tuck capped at 1.
     */
    private static float airTuckAmount(float verticalVelocity) {
        if (verticalVelocity > 0.1f) {
            // Ascending: small fixed tuck
            return 0.4f;
        }
        if (verticalVelocity < -0.1f) {
            // Falling: scale with fall speed, cap at 1
            return Math.min(1f, Math.abs(verticalVelocity) / 0.4f);
        }
        // Airborne neutral: minimal tuck
        return 0.15f;
    }

    /**
     * Lower spine/body rotation for locomotion. This is a subtle sway and bob.
     * Returns model-space Euler degrees.
     */
    public static void bodyRotation(Mode mode, float phase, float moveFactor,
                                    float verticalVelocity, boolean onGround,
                                    float[] out) {
        if (out == null) throw new IllegalArgumentException("Output must not be null");
        out[0] = 0f;
        out[1] = 0f;
        out[2] = 0f;

        switch (mode) {
            case WALK:
            case SPRINT:
                // Subtle body sway side to side
                float swayAmount = (mode == Mode.SPRINT) ? 0.8f : 0.5f;
                float sway = (float) Math.sin(phase) * 1.5f * moveFactor * swayAmount;
                out[1] = sway;  // ry: sway
                // Vertical bob (applied via spine translation, not rotation)
                // We communicate bob amount separately via bodyBobAmount
                break;
            case SNEAK:
                // Crouch posture: slight forward pitch, independent of horizontal movement
                out[0] = SNEAK_CROUCH;
                break;
            case LANDING:
                // Impact absorption: slight backward then settle
                float landing = Math.max(0f, 1f - (phase / (LANDING_DURATION * SPRINT_PHASE_SPEED)));
                out[0] = 5f * moveFactor * landing;
                break;
            default:
                break;
        }
    }

    /**
     * Body vertical bob amount (for translation, not rotation).
     * Returns amount in blocks.
     */
    public static float bodyBobAmount(Mode mode, float phase, float moveFactor) {
        switch (mode) {
            case WALK: {
                return (float) Math.sin(phase * 2f) * WALK_BOB_AMPLITUDE * moveFactor;
            }
            case SPRINT: {
                return (float) Math.sin(phase * 2.4f) * SPRINT_BOB_AMPLITUDE * moveFactor;
            }
            case SNEAK: {
                return (float) Math.sin(phase * 1.5f) * SNEAK_BOB_AMPLITUDE;
            }
            default:
                return 0f;
        }
    }

    /**
     * Tail rotation follow-through. Tail swings opposite to body motion.
     * Returns model-space Euler degrees.
     */
    public static void tailRotation(Mode mode, float phase, float moveFactor,
                                    float verticalVelocity, boolean onGround,
                                    float[] out) {
        if (out == null) throw new IllegalArgumentException("Output must not be null");
        out[0] = 0f;
        out[1] = 0f;
        out[2] = 0f;

        float amplitude = TAIL_SWING_AMPLITUDE;

        switch (mode) {
            case WALK:
            case SPRINT: {
                float swing = (float) Math.sin(phase) * amplitude * moveFactor;
                out[1] = swing;  // ry: horizontal swing
                float vert = (float) Math.sin(phase * 2f) * TAIL_VERTICAL_AMPLITUDE * moveFactor * 0.3f;
                out[0] = vert;   // rx: vertical bob
                break;
            }
            case JUMP_UP: {
                // Tail trails up slightly on takeoff
                out[0] = -2f;
                break;
            }
            case JUMP_FALL: {
                // Tail trails down during fall
                float fallAmount = Math.min(1f, Math.abs(verticalVelocity) / 0.4f);
                out[0] = 3f * fallAmount;
                break;
            }
            case LANDING: {
                // Tail whips on landing
                float landing = Math.max(0f, 1f - (phase / (LANDING_DURATION * SPRINT_PHASE_SPEED)));
                out[1] = 10f * moveFactor * landing;
                break;
            }
            case SNEAK: {
                // Tail stays low and quiet when sneaking
                out[1] = 2f * (float) Math.sin(phase);
                break;
            }
            default:
                break;
        }
    }

    /**
     * Ear follow-through. Ears flutter with motion and head movement.
     * Returns model-space Euler degrees for one ear.
     */
    public static void earRotation(Mode mode, float phase, float moveFactor,
                                    float verticalVelocity,
                                    float headYawDeg, float headPitchDeg,
                                    boolean leftEar, float[] out) {
        if (out == null) throw new IllegalArgumentException("Output must not be null");
        out[0] = 0f;
        out[1] = 0f;
        out[2] = 0f;

        float amplitude = EAR_FLUTTER_AMPLITUDE;

        switch (mode) {
            case WALK:
            case SPRINT: {
                // Ears flap with gait
                float flap = (float) Math.sin(phase * 2f) * amplitude * moveFactor * 0.5f;
                out[1] = leftEar ? flap : -flap;
                // Additional subtle motion from head look
                out[1] += headYawDeg * 0.02f;
                break;
            }
            case JUMP_UP: {
                // Ears perk up on jump
                out[0] = -3f;
                break;
            }
            case JUMP_FALL: {
                // Ears droop slightly during fall
                float fallAmount = Math.min(1f, Math.abs(verticalVelocity) / 0.4f);
                out[0] = 2f * fallAmount;
                break;
            }
            case SNEAK: {
                // Ears stay low and back when sneaking
                out[1] = -3f;
                break;
            }
            default:
                break;
        }
    }

    /**
     * Hair follow-through. Hair swings with motion and lag slightly.
     * Returns model-space Euler degrees.
     */
    public static void hairRotation(Mode mode, float phase, float moveFactor,
                                    float verticalVelocity, boolean onGround,
                                    boolean leftSide, float[] out) {
        if (out == null) throw new IllegalArgumentException("Output must not be null");
        out[0] = 0f;
        out[1] = 0f;
        out[2] = 0f;

        float amplitude = HAIR_SWING_AMPLITUDE;

        switch (mode) {
            case WALK:
            case SPRINT: {
                // Hair swings with gait, lagging slightly
                float lag = (float) Math.sin(phase + 0.5f) * amplitude * moveFactor;
                out[1] = leftSide ? lag : -lag;
                // Slight vertical bounce
                float vert = (float) Math.sin(phase * 2f) * amplitude * moveFactor * 0.2f;
                out[0] = vert;
                break;
            }
            case JUMP_UP: {
                // Hair floats up on jump
                out[0] = -4f;
                out[1] = 3f;
                break;
            }
            case JUMP_FALL: {
                // Hair trails down during fall
                float fallAmount = Math.min(1f, Math.abs(verticalVelocity) / 0.4f);
                out[0] = 5f * fallAmount;
                break;
            }
            case LANDING: {
                // Hair whips on landing
                float landing = Math.max(0f, 1f - (phase / (LANDING_DURATION * SPRINT_PHASE_SPEED)));
                out[1] = 8f * moveFactor * landing;
                break;
            }
            case SNEAK: {
                // Hair stays calm when sneaking
                out[1] = 2f * (float) Math.sin(phase);
                break;
            }
            default:
                break;
        }
    }

    /**
     * Landing phase progress (0 at landing, 1 after recovery).
     */
    public static float landingProgress(float timeSinceLandSeconds) {
        return Math.max(0f, Math.min(1f, timeSinceLandSeconds / LANDING_DURATION));
    }

    /**
     * Check if we're in the landing recovery window.
     */
    public static boolean isLanding(float timeSinceLandSeconds) {
        return timeSinceLandSeconds >= 0f && timeSinceLandSeconds < LANDING_DURATION;
    }
}
