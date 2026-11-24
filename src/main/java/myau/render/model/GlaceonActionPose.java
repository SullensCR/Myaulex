package myau.render.model;

/**
 * Pure arm kinematics for Milestone C actions.
 *
 * <p>Each arm joint (shoulder {@code upperArm}, elbow {@code lowerArm},
 * wrist {@code hand}) receives an extra rotation expressed in
 * <em>model space</em> (face +Z, up +Y, left +X) as Euler degrees
 * (rx about +X, ry about +Y, rz about +Z) applied as
 * {@code Ry * Rx * Rz}. Negative rx raises the hanging arm forward
 * (the same sense as vanilla {@code ModelBiped} bow aim at -90 degrees).
 * Positive rz rolls the right arm across the body toward the left;
 * positive ry turns the arm toward the character's left. {@link GlaceonMesh}
 * conjugates each joint's extra rotation by that joint's rest world
 * basis ({@code W^-1 * R_model * W}), exactly like
 * {@link GlaceonHead}, so imported tilted bone axes never roll the arm.
 * Head look stays on the neck/head joints and is independent of these
 * values except that bow aim and eat/drink contact follow the head.</p>
 *
 * <p>Every transient ({@code SWING/BREAK/PLACE/THROW/BOW_RELEASE})
 * returns exactly to neutral at progress 0 and 1. Sustained holds
 * ({@code BLOCK/EAT/DRINK/BOW_DRAW}) ramp in with progress and hold;
 * returning to idle is a kind change performed by
 * {@link GlaceonAction#resolve}, not a progress endpoint, so world use
 * state never leaves a stale hold. Caller reuses one {@link ArmPose};
 * there is no per-frame allocation in the production path.</p>
 */
public final class GlaceonActionPose {
    /** Reusable per-frame Euler extras (degrees, model space). */
    public static final class ArmPose {
        public float shoulderRrx, shoulderRry, shoulderRrz;
        public float elbowRrx, elbowRry, elbowRrz;
        public float wristRrx, wristRry, wristRrz;
        public float shoulderLrx, shoulderLry, shoulderLrz;
        public float elbowLrx, elbowLry, elbowLrz;
        public float wristLrx, wristLry, wristLrz;

        public void resetZero() {
            shoulderRrx = shoulderRry = shoulderRrz = 0f;
            elbowRrx = elbowRry = elbowRrz = 0f;
            wristRrx = wristRry = wristRrz = 0f;
            shoulderLrx = shoulderLry = shoulderLrz = 0f;
            elbowLrx = elbowLry = elbowLrz = 0f;
            wristLrx = wristLry = wristLrz = 0f;
        }

        public float maxAbs() {
            float max = 0f;
            max = Math.max(max, Math.abs(shoulderRrx));
            max = Math.max(max, Math.abs(shoulderRry));
            max = Math.max(max, Math.abs(shoulderRrz));
            max = Math.max(max, Math.abs(elbowRrx));
            max = Math.max(max, Math.abs(elbowRry));
            max = Math.max(max, Math.abs(elbowRrz));
            max = Math.max(max, Math.abs(wristRrx));
            max = Math.max(max, Math.abs(wristRry));
            max = Math.max(max, Math.abs(wristRrz));
            max = Math.max(max, Math.abs(shoulderLrx));
            max = Math.max(max, Math.abs(shoulderLry));
            max = Math.max(max, Math.abs(shoulderLrz));
            max = Math.max(max, Math.abs(elbowLrx));
            max = Math.max(max, Math.abs(elbowLry));
            max = Math.max(max, Math.abs(elbowLrz));
            max = Math.max(max, Math.abs(wristLrx));
            max = Math.max(max, Math.abs(wristLry));
            max = Math.max(max, Math.abs(wristLrz));
            return max;
        }
    }

    private GlaceonActionPose() { }

    /**
     * Sustained-use entry factor for holds: ramps in over the first
     * 15% of progress and then holds. Used so a freshly started use
     * eases into its hold instead of snapping.
     */
    public static float holdRamp(float progress) {
        if (!Float.isFinite(progress)) throw new IllegalArgumentException("Action progress must be finite");
        float p = Math.max(0f, Math.min(1f, progress));
        if (p >= 1f) return 1f;
        float t = Math.min(1f, p / 0.15f);
        return t * t * (3f - 2f * t);
    }

    /**
     * Fill {@code dest} with the extra rotation for one action pose.
     *
     * @param kind action kind
     * @param progress action phase in [0,1]
     * @param moveFactor 0 stationary, 1 moving; scales transient amplitude
     * @param headYawDeg look yaw (degrees) for bow aim only
     * @param headPitchDeg look pitch (degrees) for bow aim only
     * @param limbPhaseRad gait phase in radians for moving sway
     */
    public static void fill(GlaceonAction.Kind kind, float progress, float moveFactor,
                            float headYawDeg, float headPitchDeg, float limbPhaseRad, ArmPose dest) {
        if (kind == null) throw new IllegalArgumentException("Action kind must not be null");
        if (!Float.isFinite(progress)) throw new IllegalArgumentException("Action progress must be finite");
        if (!Float.isFinite(moveFactor)) throw new IllegalArgumentException("Move factor must be finite");
        if (!Float.isFinite(headYawDeg) || !Float.isFinite(headPitchDeg) || !Float.isFinite(limbPhaseRad)) {
            throw new IllegalArgumentException("Look and limb phase must be finite");
        }
        if (dest == null) throw new IllegalArgumentException("Destination pose must not be null");
        dest.resetZero();
        float p = Math.max(0f, Math.min(1f, progress));
        float move = Math.max(0f, Math.min(1f, moveFactor));
        switch (kind) {
            case IDLE -> { }
            case SWING -> swing(p, move, dest);
            case BREAK -> breakPose(p, move, dest);
            case PLACE -> placePose(p, move, dest);
            case THROW -> throwPose(p, move, dest);
            case BOW_RELEASE -> fillBowRelease(p, move, 1f, headYawDeg, headPitchDeg, limbPhaseRad, dest);
            case BOW_DRAW -> bowDrawPose(p, move, headYawDeg, headPitchDeg, limbPhaseRad, dest);
            case BLOCK -> blockPose(p, move, dest);
            case EAT -> eatPose(p, move, headYawDeg, headPitchDeg, dest, false);
            case DRINK -> eatPose(p, move, headYawDeg, headPitchDeg, dest, true);
        }
    }

    /**
     * Bow-release followthrough from the captured release-start pose.
     * At progress 0 this returns exactly the draw pose at
     * {@code startDraw}/{@code startYaw}/{@code startPitch}; at progress 1
     * it returns neutral. Used by the world path with the captured
     * draw/aim; the preview's fixed-camera {@code bowrelease} track
     * assumes a full-draw start at the static look.
     */
    public static void fillBowRelease(float progress, float moveFactor, float startDraw,
            float startYawDeg, float startPitchDeg, float limbPhaseRad, ArmPose dest) {
        if (!Float.isFinite(progress)) throw new IllegalArgumentException("Action progress must be finite");
        if (!Float.isFinite(moveFactor)) throw new IllegalArgumentException("Move factor must be finite");
        if (!Float.isFinite(startDraw) || !Float.isFinite(startYawDeg) || !Float.isFinite(startPitchDeg)
                || !Float.isFinite(limbPhaseRad)) {
            throw new IllegalArgumentException("Bow release context must be finite");
        }
        if (dest == null) throw new IllegalArgumentException("Destination pose must not be null");
        dest.resetZero();
        float p = Math.max(0f, Math.min(1f, progress));
        float move = Math.max(0f, Math.min(1f, moveFactor));
        float draw = Math.max(0f, Math.min(1f, startDraw));
        bowDrawPose(draw, move, startYawDeg, startPitchDeg, limbPhaseRad, dest);
        float sShoulderRrx = dest.shoulderRrx;
        float sShoulderRry = dest.shoulderRry;
        float sShoulderRrz = dest.shoulderRrz;
        float sElbowRrx = dest.elbowRrx;
        float sElbowRry = dest.elbowRry;
        float sElbowRrz = dest.elbowRrz;
        float sWristRrx = dest.wristRrx;
        float sWristRry = dest.wristRry;
        float sWristRrz = dest.wristRrz;
        float sShoulderLrx = dest.shoulderLrx;
        float sShoulderLry = dest.shoulderLry;
        float sShoulderLrz = dest.shoulderLrz;
        float sElbowLrx = dest.elbowLrx;
        float sElbowLry = dest.elbowLry;
        float sElbowLrz = dest.elbowLrz;
        float sWristLrx = dest.wristLrx;
        float sWristLry = dest.wristLry;
        float sWristLrz = dest.wristLrz;
        if (p <= 0f) {
            dest.shoulderRrx = sShoulderRrx;
            dest.shoulderRry = sShoulderRry;
            dest.shoulderRrz = sShoulderRrz;
            dest.elbowRrx = sElbowRrx;
            dest.elbowRry = sElbowRry;
            dest.elbowRrz = sElbowRrz;
            dest.wristRrx = sWristRrx;
            dest.wristRry = sWristRry;
            dest.wristRrz = sWristRrz;
            dest.shoulderLrx = sShoulderLrx;
            dest.shoulderLry = sShoulderLry;
            dest.shoulderLrz = sShoulderLrz;
            dest.elbowLrx = sElbowLrx;
            dest.elbowLry = sElbowLry;
            dest.elbowLrz = sElbowLrz;
            dest.wristLrx = sWristLrx;
            dest.wristLry = sWristLry;
            dest.wristLrz = sWristLrz;
            return;
        }
        if (p >= 1f) { dest.resetZero(); return; }
        float axisFade = 1f - p * p * (3f - 2f * p);
        dest.elbowRry = sElbowRry * axisFade;
        dest.elbowRrz = sElbowRrz * axisFade;
        dest.elbowLry = sElbowLry * axisFade;
        dest.elbowLrz = sElbowLrz * axisFade;
        // Recoil (0.3) and mid (0.65) waypoints derived from the start
        // so partial draws follow through proportionally.
        float rShoulderRrx = sShoulderRrx - 14f;
        float rShoulderRry = sShoulderRry;
        float rShoulderRrz = sShoulderRrz;
        float rElbowRrx = sElbowRrx + 22f;
        float rWristRrx = sWristRrx + 8f;
        float rWristRry = sWristRry - 10f;
        float rShoulderLrx = sShoulderLrx + 8f;
        float rShoulderLry = sShoulderLry - 6f;
        float rElbowLrx = sElbowLrx * 0.45f;
        float rWristLrx = sWristLrx * 0.5f;
        float rWristLry = sWristLry * 0.5f;
        float mShoulderRrx = sShoulderRrx * 0.35f;
        float mShoulderRry = sShoulderRry * 0.35f;
        float mShoulderRrz = sShoulderRrz * 0.35f;
        float mElbowRrx = sElbowRrx * 0.35f;
        float mWristRrx = sWristRrx * 0.35f;
        float mWristRry = sWristRry * 0.35f;
        float mShoulderLrx = sShoulderLrx * 0.35f;
        float mShoulderLry = sShoulderLry * 0.35f;
        float mShoulderLrz = sShoulderLrz * 0.35f;
        float mElbowLrx = sElbowLrx * 0.35f;
        float mWristLrx = sWristLrx * 0.35f;
        float mWristLry = sWristLry * 0.35f;
        float mWristLrz = sWristLrz * 0.35f;
        if (p <= 0.3f) {
            float t = p / 0.3f;
            float e = t * t * (3f - 2f * t);
            dest.shoulderRrx = sShoulderRrx + (rShoulderRrx - sShoulderRrx) * e;
            dest.shoulderRry = sShoulderRry + (rShoulderRry - sShoulderRry) * e;
            dest.shoulderRrz = sShoulderRrz + (rShoulderRrz - sShoulderRrz) * e;
            dest.elbowRrx = sElbowRrx + (rElbowRrx - sElbowRrx) * e;
            dest.wristRrx = sWristRrx + (rWristRrx - sWristRrx) * e;
            dest.wristRry = sWristRry + (rWristRry - sWristRry) * e;
            dest.shoulderLrx = sShoulderLrx + (rShoulderLrx - sShoulderLrx) * e;
            dest.shoulderLry = sShoulderLry + (rShoulderLry - sShoulderLry) * e;
            dest.shoulderLrz = sShoulderLrz;
            dest.elbowLrx = sElbowLrx + (rElbowLrx - sElbowLrx) * e;
            dest.wristLrx = sWristLrx + (rWristLrx - sWristLrx) * e;
            dest.wristLry = sWristLry + (rWristLry - sWristLry) * e;
            dest.wristLrz = sWristLrz;
        } else if (p <= 0.65f) {
            float t = (p - 0.3f) / 0.35f;
            float e = t * t * (3f - 2f * t);
            dest.shoulderRrx = rShoulderRrx + (mShoulderRrx - rShoulderRrx) * e;
            dest.shoulderRry = rShoulderRry + (mShoulderRry - rShoulderRry) * e;
            dest.shoulderRrz = rShoulderRrz + (mShoulderRrz - rShoulderRrz) * e;
            dest.elbowRrx = rElbowRrx + (mElbowRrx - rElbowRrx) * e;
            dest.wristRrx = rWristRrx + (mWristRrx - rWristRrx) * e;
            dest.wristRry = rWristRry + (mWristRry - rWristRry) * e;
            dest.shoulderLrx = rShoulderLrx + (mShoulderLrx - rShoulderLrx) * e;
            dest.shoulderLry = rShoulderLry + (mShoulderLry - rShoulderLry) * e;
            dest.shoulderLrz = sShoulderLrz + (mShoulderLrz - sShoulderLrz) * e;
            dest.elbowLrx = rElbowLrx + (mElbowLrx - rElbowLrx) * e;
            dest.wristLrx = rWristLrx + (mWristLrx - rWristLrx) * e;
            dest.wristLry = rWristLry + (mWristLry - rWristLry) * e;
            dest.wristLrz = sWristLrz + (mWristLrz - sWristLrz) * e;
        } else {
            float t = (p - 0.65f) / 0.35f;
            float e = t * t * (3f - 2f * t);
            dest.shoulderRrx = mShoulderRrx + (0f - mShoulderRrx) * e;
            dest.shoulderRry = mShoulderRry + (0f - mShoulderRry) * e;
            dest.shoulderRrz = mShoulderRrz + (0f - mShoulderRrz) * e;
            dest.elbowRrx = mElbowRrx + (0f - mElbowRrx) * e;
            dest.wristRrx = mWristRrx + (0f - mWristRrx) * e;
            dest.wristRry = mWristRry + (0f - mWristRry) * e;
            dest.shoulderLrx = mShoulderLrx + (0f - mShoulderLrx) * e;
            dest.shoulderLry = mShoulderLry + (0f - mShoulderLry) * e;
            dest.shoulderLrz = mShoulderLrz + (0f - mShoulderLrz) * e;
            dest.elbowLrx = mElbowLrx + (0f - mElbowLrx) * e;
            dest.wristLrx = mWristLrx + (0f - mWristLrx) * e;
            dest.wristLry = mWristLry + (0f - mWristLry) * e;
            dest.wristLrz = mWristLrz + (0f - mWristLrz) * e;
        }
    }

    // --- Transient keys (precomputed once; no per-frame allocation) ---------
    // Columns: p, shoulderR(rx,ry,rz), elbowR(rx,ry,rz), wristR(rx,ry,rz),
    //          shoulderL(rx,ry,rz), elbowL(rx,ry,rz), wristL(rx,ry,rz).
    private static final float[][] SWING_KEYS = {
            {0f,    0, 0, 0,  0, 0, 0,  0, 0, 0,        0, 0, 0,  0, 0, 0,  0, 0, 0},
            {0.18f, 25, 0, 0,  30, 0, 0,  -8, 0, -5,    -5, 5, 0,  -10, 0, 0,  0, 0, 0},
            {0.45f, -115, 8, -8,  -10, 0, 0,  -15, 0, -10,  -12, 10, 0,  -18, 0, 0,  0, 0, 0},
            {0.7f,  -55, 4, -4,  -4, 0, 0,  -8, 0, -5,    -6, 5, 0,  -8, 0, 0,  0, 0, 0},
            {1f,    0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0}};

    private static final float[][] BREAK_KEYS = {
            {0f,    0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0},
            {0.25f, 12, 0, 0,  20, 0, 0,  -5, 0, 0,   -8, 4, 0,  -14, 0, 0,  0, 0, 0},
            {0.5f,  -70, 6, -10,  -25, 0, 0,  -25, 0, 0,  -22, 6, 0,  -32, 0, 0,  0, 0, 0},
            {0.75f, -30, 3, -5,  -12, 0, 0,  -12, 0, 0,   -10, 3, 0,  -16, 0, 0,  0, 0, 0},
            {1f,    0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0}};

    private static final float[][] PLACE_KEYS = {
            {0f,    0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0},
            {0.3f,  8, 0, 0,  10, 0, 0,  0, 0, 0,   -3, 0, 0,  -5, 0, 0,  0, 0, 0},
            {0.55f, -35, 0, 0,  -30, 0, 0,  -5, 0, 0,   -18, 0, 0,  -20, 0, 0,  0, 0, 0},
            {0.8f,  -18, 0, 0,  -12, 0, 0,  0, 0, 0,   -8, 0, 0,  -8, 0, 0,  0, 0, 0},
            {1f,    0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0}};

    private static final float[][] THROW_KEYS = {
            {0f,    0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0},
            {0.22f, 32, 0, -15,  -40, 0, 0,  20, 0, 0,  18, -10, -10,  -20, 0, 0,  0, 0, 0},
            {0.38f, -88, 10, 10,  10, 0, 0,  -30, 0, 0,   -12, 8, 5,  -6, 0, 0,  0, 0, 0},
            {0.6f,  -48, 5, 5,  -18, 0, 0,  -14, 0, 0,   -6, 4, 0,  -10, 0, 0,  0, 0, 0},
            {1f,    0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0,  0, 0, 0}};

    private static float[][] swingKeys() { return SWING_KEYS; }

    private static float[][] breakKeys() { return BREAK_KEYS; }

    private static float[][] placeKeys() { return PLACE_KEYS; }

    private static float[][] throwKeys() { return THROW_KEYS; }

    // --- Sustained holds ------------------------------------------------
    private static void blockPose(float progress, float move, ArmPose dest) {
        float ramp = holdRamp(progress);
        float scale = (1f - 0.05f * move) * ramp;
        // Micro-brace so a held block reads alive in preview loops;
        // world progress is held at 1, where the sine vanishes.
        float brace = (float) Math.sin(progress * 2f * (float) Math.PI) * 1.2f * ramp;
        dest.shoulderRrx = -25f * scale + brace;
        dest.shoulderRrz = 35f * scale;
        dest.elbowRrx = -95f * scale;
        dest.wristRry = 35f * scale;
        dest.wristRrz = 10f * scale;
        dest.shoulderLrx = -35f * scale - brace;
        dest.shoulderLrz = -20f * scale;
        dest.elbowLrx = -70f * scale;
        dest.wristLry = -10f * scale;
    }

    private static void bowDrawPose(float progress, float move, float headYaw, float headPitch, float limbPhase, ArmPose dest) {
        // `progress` here is the normalized draw fraction (helpers
        // pass it through holdRamp for the initial raise).
        float draw = Math.max(0f, Math.min(1f, progress));
        float raise = holdRamp(progress);
        float scale = (1f - 0.05f * move);
        float aimRx = -80.07f * scale;
        float aimRy = headYaw * 0.5f;
        float sway = move * 2.5f * (float) Math.sin(limbPhase);
        // Right (bow-support) arm: steady, extended, grips the bow.
        dest.shoulderRrx = (aimRx + headPitch) * raise;
        dest.shoulderRry = (aimRy - 1.27f + sway) * raise;
        dest.shoulderRrz = (-2.18f) * raise;
        dest.elbowRrx = (-12.32f) * raise;
        dest.elbowRry = 5.74f * raise;
        dest.elbowRrz = 10.28f * raise;
        dest.wristRrx = (-6f) * raise;
        dest.wristRry = (12f) * raise;
        // Left (draw) arm: elbow deeply bends to pull the string back
        // toward the cheek as draw increases.
        dest.shoulderLrx = ((-91.45f + 1.15f * draw) * scale + headPitch) * raise;
        dest.shoulderLry = (aimRy + 11.61f + 17.23f * draw - sway) * raise;
        dest.shoulderLrz = (10.86f + 17.68f * draw) * raise;
        dest.elbowLrx = (-27.13f - draw * 69.90f) * raise;
        dest.elbowLry = (-53.99f + 11.47f * draw) * raise;
        dest.elbowLrz = (-32.15f - 14.26f * draw) * raise;
        dest.wristLrx = (-10f - draw * 25f) * raise;
        dest.wristLry = (-20f) * raise;
        dest.wristLrz = (-10f) * raise;
    }

    private static void eatPose(float progress, float move, float headYaw, float headPitch, ArmPose dest, boolean drink) {
        float ramp = holdRamp(progress);
        float scale = (1f - 0.05f * move) * ramp;
        float bob = progress > 0.2f ? (float) Math.sin(progress * 2f * (float) Math.PI) * 2.5f * scale : 0f;
        // Hand stays in contact with the mouth under head look:
        // pitch follows the mouth vertically, yaw follows it sideways.
        float headPitchFollow = headPitch * 0.35f * ramp;
        float headYawFollow = headYaw * 0.25f * ramp;
        if (drink) {
            dest.shoulderRrx = -25f * scale + bob + headPitchFollow;
            dest.shoulderRry = headYawFollow;
            dest.elbowRrx = -100f * scale + headPitch * 0.25f * ramp;
            dest.wristRrx = 15f * scale;
            dest.wristRrz = -35f * scale;
        } else {
            dest.shoulderRrx = -20f * scale + bob + headPitchFollow;
            dest.shoulderRry = headYawFollow;
            dest.elbowRrx = -110f * scale + headPitch * 0.25f * ramp;
            dest.wristRrx = 10f * scale;
            dest.wristRry = 15f * scale;
            dest.wristRrz = -10f * scale;
        }
        dest.shoulderLrx = -10f * scale;
        dest.elbowLrx = -20f * scale;
    }

    // --- Transients -----------------------------------------------------
    private static void swing(float p, float move, ArmPose dest) {
        sampleKeys(SWING_KEYS, p, 1f - 0.12f * move, dest);
    }

    private static void breakPose(float p, float move, ArmPose dest) {
        sampleKeys(BREAK_KEYS, p, 1f - 0.12f * move, dest);
    }

    private static void placePose(float p, float move, ArmPose dest) {
        sampleKeys(PLACE_KEYS, p, 1f - 0.12f * move, dest);
    }

    private static void throwPose(float p, float move, ArmPose dest) {
        sampleKeys(THROW_KEYS, p, 1f - 0.12f * move, dest);
    }

    private static void sampleKeys(float[][] keys, float p, float amplitude, ArmPose dest) {
        int from = 0;
        int to = keys.length - 1;
        for (int i = 1; i < keys.length; i++) {
            if (p <= keys[i][0]) {
                from = i - 1;
                to = i;
                break;
            }
        }
        float[] a = keys[from];
        float[] b = keys[to];
        float span = b[0] - a[0];
        float t = span <= 0f ? 0f : (p - a[0]) / span;
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        // Smoothstep eases the chop so peak velocity reads as a strike,
        // not a linear ramp (HeadLookMotion uses the same easing).
        float eased = t * t * (3f - 2f * t);
        dest.shoulderRrx = (a[1] + (b[1] - a[1]) * eased) * amplitude;
        dest.shoulderRry = (a[2] + (b[2] - a[2]) * eased) * amplitude;
        dest.shoulderRrz = (a[3] + (b[3] - a[3]) * eased) * amplitude;
        dest.elbowRrx = (a[4] + (b[4] - a[4]) * eased) * amplitude;
        dest.elbowRry = (a[5] + (b[5] - a[5]) * eased) * amplitude;
        dest.elbowRrz = (a[6] + (b[6] - a[6]) * eased) * amplitude;
        dest.wristRrx = (a[7] + (b[7] - a[7]) * eased) * amplitude;
        dest.wristRry = (a[8] + (b[8] - a[8]) * eased) * amplitude;
        dest.wristRrz = (a[9] + (b[9] - a[9]) * eased) * amplitude;
        dest.shoulderLrx = (a[10] + (b[10] - a[10]) * eased) * amplitude;
        dest.shoulderLry = (a[11] + (b[11] - a[11]) * eased) * amplitude;
        dest.shoulderLrz = (a[12] + (b[12] - a[12]) * eased) * amplitude;
        dest.elbowLrx = (a[13] + (b[13] - a[13]) * eased) * amplitude;
        dest.elbowLry = (a[14] + (b[14] - a[14]) * eased) * amplitude;
        dest.elbowLrz = (a[15] + (b[15] - a[15]) * eased) * amplitude;
        dest.wristLrx = (a[16] + (b[16] - a[16]) * eased) * amplitude;
        dest.wristLry = (a[17] + (b[17] - a[17]) * eased) * amplitude;
        dest.wristLrz = (a[18] + (b[18] - a[18]) * eased) * amplitude;
    }
}
