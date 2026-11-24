package myau.render.model;

/**
 * Procedural locomotion pose for Milestone D: legs, body/spine, tail,
 * ears, and hair motion during walk/sprint/jump/sneak/airborne.
 *
 * <p>Each joint receives model-space Euler degrees (rx about +X, ry about +Y,
 * rz about +Z) applied as {@code Ry * Rx * Rz}, conjugated by each joint's
 * rest world basis in {@link GlaceonMesh} exactly like head look and arm
 * actions. All motion is deterministic functions of the current state;
 * no per-frame accumulators or springs.</p>
 *
 * <p>Layered over B head look and C actions: action limbs take priority,
 * free limbs/body continue locomotion. Neutral no-movement returns to exact
 * A baseline.</p>
 */
public final class GlaceonLocomotionPose {
    /** Reusable per-frame Euler extras (degrees, model space). */
    public static final class Pose {
        private final float[][] scratch = new float[12][3];
        public float footRrx, footLrx, offsetY, offsetZ;
        // Legs (bip_hip_L, bip_hip_R): rx, ry, rz
        public float hipLrx, hipLry, hipLrz;
        public float hipRrx, hipRry, hipRrz;

        // Lower legs (bip_knee_L, bip_knee_R): rx primarily (bend)
        public float kneeLrx, kneeLry, kneeLrz;
        public float kneeRrx, kneeRry, kneeRrz;

        // Body/spine (bip_spine_3): subtle sway/crouch
        public float spine3rx, spine3ry, spine3rz;

        // Tail (tail1): swing follow-through
        public float tail1rx, tail1ry, tail1rz;
        public float tail2rx, tail2ry, tail2rz;
        public float tail3rx, tail3ry, tail3rz;

        // Ears (ear_1_R, ear_2_R, ear_1_L, ear_2_L)
        public float ear1Rrx, ear1Rry, ear1Rrz;
        public float ear2Rrx, ear2Rry, ear2Rrz;
        public float ear1Lrx, ear1Lry, ear1Lrz;
        public float ear2Lrx, ear2Lry, ear2Lrz;

        // Hair (hair_1_R, hair_2_R, hair_1_L, hair_2_L)
        public float hair1Rrx, hair1Rry, hair1Rrz;
        public float hair2Rrx, hair2Rry, hair2Rrz;
        public float hair1Lrx, hair1Lry, hair1Lrz;
        public float hair2Lrx, hair2Lry, hair2Lrz;

        public void resetZero() {
            footRrx = footLrx = offsetY = offsetZ = 0f;
            hipLrx = hipLry = hipLrz = 0f;
            hipRrx = hipRry = hipRrz = 0f;
            kneeLrx = kneeLry = kneeLrz = 0f;
            kneeRrx = kneeRry = kneeRrz = 0f;
            spine3rx = spine3ry = spine3rz = 0f;
            tail1rx = tail1ry = tail1rz = 0f;
            tail2rx = tail2ry = tail2rz = 0f;
            tail3rx = tail3ry = tail3rz = 0f;
            ear1Rrx = ear1Rry = ear1Rrz = 0f;
            ear2Rrx = ear2Rry = ear2Rrz = 0f;
            ear1Lrx = ear1Lry = ear1Lrz = 0f;
            ear2Lrx = ear2Lry = ear2Lrz = 0f;
            hair1Rrx = hair1Rry = hair1Rrz = 0f;
            hair2Rrx = hair2Rry = hair2Rrz = 0f;
            hair1Lrx = hair1Lry = hair1Lrz = 0f;
            hair2Lrx = hair2Lry = hair2Lrz = 0f;
        }

        public float maxAbs() {
            float max = 0f;
            max = Math.max(max, Math.abs(hipLrx)); max = Math.max(max, Math.abs(hipLry)); max = Math.max(max, Math.abs(hipLrz));
            max = Math.max(max, Math.abs(hipRrx)); max = Math.max(max, Math.abs(hipRry)); max = Math.max(max, Math.abs(hipRrz));
            max = Math.max(max, Math.abs(kneeLrx)); max = Math.max(max, Math.abs(kneeLry)); max = Math.max(max, Math.abs(kneeLrz));
            max = Math.max(max, Math.abs(kneeRrx)); max = Math.max(max, Math.abs(kneeRry)); max = Math.max(max, Math.abs(kneeRrz));
            max = Math.max(max, Math.abs(spine3rx)); max = Math.max(max, Math.abs(spine3ry)); max = Math.max(max, Math.abs(spine3rz));
            max = Math.max(max, Math.abs(tail1rx)); max = Math.max(max, Math.abs(tail1ry)); max = Math.max(max, Math.abs(tail1rz));
            max = Math.max(max, Math.abs(tail2rx)); max = Math.max(max, Math.abs(tail2ry)); max = Math.max(max, Math.abs(tail2rz));
            max = Math.max(max, Math.abs(tail3rx)); max = Math.max(max, Math.abs(tail3ry)); max = Math.max(max, Math.abs(tail3rz));
            max = Math.max(max, Math.abs(ear1Rrx)); max = Math.max(max, Math.abs(ear1Rry)); max = Math.max(max, Math.abs(ear1Rrz));
            max = Math.max(max, Math.abs(ear2Rrx)); max = Math.max(max, Math.abs(ear2Rry)); max = Math.max(max, Math.abs(ear2Rrz));
            max = Math.max(max, Math.abs(ear1Lrx)); max = Math.max(max, Math.abs(ear1Lry)); max = Math.max(max, Math.abs(ear1Lrz));
            max = Math.max(max, Math.abs(ear2Lrx)); max = Math.max(max, Math.abs(ear2Lry)); max = Math.max(max, Math.abs(ear2Lrz));
            max = Math.max(max, Math.abs(hair1Rrx)); max = Math.max(max, Math.abs(hair1Rry)); max = Math.max(max, Math.abs(hair1Rrz));
            max = Math.max(max, Math.abs(hair2Rrx)); max = Math.max(max, Math.abs(hair2Rry)); max = Math.max(max, Math.abs(hair2Rrz));
            max = Math.max(max, Math.abs(hair1Lrx)); max = Math.max(max, Math.abs(hair1Lry)); max = Math.max(max, Math.abs(hair1Lrz));
            max = Math.max(max, Math.abs(hair2Lrx)); max = Math.max(max, Math.abs(hair2Lry)); max = Math.max(max, Math.abs(hair2Lrz));
            return max;
        }
    }

    private GlaceonLocomotionPose() { }

    /**
     * Fill {@code dest} with locomotion pose for the given mode.
     *
     * @param mode movement mode
     * @param timeSeconds world time in seconds
     * @param partialTicks render partial tick fraction (0..1)
     * @param moveFactor 0 stationary, 1 full movement
     * @param verticalVelocity blocks per tick (positive up)
     * @param onGround whether the entity is on the ground
     * @param isSprinting whether sprinting
     * @param isSneaking whether sneaking
     * @param limbSwingAmount vanilla limb swing amount
     * @param headYawDeg resolved head yaw for ear/hair follow
     * @param headPitchDeg resolved head pitch for ear/hair follow
     * @param timeSinceLandSeconds seconds since last landing (for landing recovery)
     * @param dest reusable output pose
     */
    public static void fill(GlaceonLocomotion.Mode mode, float timeSeconds, float partialTicks,
                            float moveFactor, float verticalVelocity, boolean onGround,
                            boolean isSprinting, boolean isSneaking, float limbSwingAmount,
                            float headYawDeg, float headPitchDeg,
                            float timeSinceLandSeconds,
                            Pose dest) {
        if (dest == null) throw new IllegalArgumentException("Destination pose must not be null");
        if (!Float.isFinite(headYawDeg) || !Float.isFinite(headPitchDeg))
            throw new IllegalArgumentException("Look angles must be finite");
        dest.resetZero();

        if (moveFactor <= 0f && mode == GlaceonLocomotion.Mode.NONE) {
            return;  // Exact neutral
        }

        float clampedMove = Math.max(0f, Math.min(1f, moveFactor));
        float phase = timeSeconds;

        if (mode == GlaceonLocomotion.Mode.SNEAK || mode == GlaceonLocomotion.Mode.WALK
                || mode == GlaceonLocomotion.Mode.SPRINT || mode == GlaceonLocomotion.Mode.LANDING) {
            float root = mode == GlaceonLocomotion.Mode.LANDING ? .06f * (1f - Math.max(0f, Math.min(1f, timeSinceLandSeconds / .2f)))
                    : mode == GlaceonLocomotion.Mode.SNEAK ? .10f
                    : mode == GlaceonLocomotion.Mode.SPRINT ? .035f * clampedMove : .015f * clampedMove;
            float back = mode == GlaceonLocomotion.Mode.SNEAK ? .015f : 0f;
            float stride = (mode == GlaceonLocomotion.Mode.LANDING ? 0f : mode == GlaceonLocomotion.Mode.SNEAK ? .04f
                    : mode == GlaceonLocomotion.Mode.SPRINT ? .18f : .10f) * clampedMove;
            float lift = (mode == GlaceonLocomotion.Mode.LANDING ? 0f : mode == GlaceonLocomotion.Mode.SNEAK ? .02f
                    : mode == GlaceonLocomotion.Mode.SPRINT ? .08f : .04f) * clampedMove;
            dest.offsetY = root; dest.offsetZ = back;
            legIK(false, phase, root, back, stride, lift, dest.scratch[0]);
            legIK(true, phase, root, back, stride, lift, dest.scratch[1]);
            dest.hipRrx = dest.scratch[0][0]; dest.kneeRrx = dest.scratch[0][1]; dest.footRrx = dest.scratch[0][2];
            dest.hipLrx = dest.scratch[1][0]; dest.kneeLrx = dest.scratch[1][1]; dest.footLrx = dest.scratch[1][2];
        } else {
            float[] hipL = dest.scratch[0], hipR = dest.scratch[1];
            GlaceonLocomotion.legRotation(mode, phase, true, clampedMove, verticalVelocity, hipL);
            GlaceonLocomotion.legRotation(mode, phase, false, clampedMove, verticalVelocity, hipR);
            dest.hipLrx = hipL[0]; dest.hipRrx = hipR[0];
            if (!onGround) {
                float fall = Math.max(0f, Math.min(1f, -verticalVelocity / .4f));
                float rise = Math.max(0f, Math.min(1f, verticalVelocity / .4f));
                dest.hipLrx = -8f - 8f * rise + 3f * fall;
                dest.hipRrx = -4f - 3f * rise + 6f * fall;
                dest.kneeLrx = 14f + 12f * rise + 4f * fall;
                dest.kneeRrx = 10f + 7f * rise + 6f * fall;
                dest.footLrx = -dest.hipLrx - dest.kneeLrx;
                dest.footRrx = -dest.hipRrx - dest.kneeRrx;
            }
        }

        // Keep the torso stable so resolved head and action aim do not drift with gait.

        // Tail
        float[] tail1 = dest.scratch[5], tail2 = dest.scratch[6], tail3 = dest.scratch[7];
        GlaceonLocomotion.Mode secondaryMode = mode == GlaceonLocomotion.Mode.LANDING ? GlaceonLocomotion.Mode.NONE : mode;
        GlaceonLocomotion.tailRotation(secondaryMode, phase, clampedMove, verticalVelocity, onGround, tail1);
        // Tail segments cascade: tail2 and tail3 follow tail1 with diminishing amplitude
        tail2[0] = tail1[0] * 0.7f; tail2[1] = tail1[1] * 0.8f; tail2[2] = tail1[2] * 0.7f;
        tail3[0] = tail1[0] * 0.4f; tail3[1] = tail1[1] * 0.5f; tail3[2] = tail1[2] * 0.4f;

        dest.tail1rx = tail1[0]; dest.tail1ry = tail1[1]; dest.tail1rz = tail1[2];
        dest.tail2rx = tail2[0]; dest.tail2ry = tail2[1]; dest.tail2rz = tail2[2];
        dest.tail3rx = tail3[0]; dest.tail3ry = tail3[1]; dest.tail3rz = tail3[2];

        // Ears
        float[] ear1R = dest.scratch[8], ear2R = dest.scratch[9];
        float[] ear1L = dest.scratch[10], ear2L = dest.scratch[11];
        GlaceonLocomotion.earRotation(secondaryMode, phase, clampedMove, verticalVelocity, headYawDeg, headPitchDeg, false, ear1R);
        GlaceonLocomotion.earRotation(secondaryMode, phase, clampedMove, verticalVelocity, headYawDeg, headPitchDeg, false, ear2R);
        GlaceonLocomotion.earRotation(secondaryMode, phase, clampedMove, verticalVelocity, headYawDeg, headPitchDeg, true, ear1L);
        GlaceonLocomotion.earRotation(secondaryMode, phase, clampedMove, verticalVelocity, headYawDeg, headPitchDeg, true, ear2L);

        // Ear segments follow: ear2 follows ear1
        ear2R[0] = ear1R[0] * 0.8f; ear2R[1] = ear1R[1] * 0.9f; ear2R[2] = ear1R[2] * 0.8f;
        ear2L[0] = ear1L[0] * 0.8f; ear2L[1] = ear1L[1] * 0.9f; ear2L[2] = ear1L[2] * 0.8f;

        dest.ear1Rrx = ear1R[0]; dest.ear1Rry = ear1R[1]; dest.ear1Rrz = ear1R[2];
        dest.ear2Rrx = ear2R[0]; dest.ear2Rry = ear2R[1]; dest.ear2Rrz = ear2R[2];
        dest.ear1Lrx = ear1L[0]; dest.ear1Lry = ear1L[1]; dest.ear1Lrz = ear1L[2];
        dest.ear2Lrx = ear2L[0]; dest.ear2Lry = ear2L[1]; dest.ear2Lrz = ear2L[2];

        // Hair
        float[] hair1R = dest.scratch[8], hair2R = dest.scratch[9];
        float[] hair1L = dest.scratch[10], hair2L = dest.scratch[11];
        GlaceonLocomotion.hairRotation(secondaryMode, phase, clampedMove, verticalVelocity, onGround, false, hair1R);
        GlaceonLocomotion.hairRotation(secondaryMode, phase, clampedMove, verticalVelocity, onGround, false, hair2R);
        GlaceonLocomotion.hairRotation(secondaryMode, phase, clampedMove, verticalVelocity, onGround, true, hair1L);
        GlaceonLocomotion.hairRotation(secondaryMode, phase, clampedMove, verticalVelocity, onGround, true, hair2L);

        // Hair segments follow: hair2 follows hair1 with lag
        hair2R[0] = hair1R[0] * 0.6f; hair2R[1] = hair1R[1] * 0.7f; hair2R[2] = hair1R[2] * 0.6f;
        hair2L[0] = hair1L[0] * 0.6f; hair2L[1] = hair1L[1] * 0.7f; hair2L[2] = hair1L[2] * 0.6f;

        dest.hair1Rrx = hair1R[0]; dest.hair1Rry = hair1R[1]; dest.hair1Rrz = hair1R[2];
        dest.hair2Rrx = hair2R[0]; dest.hair2Rry = hair2R[1]; dest.hair2Rrz = hair2R[2];
        dest.hair1Lrx = hair1L[0]; dest.hair1Lry = hair1L[1]; dest.hair1Lrz = hair1L[2];
        dest.hair2Lrx = hair2L[0]; dest.hair2Lry = hair2L[1]; dest.hair2Lrz = hair2L[2];
    }

    private static void legIK(boolean left, float phase, float root, float back,
                              float stride, float lift, float[] out) {
        if (root == 0f && stride == 0f && lift == 0f) {
            java.util.Arrays.fill(out, 0f);
            return;
        }
        double ay = left ? .329184489314 : .334041362490;
        double az = left ? -.0303817536295 : -.0303817489273;
        double by = left ? .333523646621 : .333575485917;
        double bz = left ? .0158709149123 : .0158708494129;
        double q = phase + (left ? Math.PI : 0);
        double ty = ay + by - root - lift * Math.max(0, -Math.sin(q));
        double tz = az + bz - back - stride * Math.cos(q);
        double l1 = Math.hypot(ay, az), l2 = Math.hypot(by, bz);
        double cosine = (ty * ty + tz * tz - l1 * l1 - l2 * l2) / (2 * l1 * l2);
        double knee = Math.acos(Math.max(-1, Math.min(1, cosine))) - (Math.atan2(bz, by) - Math.atan2(az, ay));
        double ry = Math.cos(knee) * by - Math.sin(knee) * bz;
        double rz = Math.sin(knee) * by + Math.cos(knee) * bz;
        double hip = Math.atan2(tz, ty) - Math.atan2(az + rz, ay + ry);
        out[0] = (float) Math.toDegrees(hip);
        out[1] = (float) Math.toDegrees(knee);
        out[2] = -out[0] - out[1];
    }

    public static void fillPreview(GlaceonLocomotion.Mode mode, float progress,
                                   float moveFactor, float verticalVelocity,
                                   float headYawDeg, float headPitchDeg, Pose dest) {
        boolean ground = mode != GlaceonLocomotion.Mode.JUMP_UP
                && mode != GlaceonLocomotion.Mode.JUMP_FALL && mode != GlaceonLocomotion.Mode.AIRBORNE;
        fill(mode, progress * 6.2831855f, 0f, moveFactor, verticalVelocity, ground,
                mode == GlaceonLocomotion.Mode.SPRINT, mode == GlaceonLocomotion.Mode.SNEAK,
                moveFactor, headYawDeg, headPitchDeg,
                mode == GlaceonLocomotion.Mode.LANDING ? Math.max(0f, (progress - .8f)) : 1f, dest);
    }
}
