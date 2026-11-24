package myau.render.model;

/**
 * Milestone C action layer: resolving vanilla 1.8.9 action state to a
 * cosmetic third-person/inventory pose.
 *
 * <p>Resolution is pure and rendering-free so headless tests can prove
 * priority, progress mapping, transitions, and reset behavior without a
 * GL context. World integration reads only live vanilla state already
 * present at render time:</p>
 * <ul>
 *   <li>Sustained item use: {@code EntityPlayer.isUsingItem()} plus the
 *       held stack's {@code EnumAction} and the existing
 *       {@code getItemInUseDuration()/getMaxItemUseDuration()} progress.
 *       Bow pull uses the same 20-tick window as {@code ItemBow} and the
 *       vanilla {@code RenderItem} {@code bow_pulling} stages.</li>
 *   <li>Swing: {@code EntityLivingBase.isSwingInProgress} and the
 *       partial-tick interpolated {@code ModelBase.swingProgress} set by
 *       {@code RendererLivingEntity}.</li>
 *   <li>Block breaking (survival): {@code PlayerControllerMP.getIsHittingBlock()}
 *       plus the swing phase, which vanilla restarts every half-swing
 *       while the key is held. Creative one-shot breaks present as the
 *       generic swing because they set no {@code isHittingBlock} state.</li>
 *   <li>Place, throwable, and bow-release transients: vanilla keeps no
 *       per-entity state for them (placement is a swing, throwables have
 *       neither a swing nor an item-use state), so a narrow cosmetic-only
 *       ledger records their start tick, pre-use hotbar slot/held stack
 *       identity, and owning player. Switching slots, switching to a
 *       different stack in the same slot, switching the player, death,
 *       item-use overlap, and expiry all cancel the transient at render
 *       time so poses cannot stick or bleed between entities or scopes.
 *       The ledger sends no packets and changes no game control state.</li>
 * </ul>
 *
 * <p>Priority is sustained use, then transients, then breaking, then the
 * generic swing, then idle. While any item is in use the swing branch is
 * suppressed, matching vanilla first-person behavior (the controller
 * consumes attack pulses during use) and the existing {@code ModelBiped}
 * {@code heldItemRight/aimedBow} precedence. Moving variants scale the
 * transient amplitude through {@code moveFactor}; full locomotion
 * (walk/sprint/jump/sneak legs, ears/hair/tail physics) remains
 * Milestone D and is not animated here.</p>
 *
 * <p>Progress uses the render partial-tick fraction ({@code ticksExisted + partialTicks})
 * so throw/release/bow/consumable poses interpolate smoothly within one
 * tick, matching the preview's explicit-time sampling. The production
 * {@code GlaceonModel.resolveWorld} calls {@link #resolveInto} with a
 * reusable holder instead of allocating {@link Snapshot}/{@link Pose}
 * records per frame; {@link #resolve} remains for headless tests.</p>
 */
public final class GlaceonAction {
    public enum Kind {
        IDLE,
        SWING,
        BREAK,
        PLACE,
        THROW,
        BOW_RELEASE,
        BOW_DRAW,
        BLOCK,
        EAT,
        DRINK
    }

    /** Tick length of the cosmetic throw transient. */
    public static final int THROW_TICKS = 7;
    /** Tick length of the cosmetic bow-release recoil. */
    public static final int BOW_RELEASE_TICKS = 4;
    /** Ticks of bow draw that cap the pull (mirrors ItemBow power curve). */
    public static final int BOW_FULL_DRAW_TICKS = 20;

    /** Cosmetic-only transient slot for one model instance. */
    public static final class Transient {
        public final Kind kind;
        public final int startTicksExisted;
        private float renderStart = Float.NaN;
        private boolean awaitWorldRender;
        public final Object owner;
        /** Hotbar slot at record time (0..8), or -1 if unknown. */
        public final int slot;
        /** Pre-use held stack identity at record time (ItemStack object, or null). */
        public final Object stack;
        public final int durationTicks;
        /** Bow-release start context (full draw / neutral aim by default). */
        public final float bowDraw;
        public final float bowAimYawDeg;
        public final float bowAimPitchDeg;
        /**
         * Latched world draw context: {@code moveFactor} and gait phase
         * from the last world-rendered draw frame, so the first release
         * frame reconstructs the exact drawn pose even when movement or
         * gait changed between the last draw frame and the first release
         * frame. Defaults (0,0) for non-bow transients.
         */
        public final float bowMoveFactor;
        public final float bowLimbPhaseRad;
        /**
         * Whether the successful use consumed the last item, leaving the
         * slot empty. Only then does an emptied hand in the same slot
         * continue the transient; a manual drop of a remaining stack (or
         * any other empty-hand transition) cancels it.
         */
        public final boolean consumedLast;

        public Transient(Kind kind, int startTicksExisted, Object owner, int slot, Object stack, int durationTicks) {
            this(kind, startTicksExisted, owner, slot, stack, durationTicks, 1f, 0f, 0f);
        }

        public Transient(Kind kind, int startTicksExisted, Object owner, int slot, Object stack,
                int durationTicks, float bowDraw, float bowAimYawDeg, float bowAimPitchDeg) {
            this(kind, startTicksExisted, owner, slot, stack, durationTicks,
                    bowDraw, bowAimYawDeg, bowAimPitchDeg, 0f, 0f, false);
        }

        public Transient(Kind kind, int startTicksExisted, Object owner, int slot, Object stack,
                int durationTicks, float bowDraw, float bowAimYawDeg, float bowAimPitchDeg,
                float bowMoveFactor, float bowLimbPhaseRad, boolean consumedLast) {
            if (kind != Kind.PLACE && kind != Kind.THROW && kind != Kind.BOW_RELEASE) {
                throw new IllegalArgumentException("Only transients use the tick ledger");
            }
            if (durationTicks <= 0) throw new IllegalArgumentException("Transient duration must be positive");
            if (!Float.isFinite(bowDraw) || !Float.isFinite(bowAimYawDeg) || !Float.isFinite(bowAimPitchDeg)
                    || !Float.isFinite(bowMoveFactor) || !Float.isFinite(bowLimbPhaseRad)) {
                throw new IllegalArgumentException("Bow release context must be finite");
            }
            this.kind = kind;
            this.startTicksExisted = startTicksExisted;
            this.owner = owner;
            this.slot = slot;
            this.stack = stack;
            this.durationTicks = durationTicks;
            this.bowDraw = Math.max(0f, Math.min(1f, bowDraw));
            this.bowAimYawDeg = bowAimYawDeg;
            this.bowAimPitchDeg = bowAimPitchDeg;
            this.bowMoveFactor = Math.max(0f, Math.min(1f, bowMoveFactor));
            this.bowLimbPhaseRad = bowLimbPhaseRad;
            this.consumedLast = consumedLast;
        }

        void awaitWorldRender() { awaitWorldRender = true; }

        void startWorldRender(float time) {
            if (awaitWorldRender && Float.isNaN(renderStart) && !expiredAt(time)) renderStart = time;
        }

        private float origin() { return awaitWorldRender ? renderStart : startTicksExisted; }

        public float progressAt(int ticksExisted) {
            return progressAt((float) ticksExisted);
        }

        /** Progress from a fractional tick time ({@code ticksExisted + partialTicks}). */
        public float progressAt(float ticksFloat) {
            float progress = (ticksFloat - origin()) / (float) durationTicks;
            if (Float.isNaN(progress)) return 0f;
            if (progress < 0f) return 0f;
            if (progress > 1f) return 1f;
            return progress;
        }

        public boolean expiredAt(int ticksExisted) {
            return expiredAt((float) ticksExisted);
        }

        public boolean expiredAt(float ticksFloat) {
            float expiryOrigin = Float.isNaN(origin()) ? startTicksExisted : origin();
            return ticksFloat - expiryOrigin >= durationTicks || ticksFloat < expiryOrigin;
        }
    }

    /**
     * Live snapshot of the vanilla state the resolver reads. Fields are
     * copies; the resolver never mutates game state. {@code useProgress}
     * and {@code bowDraw} are already normalized fractions in [0,1] that
     * include the render partial-tick fraction. {@code partialTicks} is the
     * 0..1 render fraction used for transient progress. {@code heldSlot} /
     * {@code heldStack} are the current hotbar slot and held stack identity
     * used for transient cancellation; {@code heldItem} is retained for
     * diagnostics but slot/stack identity decides cancellation.
     */
    public record Snapshot(
            boolean swingActive,
            float swingProgress,
            boolean hittingBlock,
            float breakDamage,
            boolean usingItem,
            boolean blockUse,
            boolean bowUse,
            boolean eatUse,
            boolean drinkUse,
            float useProgress,
            float bowDraw,
            Transient activeTransient,
            int ticksExisted,
            Object activeOwner,
            Object heldItem,
            boolean holding,
            boolean dead,
            float moveFactor,
            float partialTicks,
            int heldSlot,
            Object heldStack) {
        public Snapshot {
            if (!Float.isFinite(swingProgress)) throw new IllegalArgumentException("Swing progress must be finite");
            if (!Float.isFinite(breakDamage)) throw new IllegalArgumentException("Break damage must be finite");
            if (!Float.isFinite(useProgress)) throw new IllegalArgumentException("Use progress must be finite");
            if (!Float.isFinite(bowDraw)) throw new IllegalArgumentException("Bow draw must be finite");
            if (!Float.isFinite(moveFactor)) throw new IllegalArgumentException("Move factor must be finite");
            if (!Float.isFinite(partialTicks)) throw new IllegalArgumentException("Partial ticks must be finite");
        }
    }

    /** Resolved cosmetic pose: kind, progress in [0,1], movement scaling. */
    public record Pose(Kind kind, float progress, float moveFactor, boolean holding,
            float bowStartDraw, float bowStartYawDeg, float bowStartPitchDeg,
            float bowStartMoveFactor, float bowStartLimbPhaseRad) {
        public Pose {
            if (kind == null) throw new IllegalArgumentException("Action kind must not be null");
            if (!Float.isFinite(progress)) throw new IllegalArgumentException("Action progress must be finite");
            if (!Float.isFinite(moveFactor)) throw new IllegalArgumentException("Move factor must be finite");
            if (!Float.isFinite(bowStartDraw) || !Float.isFinite(bowStartYawDeg)
                    || !Float.isFinite(bowStartPitchDeg)
                    || !Float.isFinite(bowStartMoveFactor) || !Float.isFinite(bowStartLimbPhaseRad)) {
                throw new IllegalArgumentException("Bow release context must be finite");
            }
        }
        public Pose(Kind kind, float progress, float moveFactor, boolean holding,
                float bowStartDraw, float bowStartYawDeg, float bowStartPitchDeg) {
            this(kind, progress, moveFactor, holding, bowStartDraw, bowStartYawDeg, bowStartPitchDeg, 0f, 0f);
        }
        public static Pose idle(boolean holding) {
            return new Pose(Kind.IDLE, 0f, 0f, holding, 0f, 0f, 0f, 0f, 0f);
        }
    }

    /** Reusable resolved pose for the per-frame production path (no allocation). */
    public static final class ReusablePose {
        public Kind kind = Kind.IDLE;
        public float progress;
        public float moveFactor;
        public boolean holding;
        public float bowStartDraw;
        public float bowStartYawDeg;
        public float bowStartPitchDeg;
        public float bowStartMoveFactor;
        public float bowStartLimbPhaseRad;

        public void reset() {
            kind = Kind.IDLE;
            progress = 0f;
            moveFactor = 0f;
            holding = false;
            bowStartDraw = 0f;
            bowStartYawDeg = 0f;
            bowStartPitchDeg = 0f;
            bowStartMoveFactor = 0f;
            bowStartLimbPhaseRad = 0f;
        }
    }

    private GlaceonAction() { }

    public static float clamp01(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Value must be finite");
        return Math.max(0f, Math.min(1f, value));
    }

    /**
     * Whether a latched transient still applies at the given fractional tick
     * time. Slot/stack identity decides continuity: the same slot with the
     * same stack object extends; an emptied hand in the same slot extends
     * only when the successful use consumed the last item
     * ({@link Transient#consumedLast}); a manual drop of a remaining stack,
     * a different slot, or a different stack object in the same slot
     * cancels.
     */
    static boolean transientActive(Transient latched, float ticksFloat, Object activeOwner,
            int heldSlot, Object heldStack) {
        if (latched == null) return false;
        if (latched.expiredAt(ticksFloat)) return false;
        if (latched.owner != activeOwner) return false;
        if (latched.slot >= 0) {
            if (latched.slot != heldSlot) return false;
            if (latched.stack == heldStack) return true;
            if (heldStack == null && latched.stack != null && latched.consumedLast) return true;
            return false;
        }
        // Legacy without slot (never used by production hooks): item identity.
        return latched.stack == heldStack;
    }

    /** Allocation-free core shared by the test path and the production hotpath. */
    public static void resolveInto(boolean swingActive, float swingProgress, boolean hittingBlock,
            float breakDamage, boolean usingItem, boolean blockUse, boolean bowUse, boolean eatUse,
            boolean drinkUse, float useProgress, float bowDraw, Transient latched,
            int ticksExisted, float partialTicks, Object activeOwner,
            int heldSlot, Object heldStack, boolean holding, boolean dead, float moveFactor,
            ReusablePose out) {
        if (out == null) throw new IllegalArgumentException("Destination pose must not be null");
        if (!Float.isFinite(swingProgress)) throw new IllegalArgumentException("Swing progress must be finite");
        if (!Float.isFinite(breakDamage)) throw new IllegalArgumentException("Break damage must be finite");
        if (!Float.isFinite(useProgress)) throw new IllegalArgumentException("Use progress must be finite");
        if (!Float.isFinite(bowDraw)) throw new IllegalArgumentException("Bow draw must be finite");
        if (!Float.isFinite(moveFactor)) throw new IllegalArgumentException("Move factor must be finite");
        if (!Float.isFinite(partialTicks)) throw new IllegalArgumentException("Partial ticks must be finite");
        out.reset();
        out.holding = holding;
        if (dead) {
            out.kind = Kind.IDLE;
            out.progress = 0f;
            out.moveFactor = 0f;
            return;
        }
        float move = clamp01(moveFactor);
        out.moveFactor = move;
        float partial = Math.max(0f, Math.min(1f, partialTicks));
        float ticksFloat = ticksExisted + partial;
        // Sustained item use outranks every transient and every swing.
        if (usingItem) {
            if (blockUse) {
                out.kind = Kind.BLOCK;
                out.progress = 1f;
                return;
            }
            if (bowUse) {
                out.kind = Kind.BOW_DRAW;
                out.progress = clamp01(bowDraw);
                return;
            }
            if (eatUse) {
                out.kind = Kind.EAT;
                out.progress = clamp01(useProgress);
                return;
            }
            if (drinkUse) {
                out.kind = Kind.DRINK;
                out.progress = clamp01(useProgress);
                return;
            }
            out.kind = Kind.IDLE;
            out.progress = 0f;
            return;
        }
        if (transientActive(latched, ticksFloat, activeOwner, heldSlot, heldStack)) {
            if (latched.kind == Kind.PLACE) {
                boolean swing = swingActive
                        || (swingProgress > 0f && swingProgress < 1f);
                if (swing) {
                    out.kind = Kind.PLACE;
                    out.progress = clamp01(swingProgress);
                    return;
                }
                out.kind = Kind.IDLE;
                out.progress = 0f;
                return;
            }
            out.kind = latched.kind;
            out.progress = latched.progressAt(ticksFloat);
            if (latched.kind == Kind.BOW_RELEASE) {
                out.bowStartDraw = latched.bowDraw;
                out.bowStartYawDeg = latched.bowAimYawDeg;
                out.bowStartPitchDeg = latched.bowAimPitchDeg;
                out.bowStartMoveFactor = latched.bowMoveFactor;
                out.bowStartLimbPhaseRad = latched.bowLimbPhaseRad;
            }
            return;
        }
        boolean swing = swingActive || (swingProgress > 0f && swingProgress < 1f);
        if (swing) {
            if (hittingBlock) {
                out.kind = Kind.BREAK;
                out.progress = clamp01(swingProgress);
                return;
            }
            out.kind = Kind.SWING;
            out.progress = clamp01(swingProgress);
            return;
        }
        if (hittingBlock) {
            out.kind = Kind.BREAK;
            out.progress = clamp01(breakDamage);
            return;
        }
        out.kind = Kind.IDLE;
        out.progress = 0f;
    }

    /**
     * Resolve one frame. The caller clears the ledger slot when the
     * returned pose does not extend it (see {@link #extendsTransient}).
     */
    public static Pose resolve(Snapshot state) {
        if (state == null) throw new IllegalArgumentException("Action snapshot must not be null");
        Transient latched = state.activeTransient();
        if (state.dead()) return Pose.idle(state.holding());
        float moveFactor = clamp01(state.moveFactor());
        // Sustained item use outranks every transient and every swing.
        if (state.usingItem()) {
            if (state.blockUse()) return new Pose(Kind.BLOCK, 1f, moveFactor, state.holding(), 0f, 0f, 0f);
            if (state.bowUse()) return new Pose(Kind.BOW_DRAW, clamp01(state.bowDraw()), moveFactor, state.holding(), 0f, 0f, 0f);
            if (state.eatUse()) return new Pose(Kind.EAT, clamp01(state.useProgress()), moveFactor, state.holding(), 0f, 0f, 0f);
            if (state.drinkUse()) return new Pose(Kind.DRINK, clamp01(state.useProgress()), moveFactor, state.holding(), 0f, 0f, 0f);
            // An item in use with an unrecognized action stays idle rather
            // than falling through to a swing that vanilla suppresses.
            return Pose.idle(state.holding());
        }
        float partial = Math.max(0f, Math.min(1f, state.partialTicks()));
        float ticksFloat = state.ticksExisted() + partial;
        // An emptied hand still extends the transient (the last item was
        // consumed by this very use); switching slots or to a different
        // stack in the same slot cancels it.
        if (transientActive(latched, ticksFloat, state.activeOwner(), state.heldSlot(), state.heldStack())) {
            if (latched.kind == Kind.PLACE) {
                boolean swing = state.swingActive()
                        || (state.swingProgress() > 0f && state.swingProgress() < 1f);
                if (swing) return new Pose(Kind.PLACE, clamp01(state.swingProgress()), moveFactor, state.holding(), 0f, 0f, 0f);
                // The placement swing ended; do not stick.
                return Pose.idle(state.holding());
            }
            if (latched.kind == Kind.BOW_RELEASE) {
                return new Pose(latched.kind, latched.progressAt(ticksFloat), moveFactor, state.holding(),
                        latched.bowDraw, latched.bowAimYawDeg, latched.bowAimPitchDeg,
                        latched.bowMoveFactor, latched.bowLimbPhaseRad);
            }
            return new Pose(latched.kind, latched.progressAt(ticksFloat), moveFactor, state.holding(), 0f, 0f, 0f, 0f, 0f);
        }
        boolean swing = state.swingActive() || (state.swingProgress() > 0f && state.swingProgress() < 1f);
        if (swing) {
            if (state.hittingBlock()) return new Pose(Kind.BREAK, clamp01(state.swingProgress()), moveFactor, state.holding(), 0f, 0f, 0f);
            return new Pose(Kind.SWING, clamp01(state.swingProgress()), moveFactor, state.holding(), 0f, 0f, 0f);
        }
        if (state.hittingBlock()) {
            // Holding the attack key on a block between swing restarts.
            return new Pose(Kind.BREAK, clamp01(state.breakDamage()), moveFactor, state.holding(), 0f, 0f, 0f);
        }
        return Pose.idle(state.holding());
    }

    /** Whether the resolved pose still extends the ledger slot. */
    public static boolean extendsTransient(Pose pose, Transient latched) {
        return pose != null && latched != null && pose.kind() == latched.kind;
    }

    /** Whether the reusable resolved pose still extends the ledger slot. */
    public static boolean extendsTransient(ReusablePose pose, Transient latched) {
        return pose != null && latched != null && pose.kind == latched.kind;
    }

    /** Bow draw fraction from the existing vanilla item-use duration. */
    public static float bowDraw(int useDurationTicks) {
        if (useDurationTicks < 0) throw new IllegalArgumentException("Use duration must not be negative");
        return clamp01(useDurationTicks / (float) BOW_FULL_DRAW_TICKS);
    }

    /** Bow draw fraction from a fractional use duration (integer ticks + partial). */
    public static float bowDraw(float useDurationTicks) {
        if (!Float.isFinite(useDurationTicks)) throw new IllegalArgumentException("Use duration must be finite");
        if (useDurationTicks < 0) throw new IllegalArgumentException("Use duration must not be negative");
        return clamp01(useDurationTicks / (float) BOW_FULL_DRAW_TICKS);
    }

    /** Consume progress from the existing item-use duration/max duration. */
    public static float consumeProgress(int useDurationTicks, int maxUseDurationTicks) {
        if (maxUseDurationTicks <= 0) throw new IllegalArgumentException("Max item use duration must be positive");
        if (useDurationTicks < 0) throw new IllegalArgumentException("Use duration must not be negative");
        return clamp01(useDurationTicks / (float) maxUseDurationTicks);
    }

    /** Consume progress from a fractional use duration. */
    public static float consumeProgress(float useDurationTicks, float maxUseDurationTicks) {
        if (!Float.isFinite(useDurationTicks) || !Float.isFinite(maxUseDurationTicks)) {
            throw new IllegalArgumentException("Use duration must be finite");
        }
        if (maxUseDurationTicks <= 0) throw new IllegalArgumentException("Max item use duration must be positive");
        if (useDurationTicks < 0) throw new IllegalArgumentException("Use duration must not be negative");
        return clamp01(useDurationTicks / maxUseDurationTicks);
    }
}
