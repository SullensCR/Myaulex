package myau.render.model;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.entity.Entity;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumWorldBlockLayer;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class GlaceonModel extends ModelPlayer implements AutoCloseable {
    private static final ModelResourceLocation[] BOW_PULL_MODELS = {
            new ModelResourceLocation("bow_pulling_0", "inventory"),
            new ModelResourceLocation("bow_pulling_1", "inventory"),
            new ModelResourceLocation("bow_pulling_2", "inventory")
    };
    private static GlaceonModel instance;
    private static boolean attempted;
    private static int loadAttempts, shutdowns;
    private static String loadResult = "not attempted";
    private static Path attemptedFolder;
    private final GlaceonMesh mesh;
    private final GlaceonMesh.Frame frame;
    private final List<DynamicTexture> textures = new ArrayList<>();
    private final FloatBuffer pawBuffer = GLAllocation.createDirectFloatBuffer(16);
    /** Bounded reusable direct buffers for the batched draw (see {@link #drawPartBatched}). */
    private final FloatBuffer[] vertexBuffers;
    private final IntBuffer[] indexBuffers;
    private final int partCount;
    private boolean holding;
    private float lookYawDeg;
    private float lookPitchDeg;
    private boolean fallbackLogged;
    /** Reusable action-pose extras, filled each frame without allocation. */
    private final GlaceonActionPose.ArmPose armPose = new GlaceonActionPose.ArmPose();
    private final PlayerModelGait gait = new PlayerModelGait();
    private final GlaceonLocomotionPose.Pose locomotionPose = new GlaceonLocomotionPose.Pose();
    private GlaceonLocomotion.Mode previewMovement = GlaceonLocomotion.Mode.NONE;
    private float previewMovementProgress;
    private float previewMovementAmount;
    private float previewMovementVelocity;
    private AbstractClientPlayer movementOwner;
    private Object movementWorld;
    private boolean movementWasAirborne;
    private float landingTick = Float.NEGATIVE_INFINITY;
    private float lastMovementTick = Float.NEGATIVE_INFINITY;

    public void setPreviewMovement(GlaceonLocomotion.Mode mode, float progress, float amount, float velocity) {
        previewMovement = mode;
        previewMovementProgress = progress;
        previewMovementAmount = amount;
        previewMovementVelocity = velocity;
    }

    /** Reusable resolved pose for the production hotpath (no per-frame record allocation). */
    private final GlaceonAction.ReusablePose reusablePose = new GlaceonAction.ReusablePose();
    /** Cosmetic-only transient ledger slots (client thread only). */
    private GlaceonAction.Transient throwSlot;
    private GlaceonAction.Transient placeSlot;
    private GlaceonAction.Transient releaseSlot;
    /**
     * Last world-rendered bow draw pose, latched on the render thread for
     * exact release continuity (Milestone C blocker 2). Holds the
     * fractional draw/look/movement/gait inputs of the most recent
     * BOW_DRAW frame rendered through the world static path only
     * (RenderManager world scope), never the inventory preview path. Validated
     * against owner/slot/stack; cleared on death/player/item change.
     */
    private boolean worldDrawValid;
    private Object worldDrawOwner;
    private int worldDrawSlot = -1;
    private Object worldDrawStack;
    private float worldDrawDraw;
    private float worldDrawYawDeg;
    private float worldDrawPitchDeg;
    private float worldDrawMoveFactor;
    private float worldDrawLimbPhaseRad;
    /** Explicit preview action (used only when render entity is null). */
    private GlaceonAction.Kind previewKind = GlaceonAction.Kind.IDLE;
    private float previewProgress;
    private float previewMoveFactor;
    /** Last resolved world pose kind, for probes and tests. */
    private GlaceonAction.Kind lastActionKind = GlaceonAction.Kind.IDLE;
    private float bowAttachmentWeight;
    static final float BOW_X = -0.12406214f, BOW_Y = 0.04062863f, BOW_Z = -0.16398667f;
    static final float BOW_YAW = 31.063584f, BOW_PITCH = 24.208278f, BOW_ROLL = 14.507557f;

    public boolean isHolding() {
        return holding;
    }

    public void setHolding(boolean holding) {
        this.holding = holding;
    }

    public GlaceonAction.Kind getLastActionKind() {
        return lastActionKind;
    }

    public GlaceonAction.Kind getPreviewKind() {
        return previewKind;
    }

    public float getPreviewProgress() {
        return previewProgress;
    }

    public float getPreviewMoveFactor() {
        return previewMoveFactor;
    }

    /** Explicit preview action pose (kind/progress/move). */
    public void setPreviewPose(GlaceonAction.Kind kind, float progress, float moveFactor) {
        if (kind == null) throw new IllegalArgumentException("Action kind must not be null");
        if (!Float.isFinite(progress)) throw new IllegalArgumentException("Action progress must be finite");
        if (!Float.isFinite(moveFactor)) throw new IllegalArgumentException("Move factor must be finite");
        this.previewKind = kind;
        this.previewProgress = GlaceonAction.clamp01(progress);
        this.previewMoveFactor = GlaceonAction.clamp01(moveFactor);
    }

    public void clearPreviewPose() {
        this.previewKind = GlaceonAction.Kind.IDLE;
        this.previewProgress = 0f;
        this.previewMoveFactor = 0f;
    }

    /** Drop every cosmetic transient so actions cannot stick. */
    public void clearTransients() {
        throwSlot = null;
        placeSlot = null;
        releaseSlot = null;
        clearWorldDraw();
        movementOwner = null; movementWorld = null; movementWasAirborne = false;
        landingTick = lastMovementTick = Float.NEGATIVE_INFINITY;
        if (locomotionPose != null) locomotionPose.resetZero();
        if (gait != null) gait.reset();
    }

    /** Reset session-owned state without loading assets. */
    public static void resetLoadedSession() {
        WalkingAnimation.reset();
        if (instance != null) instance.clearTransients();
    }

    /** Clear the latched world draw pose (death/new player/item change/session end). */
    private void clearWorldDraw() {
        worldDrawValid = false;
        worldDrawOwner = null;
        worldDrawSlot = -1;
        worldDrawStack = null;
        worldDrawDraw = 0f;
        worldDrawYawDeg = 0f;
        worldDrawPitchDeg = 0f;
        worldDrawMoveFactor = 0f;
        worldDrawLimbPhaseRad = 0f;
    }

    /** Latch the inputs of one world-rendered draw frame (render thread only). */
    private void latchWorldDraw(Object owner, int slot, Object stack, float draw,
            float yawDeg, float pitchDeg, float moveFactor, float limbPhaseRad) {
        if (!Float.isFinite(draw) || !Float.isFinite(yawDeg) || !Float.isFinite(pitchDeg)
                || !Float.isFinite(moveFactor) || !Float.isFinite(limbPhaseRad)) return;
        worldDrawValid = true;
        worldDrawOwner = owner;
        worldDrawSlot = slot;
        worldDrawStack = stack;
        worldDrawDraw = GlaceonAction.clamp01(draw);
        worldDrawYawDeg = yawDeg;
        worldDrawPitchDeg = pitchDeg;
        worldDrawMoveFactor = GlaceonAction.clamp01(moveFactor);
        worldDrawLimbPhaseRad = limbPhaseRad;
    }

    boolean worldDrawValid() { return worldDrawValid; }

    float worldDrawDraw() { return worldDrawDraw; }

    float worldDrawYawDeg() { return worldDrawYawDeg; }

    float worldDrawPitchDeg() { return worldDrawPitchDeg; }

    float worldDrawMoveFactor() { return worldDrawMoveFactor; }

    float worldDrawLimbPhaseRad() { return worldDrawLimbPhaseRad; }

    public float getLookYawDeg() {
        return lookYawDeg;
    }

    public float getLookPitchDeg() {
        return lookPitchDeg;
    }

    /** Explicit preview look (degrees, vanilla convention: positive pitch down). */
    public void setLookYawPitch(float yawDeg, float pitchDeg) {
        if (!Float.isFinite(yawDeg) || !Float.isFinite(pitchDeg)) {
            throw new IllegalArgumentException("Look angles must be finite");
        }
        this.lookYawDeg = GlaceonHead.clampYaw(yawDeg);
        this.lookPitchDeg = GlaceonHead.clampPitch(pitchDeg);
    }

    public void clearLook() {
        this.lookYawDeg = 0f;
        this.lookPitchDeg = 0f;
    }

    public static boolean replaces(AbstractClientPlayer player, AbstractClientPlayer localPlayer) {
        return player != null && player == localPlayer && !player.isSpectator();
    }

    public static GlaceonModel localModel() {
        if (!attempted) {
            attempted = true;
            loadAttempts++;
            Path folder = Path.of(System.getProperty("myau.projectDir", "."), "Assets", "custom-models", "glaceon-prepared");
            attemptedFolder = folder.toAbsolutePath().normalize();
            loadResult = "directory missing";
            if (Files.isDirectory(folder)) {
                try {
                    instance = new GlaceonModel(GlaceonMesh.load(folder));
                    loadResult = "loaded";
                } catch (Exception failure) {
                    loadResult = "failed: " + failure.getClass().getSimpleName();
                    LogManager.getLogger().warn("Glaceon model unavailable; using the normal player model", failure);
                }
            }
        }
        return instance;
    }

    public static void shutdown() {
        shutdowns++;
        WalkingAnimation.reset();
        if (instance != null) {
            instance.clearTransients();
            instance.close();
        }
        instance = null;
        attempted = false;
    }

    /** Loaded instance without forcing an asset load (for input hooks). */
    public static GlaceonModel localModelLoaded() {
        return instance;
    }

    static String loadDiagnostics() {
        return "attempts=" + loadAttempts + ", result=" + loadResult + ", active=" + attempted + ", shutdowns=" + shutdowns
                + ", modelId=" + (instance == null ? 0 : System.identityHashCode(instance));
    }

    static Path attemptedFolder() { return attemptedFolder; }

    /**
     * Supported throwable classification for cosmetic animation only.
     * Snowballs/eggs/exp-bottles always throw (even creative); ender
     * pearls throw only in survival (creation returns early in creative
     * without spawning); splash potions throw while drink potions set
     * item-in-use instead.
     */
    public static boolean isThrowableUse(net.minecraft.item.Item item, int metadata, boolean creative) {
        if (item == null) return false;
        if (item instanceof net.minecraft.item.ItemSnowball
                || item instanceof net.minecraft.item.ItemEgg
                || item instanceof net.minecraft.item.ItemExpBottle) {
            return true;
        }
        if (item instanceof net.minecraft.item.ItemEnderPearl) {
            return !creative;
        }
        if (item instanceof net.minecraft.item.ItemPotion) {
            return net.minecraft.item.ItemPotion.isSplash(metadata);
        }
        return false;
    }

    /** Cosmetic-only hook: successful block placement swing. Never throws. */
    public static void onPlace(net.minecraft.entity.player.EntityPlayer player) {
        try {
            if (instance == null || player == null) return;
            onPlace(player, player.getHeldItem(), heldSlot(player));
        } catch (RuntimeException ignored) {
            // Cosmetic hooks must never break input or gameplay.
        }
    }

    /** Pre-use identity hook for placements (shared controller layer). */
    public static void onPlace(net.minecraft.entity.player.EntityPlayer player,
            ItemStack preStack, int preSlot) {
        onPlace(player, preStack, preSlot, false);
    }

    /** Pre-use identity hook with explicit consumed-last state from post-use. */
    public static void onPlace(net.minecraft.entity.player.EntityPlayer player,
            ItemStack preStack, int preSlot, boolean consumedLast) {
        try {
            if (instance == null || player == null) return;
            instance.placeSlot = new GlaceonAction.Transient(GlaceonAction.Kind.PLACE,
                    player.ticksExisted, player, preSlot, preStack, 16, 1f, 0f, 0f, 0f, 0f, consumedLast);
        } catch (RuntimeException ignored) {
            // Cosmetic hooks must never break input or gameplay.
        }
    }

    /** Cosmetic-only hook: throwable use. Never throws. */
    public static void onThrowableUse(net.minecraft.entity.player.EntityPlayer player) {
        try {
            if (instance == null || player == null) return;
            onThrowableUse(player, player.getHeldItem(), heldSlot(player));
        } catch (RuntimeException ignored) {
            // Cosmetic hooks must never break input or gameplay.
        }
    }

    /** Pre-use identity hook for throwables (captured before slot clearing). */
    public static void onThrowableUse(net.minecraft.entity.player.EntityPlayer player,
            ItemStack preStack, int preSlot) {
        onThrowableUse(player, preStack, preSlot, false);
    }

    /** Pre-use identity hook with explicit consumed-last state from post-use. */
    public static void onThrowableUse(net.minecraft.entity.player.EntityPlayer player,
            ItemStack preStack, int preSlot, boolean consumedLast) {
        try {
            if (instance == null || player == null) return;
            instance.throwSlot = new GlaceonAction.Transient(GlaceonAction.Kind.THROW,
                    player.ticksExisted, player, preSlot, preStack, GlaceonAction.THROW_TICKS,
                    1f, 0f, 0f, 0f, 0f, consumedLast);
        } catch (RuntimeException ignored) {
            // Cosmetic hooks must never break input or gameplay.
        }
    }

    /** Cosmetic-only hook: bow release recoil. Never throws. */
    public static void onBowStopped(net.minecraft.entity.player.EntityPlayer player) {
        try {
            if (instance == null || player == null) return;
            // Legacy callers without a captured draw default to full draw.
            onBowStopped(player, player.getHeldItem(), heldSlot(player), 1f);
        } catch (RuntimeException ignored) {
            // Cosmetic hooks must never break input or gameplay.
        }
    }

    /**
     * Pre-stop hook for bow release: preserves the actual draw/aim.
     *
     * <p>When a world-rendered draw frame was latched (owner/slot/stack
     * still match), the release blends from that exact fractional
     * draw/aim/move/phase snapshot — including the movement and gait
     * phase at the last drawn frame — so the first release frame is the
     * last drawn pose, not a reconstruction with new movement. Otherwise
     * (no world draw rendered yet, or only a weak draw) it falls back to
     * the integer-tick draw with a neutral aim and zero move/phase, which
     * never reads a stale {@code bipedHead} (it may hold inventory-preview
     * angles from a pass rendered after the last world frame).</p>
     */
    public static void onBowStopped(net.minecraft.entity.player.EntityPlayer player,
            ItemStack preStack, int preSlot, float bowDrawFraction) {
        try {
            if (instance == null || player == null) return;
            float draw = GlaceonAction.clamp01(bowDrawFraction);
            float yaw = 0f;
            float pitch = 0f;
            float move = 0f;
            float phase = 0f;
            if (instance.worldDrawValid
                    && instance.worldDrawOwner == player
                    && instance.worldDrawSlot == preSlot
                    && instance.worldDrawStack == preStack) {
                draw = instance.worldDrawDraw;
                yaw = instance.worldDrawYawDeg;
                pitch = instance.worldDrawPitchDeg;
                move = instance.worldDrawMoveFactor;
                phase = instance.worldDrawLimbPhaseRad;
            }
            if (!Float.isFinite(yaw)) yaw = 0f;
            if (!Float.isFinite(pitch)) pitch = 0f;
            if (!Float.isFinite(move)) move = 0f;
            if (!Float.isFinite(phase)) phase = 0f;
            instance.releaseSlot = new GlaceonAction.Transient(GlaceonAction.Kind.BOW_RELEASE,
                    player.ticksExisted, player, preSlot, preStack, GlaceonAction.BOW_RELEASE_TICKS,
                    draw, yaw, pitch, move, phase, false);
            instance.releaseSlot.awaitWorldRender();
            instance.clearWorldDraw();
        } catch (RuntimeException ignored) {
            // Cosmetic hooks must never break input or gameplay.
        }
    }

    public static void onItemUseStarted(net.minecraft.entity.player.EntityPlayer player) {
        if (instance != null && instance.worldDrawOwner == player) instance.clearWorldDraw();
    }

    static int heldSlot(net.minecraft.entity.player.EntityPlayer player) {
        try {
            return player.inventory.currentItem;
        } catch (RuntimeException ignored) {
            return -1;
        }
    }

    static Object currentItem(net.minecraft.entity.player.EntityPlayer player) {
        ItemStack stack = player.getHeldItem();
        return stack == null ? null : stack.getItem();
    }

    /** Test/probe accessors for the cosmetic transient ledger. */
    GlaceonAction.Transient placeSlot() { return placeSlot; }

    GlaceonAction.Transient throwSlot() { return throwSlot; }

    GlaceonAction.Transient releaseSlot() { return releaseSlot; }

    public GlaceonModel(GlaceonMesh mesh) {
        super(0, false);
        this.mesh = mesh;
        partCount = mesh.parts.size();
        vertexBuffers = new FloatBuffer[partCount];
        indexBuffers = new IntBuffer[partCount];
        for (int i = 0; i < partCount; i++) {
            vertexBuffers[i] = vertexBufferFor(mesh.neutralParts.get(i).vertices().length);
            indexBuffers[i] = indexBufferFor(mesh.neutralParts.get(i).indices());
        }
        frame = mesh.newFrame();
        mesh.neutralPaw.store(pawBuffer);
        pawBuffer.flip();
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            for (int i=0; i<partCount; i++) {
                GlaceonMesh.Part part = mesh.neutralParts.get(i);
                DynamicTexture texture = new DynamicTexture(part.texture());
                textures.add(texture);
                texture.setBlurMipmapDirect(true, false);
            }
        } catch (RuntimeException failure) {
            close();
            throw failure;
        } finally {
            GlStateManager.bindTexture(previousTexture);
        }
    }

    public float characterScale() {return PlayerModelScale.get()*(mesh.profile==null?1f:mesh.profile.scale/PlayerModelScale.DEFAULT);}
    public WalkClip walkClip() {return mesh==null?null:mesh.walkClip;}
    public AnimationClipLibrary clips() {return mesh==null?null:mesh.clips;}
    private WalkClip.Pose previewWalk;
    public void setPreviewWalk(double phase,float weight) {
        if(mesh.walkClip==null) return;
        if(previewWalk==null) previewWalk=mesh.walkClip.newPose();
        mesh.walkClip.sample(phase,AnimationConfig.base?weight:0,previewWalk);
    }
    public void setPreviewWalkPose(WalkClip.Pose pose) {previewWalk=pose;}
    public void clearPreviewWalk() {if(previewWalk!=null) previewWalk.weight=0;}

    private boolean debugStance,debugAxes;
    private String debugHinge;
    private float debugDegrees;

    public void setRigDebug(boolean stance,String hinge,float degrees,boolean axes) {
        if(mesh.profile==null && (stance||hinge!=null)) throw new IllegalStateException("No rig profile");
        if(!Float.isFinite(degrees)) throw new IllegalArgumentException("Nonfinite probe angle");
        if(hinge!=null) { var h=mesh.profile.hinge(hinge); if(degrees<h.min||degrees>h.max) throw new IllegalArgumentException("Probe outside hinge limits"); }
        debugStance=stance||hinge!=null; debugHinge=hinge; debugDegrees=degrees; debugAxes=axes;
    }

    private void drawRigDebug() {
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D); GL11.glDisable(GL11.GL_LIGHTING); GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glLineWidth(2); GL11.glPointSize(7);
            String side=debugHinge==null?"R":debugHinge.substring(debugHinge.length()-1);
            boolean knee=debugHinge!=null&&debugHinge.startsWith("knee");
            float[] a=mesh.debugJoint((knee?"thigh.":"upperArm.")+side);
            float[] b=mesh.debugJoint((knee?"shin.":"forearm.")+side);
            float[] c=mesh.debugJoint((knee?"foot.":"hand.")+side);
            GL11.glColor3f(1,1,1); GL11.glBegin(GL11.GL_LINE_STRIP);
            for(float[] v:new float[][]{a,b,c}) GL11.glVertex3f(v[0],v[1],v[2]); GL11.glEnd();
            GL11.glColor3f(1,1,0); GL11.glBegin(GL11.GL_POINTS); GL11.glVertex3f(b[0],b[1],b[2]); GL11.glEnd();
            GL11.glBegin(GL11.GL_LINES);
            for(int i=0;i<3;i++) {
                GL11.glColor3f(i==0?1:0,i==1?1:0,i==2?1:0);
                GL11.glVertex3f(b[0],b[1],b[2]);
                GL11.glVertex3f(b[0]+(i==0?.2f:0),b[1]-(i==1?.2f:0),b[2]-(i==2?.2f:0));
            }
            if(debugHinge!=null) { float[] axis=mesh.profile.hinge(debugHinge).axis; GL11.glColor3f(1,0,1);
                GL11.glVertex3f(b[0],b[1],b[2]); GL11.glVertex3f(b[0]+axis[0]*.3f,b[1]-axis[1]*.3f,b[2]-axis[2]*.3f); }
            GL11.glEnd();
        } finally { GL11.glPopAttrib(); }
    }

    @Override
    public void render(Entity entity, float swing, float amount, float age, float yaw, float pitch, float scale) {
        // Do not re-run setRotationAngles here: RendererLivingEntity
        // already ran it (including ModelBiped's applyHeadModel, i.e.
        // the resolved HeadRotationState/Rotations presentation)
        // immediately before renderModel. Re-running would duplicate
        // swing/bow/limb pose evaluation. Direct render callers must
        // set up bipedHead angles (via setRotationAngles) themselves;
        // the no-entity preview path uses explicit look instead.
        float resolvedYaw = entity != null ? resolvedWorldYaw(yaw) : lookYawDeg;
        float resolvedPitch = entity != null ? resolvedWorldPitch(pitch) : lookPitchDeg;
        if (entity instanceof AbstractClientPlayer player) {
            setHolding(player.getHeldItem() != null);
            resolveWorld(player, resolvedYaw, resolvedPitch, swing, amount);
        } else {
            GlaceonActionPose.fill(previewKind, previewProgress, previewMoveFactor,
                    lookYawDeg, lookPitchDeg, previewProgress * 6.2831855f, armPose);
            lastActionKind = previewKind;
            bowAttachmentWeight = bowAttachmentWeight(previewKind, previewProgress, 1f);
        }
        if (entity instanceof AbstractClientPlayer player && net.minecraft.client.renderer.entity.RenderManager.isWorldStaticRender() && !player.isDead) {
            float gaitPhase = gait.sample(player, player.worldObj, player.ticksExisted, renderPartialTicks(),
                    player.posX - player.prevPosX, player.posZ - player.prevPosZ, player.rotationYaw,
                    player.onGround && !player.isRiding(), player.isSprinting(), player.isSneaking(), PlayerModelScale.get());
            float gaitAmount = gait.amount();
            GlaceonLocomotion.Mode mode = GlaceonLocomotion.resolveMode(player.onGround, (float) player.motionY,
                    player.isSprinting(), player.isSneaking(), gaitAmount);
            float now = player.ticksExisted + renderPartialTicks();
            float landingSeconds = updateMovementHistory(player, now);
            if (player.onGround && !player.isSneaking() && landingSeconds >= 0f && landingSeconds < .2f)
                mode = GlaceonLocomotion.Mode.LANDING;
            GlaceonLocomotionPose.fill(mode, gaitPhase, 0f, gaitAmount, (float) player.motionY,
                    player.onGround, player.isSprinting(), player.isSneaking(), gaitAmount,
                    resolvedYaw, resolvedPitch, landingSeconds, locomotionPose);
            if (lastActionKind == GlaceonAction.Kind.IDLE) addGaitArms(mode, gaitPhase, gaitAmount, (float) player.motionY, landingSeconds, armPose);
        } else if (entity == null) {
            float velocity = previewMovementVelocity;
            GlaceonLocomotionPose.fillPreview(previewMovement, previewMovementProgress,
                    previewMovementAmount, velocity, resolvedYaw, resolvedPitch, locomotionPose);
            if (lastActionKind == GlaceonAction.Kind.IDLE)
                addGaitArms(previewMovement, previewMovementProgress * 6.2831855f, previewMovementAmount, velocity,
                        Math.max(0f, previewMovementProgress - .8f), armPose);
        } else {
            locomotionPose.resetZero();
            if (entity instanceof AbstractClientPlayer player && player.isDead) {
                gait.reset();
                movementOwner = null; movementWorld = null; movementWasAirborne = false;
                landingTick = lastMovementTick = Float.NEGATIVE_INFINITY;
            }
        }
        WalkClip.Pose walking=entity==null?previewWalk:
                entity instanceof net.minecraft.client.entity.EntityPlayerSP && net.minecraft.client.renderer.entity.RenderManager.isWorldStaticRender()
                    ?WalkingAnimation.pose((net.minecraft.client.entity.EntityPlayerSP)entity):null;
        if(entity instanceof net.minecraft.client.entity.EntityPlayerSP && net.minecraft.client.renderer.entity.RenderManager.isWorldStaticRender())
            WalkingAnimation.rendered((net.minecraft.client.entity.EntityPlayerSP)entity,walking,lastActionKind);
        if(walking!=null && walking.weight>0) {
            // The imported gait owns the legs; legacy secondary rotations remain on their own chains.
            locomotionPose.hipLrx=locomotionPose.hipLry=locomotionPose.hipLrz=0;
            locomotionPose.hipRrx=locomotionPose.hipRry=locomotionPose.hipRrz=0;
            locomotionPose.kneeLrx=locomotionPose.kneeLry=locomotionPose.kneeLrz=0;
            locomotionPose.kneeRrx=locomotionPose.kneeRry=locomotionPose.kneeRrz=0;
            locomotionPose.footLrx=locomotionPose.footRrx=0;locomotionPose.offsetY=locomotionPose.offsetZ=0;
            if(lastActionKind==GlaceonAction.Kind.IDLE) GlaceonActionPose.fill(GlaceonAction.Kind.IDLE,0,0,0,0,0,armPose);
        }
        boolean dynamic = true;
        try {
            if(entity==null && debugStance) { holding=false; bowAttachmentWeight=0; mesh.skinDebugFrame(frame,debugHinge,debugDegrees); }
            else mesh.skinWalkFrame(frame,holding,resolvedYaw,resolvedPitch,armPose,locomotionPose,walking,lastActionKind!=GlaceonAction.Kind.IDLE);
            frame.paw().store(pawBuffer);
            pawBuffer.flip();
            fallbackLogged = false;
        } catch (java.io.IOException failure) {
            // Bounded: a persistent failure logs once, not once per frame.
            if (!fallbackLogged) {
                LogManager.getLogger().warn("Glaceon dynamic pose failed; using neutral pose", failure);
                fallbackLogged = true;
            }
            dynamic = false;
            bowAttachmentWeight = 0f;
            // Keep the attachment in sync with the static fallback pose.
            loadPawBuffer(pawBuffer, mesh, holding);
        }
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousShade = GL11.glGetInteger(GL11.GL_SHADE_MODEL);
        GlStateManager.pushMatrix();
        try {
            float multiplier = characterScale();
            GlStateManager.translate(0, GlaceonMesh.GROUND_Y, 0);
            GlStateManager.scale(multiplier, multiplier, multiplier);
            GlStateManager.translate(0, -GlaceonMesh.GROUND_Y, 0);
            // Minecraft lights block models with GL_FLAT; this mesh has authored smooth normals.
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
            if (dynamic) {
                for (int i=0; i<partCount; i++) {
                    GlStateManager.bindTexture(textures.get(i).getGlTextureId());
                    drawPartBatched(frame.vertices().get(i), indexBuffers[i], vertexBuffers[i]);
                }
            } else {
                java.util.List<GlaceonMesh.Part> parts = holding ? mesh.gripParts : mesh.neutralParts;
                for (int i=0; i<partCount; i++) {
                    GlStateManager.bindTexture(textures.get(i).getGlTextureId());
                    drawPartBatched(parts.get(i).vertices(), indexBuffers[i], vertexBuffers[i]);
                }
            }
            if(entity==null && debugStance && debugAxes) drawRigDebug();
        } finally {
            GlStateManager.bindTexture(previousTexture);
            GlStateManager.shadeModel(previousShade);
            GlStateManager.popMatrix();
        }
    }

    float updateMovementHistory(AbstractClientPlayer player, float now) {
        if (movementOwner != player || movementWorld != player.worldObj || now < lastMovementTick) {
            movementOwner = player; movementWorld = player.worldObj;
            movementWasAirborne = !player.onGround; landingTick = Float.NEGATIVE_INFINITY;
        } else if (!player.onGround) {
            movementWasAirborne = true; landingTick = Float.NEGATIVE_INFINITY;
        } else if (movementWasAirborne) {
            movementWasAirborne = false;
            landingTick = now - lastMovementTick <= 2f ? now : Float.NEGATIVE_INFINITY;
        }
        lastMovementTick = now;
        return (now - landingTick) / 20f;
    }

    static void addGaitArms(GlaceonLocomotion.Mode mode, float phase, float amount, float velocity,
                            float landingSeconds, GlaceonActionPose.ArmPose armPose) {
        float amplitude = mode == GlaceonLocomotion.Mode.SPRINT ? 20f
                : mode == GlaceonLocomotion.Mode.WALK ? 12f
                : mode == GlaceonLocomotion.Mode.SNEAK ? 5f : 0f;
        float swing = (float) Math.cos(phase) * amplitude * Math.max(0f, Math.min(1f, amount));
        armPose.shoulderRrx += swing;
        armPose.shoulderLrx -= swing;
        if (mode == GlaceonLocomotion.Mode.JUMP_UP || mode == GlaceonLocomotion.Mode.AIRBORNE
                || mode == GlaceonLocomotion.Mode.JUMP_FALL) {
            float rise = Math.max(0f, Math.min(1f, velocity / .4f));
            float fall = Math.max(0f, Math.min(1f, -velocity / .4f));
            armPose.shoulderRrx += -5f - 7f * rise + 5f * fall;
            armPose.shoulderLrx += -5f - 7f * rise + 5f * fall;
            armPose.shoulderRrz += 6f; armPose.shoulderLrz -= 6f;
        } else if (mode == GlaceonLocomotion.Mode.LANDING) {
            float brace = 1f - Math.max(0f, Math.min(1f, landingSeconds / .2f));
            armPose.shoulderRrx += 5f * brace; armPose.shoulderLrx += 5f * brace;
        }
    }

    /** World path: the resolved head from vanilla setRotationAngles (already includes HeadRotationState). */
    private float resolvedWorldYaw(float fallbackYaw) {
        float headDeg = (float) Math.toDegrees(this.bipedHead.rotateAngleY);
        if (!Float.isFinite(headDeg)) return 0f;
        return GlaceonHead.clampYaw(headDeg);
    }

    private float resolvedWorldPitch(float fallbackPitch) {
        float headDeg = (float) Math.toDegrees(this.bipedHead.rotateAngleX);
        if (!Float.isFinite(headDeg)) return 0f;
        return GlaceonHead.clampPitch(headDeg);
    }

    /**
     * Resolve the world action pose from live vanilla state only. Reads
     * entity use/swing state, the controller's block-breaking flag, and
     * the cosmetic transient ledger; never mutates the player, camera,
     * or any game state. Fills {@link #armPose} and {@link #lastActionKind}.
     */
    private void resolveWorld(AbstractClientPlayer player, float headYawDeg, float headPitchDeg,
                              float limbSwing, float limbSwingAmount) {
        boolean usingItem = player.isUsingItem();
        ItemStack inUse = usingItem ? player.getItemInUse() : null;
        boolean blockUse = false;
        boolean bowUse = false;
        boolean eatUse = false;
        boolean drinkUse = false;
        float useProgress = 0f;
        float bowDraw = 0f;
        float partial = renderPartialTicks();
        if (usingItem && inUse != null && inUse.getItem() != null) {
            net.minecraft.item.EnumAction action = inUse.getItemUseAction();
            blockUse = action == net.minecraft.item.EnumAction.BLOCK;
            bowUse = action == net.minecraft.item.EnumAction.BOW;
            eatUse = action == net.minecraft.item.EnumAction.EAT;
            drinkUse = action == net.minecraft.item.EnumAction.DRINK;
            int maxDuration = inUse.getMaxItemUseDuration();
            int useDuration = player.getItemInUseDuration();
            float useFraction = useDuration + partial;
            if (maxDuration > 0) useProgress = GlaceonAction.consumeProgress(useFraction, (float) maxDuration);
            bowDraw = GlaceonAction.bowDraw(useFraction);
        }
        boolean hittingBlock = false;
        float breakDamage = 0f;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.playerController != null) {
            hittingBlock = mc.playerController.getIsHittingBlock();
            breakDamage = mc.playerController.getCurBlockDamageMP();
        }
        boolean worldPass = net.minecraft.client.renderer.entity.RenderManager.isWorldStaticRender();
        GlaceonAction.Transient chosen = chooseTransient(player, partial);
        if (worldPass && chosen == releaseSlot && releaseSlot != null && !usingItem && !player.isDead
                && GlaceonAction.transientActive(releaseSlot, player.ticksExisted + partial, player,
                        player.inventory.currentItem, player.getHeldItem())) {
            releaseSlot.startWorldRender(player.ticksExisted + partial);
        }
        int heldSlot = player.inventory.currentItem;
        ItemStack heldStack = player.getHeldItem();
        GlaceonAction.resolveInto(
                player.isSwingInProgress,
                this.swingProgress,
                hittingBlock,
                breakDamage,
                usingItem,
                blockUse,
                bowUse,
                eatUse,
                drinkUse,
                useProgress,
                bowDraw,
                chosen,
                player.ticksExisted,
                partial,
                player,
                heldSlot,
                heldStack,
                holding,
                player.isDead,
                limbSwingAmount,
                reusablePose);
        // Drop every ledger slot this frame did not extend so a pose
        // cannot stick through death, respawn, item switch, or scope
        // change (inventory and preview never extend world slots).
        if (worldPass && !GlaceonAction.extendsTransient(reusablePose, throwSlot)) throwSlot = null;
        if (worldPass && !GlaceonAction.extendsTransient(reusablePose, placeSlot)) placeSlot = null;
        if (worldPass && !GlaceonAction.extendsTransient(reusablePose, releaseSlot)) releaseSlot = null;
        float limbPhase = limbSwing * 0.6662f;
        // Invalidate a stale world-draw latch on death, new player, or
        // item change so a later stop cannot reuse an old world pose.
        if (worldPass && worldDrawValid && (player.isDead || !bowUse
                || worldDrawOwner != player || worldDrawSlot != heldSlot
                || worldDrawStack != inUse)) {
            clearWorldDraw();
        }
        // Latch the exact world-rendered draw inputs (fractional draw,
        // resolved look, movement, gait phase) for release continuity.
        // Only the world static path latches; inventory previews never do.
        if (reusablePose.kind == GlaceonAction.Kind.BOW_DRAW
                && worldPass) {
            latchWorldDraw(player, heldSlot, inUse != null ? inUse : heldStack,
                    bowDraw, headYawDeg, headPitchDeg, limbSwingAmount, limbPhase);
        }
        if (reusablePose.kind == GlaceonAction.Kind.BOW_RELEASE) {
            // Followthrough from the latched world draw state (actual
            // fractional draw/aim/move/phase), not from the current head
            // or current movement, so the first release frame is the last
            // drawn pose.
            GlaceonActionPose.fillBowRelease(reusablePose.progress,
                    reusablePose.bowStartMoveFactor,
                    reusablePose.bowStartDraw, reusablePose.bowStartYawDeg,
                    reusablePose.bowStartPitchDeg, reusablePose.bowStartLimbPhaseRad, armPose);
        } else {
            GlaceonActionPose.fill(reusablePose.kind, reusablePose.progress, reusablePose.moveFactor,
                    headYawDeg, headPitchDeg, limbPhase, armPose);
        }
        lastActionKind = reusablePose.kind;
        bowAttachmentWeight = bowAttachmentWeight(reusablePose.kind, reusablePose.progress, reusablePose.bowStartDraw);
    }

    static float renderPartialTicks() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null) return 0f;
            float partial = mc.myauRenderPartialTicks();
            if (!Float.isFinite(partial)) return 0f;
            return Math.max(0f, Math.min(1f, partial));
        } catch (RuntimeException ignored) {
            return 0f;
        }
    }

    private GlaceonAction.Transient chooseTransient(AbstractClientPlayer player, float partial) {
        float ticksFloat = player.ticksExisted + partial;
        GlaceonAction.Transient best = null;
        if (throwSlot != null && !throwSlot.expiredAt(ticksFloat) && throwSlot.owner == player) best = throwSlot;
        if (placeSlot != null && !placeSlot.expiredAt(ticksFloat) && placeSlot.owner == player
                && (best == null || placeSlot.startTicksExisted > best.startTicksExisted)) best = placeSlot;
        if (releaseSlot != null && !releaseSlot.expiredAt(ticksFloat) && releaseSlot.owner == player
                && (best == null || releaseSlot.startTicksExisted > best.startTicksExisted)) best = releaseSlot;
        return best;
    }

    /** Direct index buffer holding a part's exact triangle indices. */
    static IntBuffer indexBufferFor(int[] indices) {
        IntBuffer buffer = GLAllocation.createDirectIntBuffer(indices.length);
        buffer.put(indices);
        buffer.flip();
        return buffer;
    }

    /** Direct vertex buffer with room for one part's interleaved vertices. */
    static FloatBuffer vertexBufferFor(int vertexFloatCount) {
        return GLAllocation.createDirectFloatBuffer(vertexFloatCount);
    }

    /** Load the paw for a pose into a flipped buffer (fallback + success paths share this). */
    static void loadPawBuffer(FloatBuffer dest, GlaceonMesh mesh, boolean holding) {
        mesh.pawFor(holding).store(dest);
        dest.flip();
    }

    /**
     * Batched draw: one bulk copy into a bounded direct buffer plus
     * one {@code glDrawElements} per part, instead of three GL calls
     * per triangle index. Vertex layout is the mesh's interleaved
     * {@code pos3, uv2, normal3} (8 floats, 32-byte stride). Incoming
     * client-array state and the client active texture are restored;
     * texture binding/shade are restored by the caller.
     */
    private static void drawPartBatched(float[] vertices, IntBuffer indices, FloatBuffer vertexBuffer) {
        vertexBuffer.clear();
        vertexBuffer.put(vertices);
        vertexBuffer.flip();
        int clientTextureWas = GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE);
        int arrayBufferWas = OpenGlHelper.vboSupported ? GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING) : 0;
        int elementBufferWas = OpenGlHelper.vboSupported ? GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING) : 0;
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            if (OpenGlHelper.vboSupported) {
                OpenGlHelper.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
                OpenGlHelper.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, 0);
            }
            // Foreign color/lightmap arrays must not index this mesh's vertices.
            GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
            int units = GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS);
            for (int unit=0; unit<units; unit++) {
                GL13.glClientActiveTexture(GL13.GL_TEXTURE0 + unit);
                GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            }
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
            GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
            vertexBuffer.position(0);
            GL11.glVertexPointer(3, GL11.GL_FLOAT, 32, vertexBuffer);
            GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            vertexBuffer.position(3);
            GL11.glTexCoordPointer(2, GL11.GL_FLOAT, 32, vertexBuffer);
            GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
            vertexBuffer.position(5);
            GL11.glNormalPointer(GL11.GL_FLOAT, 32, vertexBuffer);
            indices.position(0);
            GL11.glDrawElements(GL11.GL_TRIANGLES, indices);
        } finally {
            GL11.glPopClientAttrib();
            GL13.glClientActiveTexture(clientTextureWas);
            if (OpenGlHelper.vboSupported) {
                OpenGlHelper.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBufferWas);
                OpenGlHelper.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, elementBufferWas);
            }
        }
    }

    public void renderHeldItem(AbstractClientPlayer player) {
        ItemStack stack = player.getHeldItem();
        if (stack == null || debugStance) return;
        setHolding(true);
        if (player.fishEntity != null) stack = new ItemStack(Items.fishing_rod, 0);
        GlStateManager.pushMatrix();
        try {
            applyPawTransform();
            applyBowAttachment(stack);
            Minecraft.getMinecraft().getItemRenderer().renderItem(player, stack, ItemCameraTransforms.TransformType.THIRD_PERSON);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    /**
     * No-world preview held item: the same paw transform and native item size as {@link #renderHeldItem},
     * rendered through {@link RenderItem} with ItemRenderer's 3D scale and translucent handling
     * replicated, because no player entity exists for bow-pull/fishing stages.
     */
    public void renderPreviewItem(ItemStack stack, RenderItem renderItem) {
        setHolding(stack != null);
        if (stack == null || renderItem == null || debugStance) return;
        GlStateManager.pushMatrix();
        try {
            applyPawTransform();
            applyBowAttachment(stack);
            if (renderItem.shouldRenderItemIn3D(stack)) GlStateManager.scale(2.0f, 2.0f, 2.0f);
            Block block = Block.getBlockFromItem(stack.getItem());
            boolean translucent = block != null && block.getBlockLayer() == EnumWorldBlockLayer.TRANSLUCENT;
            if (translucent) GlStateManager.depthMask(false);
            try {
                int stage = stack.getItem() == Items.bow && previewKind == GlaceonAction.Kind.BOW_DRAW
                        ? previewBowStage(previewProgress) : -1;
                if (stage < 0) {
                    renderItem.renderItem(stack, ItemCameraTransforms.TransformType.THIRD_PERSON);
                } else {
                    renderItem.renderItemModelTransform(stack, renderItem.getItemModelMesher().getModelManager()
                            .getModel(BOW_PULL_MODELS[stage]), ItemCameraTransforms.TransformType.THIRD_PERSON);
                }
            } finally {
                if (translucent) GlStateManager.depthMask(true);
            }
        } finally {
            GlStateManager.popMatrix();
        }
    }

    static int previewBowStage(float draw) {
        int ticks = (int) (GlaceonAction.clamp01(draw) * GlaceonAction.BOW_FULL_DRAW_TICKS);
        return ticks >= 18 ? 2 : ticks > 13 ? 1 : ticks > 0 ? 0 : -1;
    }

    static float bowAttachmentWeight(GlaceonAction.Kind kind, float progress, float startDraw) {
        if (kind == GlaceonAction.Kind.BOW_DRAW) return GlaceonActionPose.holdRamp(progress);
        if (kind != GlaceonAction.Kind.BOW_RELEASE) return 0f;
        float p = GlaceonAction.clamp01(progress);
        return GlaceonActionPose.holdRamp(startDraw) * (1f - p * p * (3f - 2f * p));
    }

    private void applyBowAttachment(ItemStack stack) {
        if (stack.getItem() != Items.bow || bowAttachmentWeight == 0f) return;
        float w = bowAttachmentWeight;
        // Calibrated against the native third-person bow grip and this rig's palm.
        GlStateManager.translate(BOW_X * w, BOW_Y * w, BOW_Z * w);
        GlStateManager.rotate(BOW_YAW * w, 0, 1, 0);
        GlStateManager.rotate(BOW_PITCH * w, 1, 0, 0);
        GlStateManager.rotate(BOW_ROLL * w, 0, 0, 1);
    }

    public void applyPawTransform() {
        float extra = characterScale() - 1;
        // Move the grip with the scaled body while keeping Minecraft items at their native size.
        GlStateManager.translate(pawBuffer.get(12) * extra, (pawBuffer.get(13) - GlaceonMesh.GROUND_Y) * extra,
                pawBuffer.get(14) * extra);
        GlStateManager.multMatrix(pawBuffer);
        // Preserve the vanilla held-item origin relative to the center of its hand.
        GlStateManager.translate(0, -0.1875f, 0.0625f);
    }

    @Override public void close() {
        clearTransients();
        for (DynamicTexture texture : textures) texture.deleteGlTexture();
        textures.clear();
    }
}
