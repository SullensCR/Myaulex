package myau.module.modules.combat;

import java.util.ArrayList;
import java.util.List;
import myau.Myau;
import myau.config.ClientSettings;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.LoadWorldEvent;
import myau.events.LeftClickMouseEvent;
import myau.events.RightClickMouseEvent;
import myau.events.HitBlockEvent;
import myau.events.CancelUseEvent;
import myau.events.PacketEvent;
import myau.events.TickEvent;
import myau.events.UpdateEvent;
import myau.events.PlayerActionEvent;
import myau.module.Module;
import myau.util.RotationUtil;
import myau.util.ItemUtil;
import myau.util.MoveUtil;
import myau.events.MoveInputEvent;
import myau.management.InteractionManager;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.IntProperty;
import myau.property.properties.ModeProperty;
import myau.property.properties.PercentProperty;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;

/** Functional Aura port. HUD target boxes and visual block indicators are omitted. */
public final class Aura extends Module {
    private static final int NONE = 0, VANILLA = 1, SPOOF = 2, HYPIXEL = 3, BLINK = 4, INTERACT = 5, SWAP = 6, NCP = 7;
    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }
    private EntityLivingBase target;
    private long attackDelayMs;
    private long lastSwitchNanos;
    private boolean rotationRequested;
    private boolean cameraRotationRequested;
    private boolean blocking;
    private boolean ownsLocalUse;
    private ItemStack ownedUseStack;
    private net.minecraft.client.entity.EntityPlayerSP ownedUsePlayer;
    private ItemStack blockedStack;
    private ItemStack blockedInventoryStack;
    private net.minecraft.client.entity.EntityPlayerSP blockedPlayer;
    private boolean resettingSession;
    private boolean hitRegistered;
    private boolean skipAttackThisTick;
    private boolean packetModeReady = true;
    private boolean blockAfterAttack;
    private boolean blinkReset;
    private boolean blockedThisTick;
    private int switchIndex;
    private int blockTick;
    private int currentSlot = -1;
    private int switchSlot = -1;
    private float pendingYaw;
    private float pendingPitch;
    private boolean debugLocalBlocking;
    private String debugBlockMode;

    public final ModeProperty mode = new ModeProperty("mode", 0, new String[] {"SINGLE", "SWITCH"});
    public final ModeProperty sort =
            new ModeProperty("sort", 0, new String[] {"DISTANCE", "HEALTH", "HURT_TIME", "FOV"});
    public final ModeProperty autoBlock = new LegacyBlockModeProperty();
    public final BooleanProperty autoBlockRequirePress =
            new BooleanProperty("auto-block-require-press", false);
    public final FloatProperty autoBlockRange = new FloatProperty("auto-block-range", 6.0F, 3.0F, 8.0F);
    public final BooleanProperty forceVisualBlock = new BooleanProperty("force-visual-block", false);
    public final BooleanProperty debugging = new BooleanProperty("debugging", false);
    public final FloatProperty swingRange = new FloatProperty("swing-range", 3.5F, 3.0F, 6.0F);
    public final FloatProperty attackRange = new FloatProperty("attack-range", 3.0F, 3.0F, 6.0F);
    public final IntProperty fov = new IntProperty("fov", 360, 30, 360);
    public final IntProperty targetCPS = new IntProperty("target-cps", 10, 1, 20);
    public final IntProperty switchDelay = new IntProperty("switch-delay", 150, 0, 1000);
    public final ModeProperty rotations =
            new ModeProperty("rotations", 2, new String[] {"NONE", "LEGIT", "SILENT", "LOCK_VIEW"});
    public final PercentProperty smoothing = new PercentProperty("smoothing", 0);
    public final IntProperty angleStep = new IntProperty("angle-step", 90, 30, 180);
    public final BooleanProperty throughWalls = new BooleanProperty("through-walls", true);
    public final BooleanProperty requirePress = new BooleanProperty("require-press", false);
    public final BooleanProperty allowMining = new BooleanProperty("allow-mining", true);
    public final BooleanProperty weaponsOnly = new BooleanProperty("weapons-only", true);
    public final BooleanProperty allowTools =
            new BooleanProperty("allow-tools", false, weaponsOnly::getValue);
    public final BooleanProperty inventoryCheck = new BooleanProperty("inventory-check", true);
    public final BooleanProperty movementCorrectionOption = new BooleanProperty("movement-correction", true);

    public Aura() {
        super("Aura", false);
        movementCorrectionOption.setDisplayName("Movement Correction");
        autoBlockRequirePress.childOf(autoBlock);
        autoBlockRange.childOf(autoBlock);
        forceVisualBlock.childOf(autoBlock);
        debugging.childOf(autoBlock);
        smoothing.childOf(rotations);
        angleStep.childOf(rotations);
        allowTools.childOf(weaponsOnly);
        useClientSettings(ClientSettings.UNLOCK_INTERACTIONS, ClientSettings.INTERACTION_ROTATION,
                ClientSettings.INTERACTION_SNAP_STEP, ClientSettings.MULTI_MODULE_ACTIONS,
                ClientSettings.RAYCAST, ClientSettings.TARGET_PLAYERS, ClientSettings.TARGET_ENTITIES,
                ClientSettings.TEAMMATES, ClientSettings.NPC_DETECTION, ClientSettings.HEALTH_SOURCE);
    }

    /** This module's Movement correction policy; off keeps physics on the camera yaw. */
    private boolean movementCorrection() {
        return movementCorrectionOption.getValue();
    }

    public EntityLivingBase getTarget() {
        return target;
    }

    public boolean shouldForceVisualBlock() {
        return forceVisualBlock.getValue() && isOperational() && mc().thePlayer != null
                && !mc().thePlayer.isDead && !mc().thePlayer.isRiding() && canAttack() && blockModeIntent();
    }
    public long getScheduledAttackDelayMs() {
        return 1000L / targetCPS.getValue();
    }

    private boolean blockModeIntent() {
        return autoBlock.getValue() != NONE && target != null && valid(target)
                && hasBlockTarget() && canBlock()
                && (!autoBlockRequirePress.getValue() || manualUsePressed());
    }

    private boolean manualUsePressed() {
        return mc().currentScreen == null
                && Myau.inputs().physicalDown(mc().gameSettings.keyBindUseItem);
    }

    private boolean hasBlockTarget() {
        if (target != null && RotationUtil.distanceToEntity(target) <= autoBlockRange.getValue())
            return true;
        for (Object entity : mc().theWorld.loadedEntityList)
            if (entity instanceof EntityLivingBase living && valid(living)
                    && RotationUtil.distanceToEntity(living) <= autoBlockRange.getValue())
                return true;
        return false;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        Minecraft mc = mc();
        if (!isOperational())
            return;
        if (mc.thePlayer == null || mc.theWorld == null || mc.thePlayer.isDead || !Myau.gameplayAllowed(this)) {
            resetCombat(true, mc.thePlayer == null || mc.theWorld == null ? "session unavailable"
                    : mc.thePlayer.isDead ? "player died" : "overlay active");
            return;
        }
        observeLocalBlockState();
        if (event.getType() == EventType.PRE) {
            if (attackDelayMs > 0)
                attackDelayMs -= 50L;
            skipAttackThisTick = false;
            blockAfterAttack = false;
            blockedThisTick = false;
            boolean switchElapsed =
                    System.nanoTime() - lastSwitchNanos >= switchDelay.getValue() * 1_000_000L;
            boolean timedSwitch = mode.getValue() == 1 && hitRegistered && switchElapsed;
            if (target == null || !valid(target) || !inCombatRange(target) || switchElapsed) {
                List<EntityLivingBase> candidates = new ArrayList<>();
                for (Object object : mc.theWorld.loadedEntityList)
                    if (object instanceof EntityLivingBase && valid((EntityLivingBase) object))
                        candidates.add((EntityLivingBase) object);
                candidates.sort(this::compareTargets);
                if (!candidates.isEmpty()) {
                    if (mode.getValue() == 1 && target != null && timedSwitch && candidates.size() > 1) {
                        int current = candidates.indexOf(target);
                        switchIndex = current < 0 ? 0 : (current + 1) % candidates.size();
                    } else
                        switchIndex = 0;
                    target = candidates.get(switchIndex);
                    hitRegistered = false;
                } else
                    target = null;
                lastSwitchNanos = System.nanoTime();
            }
            rotationRequested = false;
            packetModeReady = true;
            return;
        }
    }

    private boolean resetBlinkBuffer() {
        if (!Myau.packets().blink.ownedBy(this))
            return false;
        Myau.packets().blink.release(this, true);
        return Myau.packets().blink.acquire(this);
    }

    @EventTarget(Priority.LOW)
    public void onUpdate(UpdateEvent event) {
        if (!isOperational() || mc().thePlayer == null || mc().theWorld == null || mc().thePlayer.isDead
                || !Myau.gameplayAllowed(this))
            return;
        if (event.getType() == EventType.PRE) {
            cameraRotationRequested = false;
            if (target == null || !valid(target)) {
                Myau.rotations().cancelOwner(this);
                Myau.rotationState().releaseOwner(this);
                rotationRequested = false;
                return;
            }
            if (rotations.getValue() == 1 || rotations.getValue() == 3) {
                float[] camera = RotationUtil.rotationsToBox(target.getEntityBoundingBox(), event.getYaw(),
                        event.getPitch(), angleStep.getValue(), smoothing.getValue() / 100F);
                pendingYaw = camera[0];
                pendingPitch = camera[1];
                cameraRotationRequested = Myau.rotations().requestRotation(this, pendingYaw, pendingPitch,
                        rotations.getValue() == 3 ? 1 : 0, rotations.getValue() == 3);
            }
            if (rotations.getValue() == 2 || rotations.getValue() == 3)
                requestTargetRotation(event);
            if ((movementCorrection() || rotations.getValue() == 3) && rotationRequested)
                event.requestMovementYaw(this, pendingYaw);
            return;
        }
        if (event.getType() == EventType.POST && autoBlock.getValue() == NCP && blockAfterAttack) {
            if (canAttack() && canBlock() && rotationWinner()
                    && mc().thePlayer == blockedPlayer && mc().thePlayer.getHeldItem() == blockedInventoryStack
                    && RotationUtil.distanceToEntity(target) <= autoBlockRange.getValue()
                    && Myau.combatActions().ownsUse(this)
                    && (!autoBlockRequirePress.getValue() || manualUsePressed())) {
                var random = java.util.concurrent.ThreadLocalRandom.current();
                sendInteractBlock(new net.minecraft.util.Vec3(Math.round(50F - random.nextFloat() * 100F) / 100D,
                        Math.round(200F - random.nextFloat() * 200F) / 100D,
                        Math.round(50F - random.nextFloat() * 100F) / 100D));
            } else {
                releaseBlock("NCP reblock conditions failed");
            }
            blockAfterAttack = false;
        }
        if (event.getType() == EventType.POST && blinkReset) {
            blinkReset = false;
            if (!resetBlinkBuffer())
                packetModeReady = false;
        }
    }

    @EventTarget(Priority.LOW)
    public void onPlayerAction(PlayerActionEvent ignored) {
        if (!Myau.isCurrentPlayerUpdate(mc().thePlayer) || !isOperational() || mc().thePlayer == null || mc().theWorld == null || mc().thePlayer.isDead
                || !Myau.gameplayAllowed(this) || mc().thePlayer.isRiding())
            return;
        if (target == null || !canAttack() || !rotationWinner()) {
            if (blocking && (target == null || !valid(target) || !inCombatRange(target) || !canAttack()))
                releaseBlock(target == null ? "no target" : "attack conditions failed");
            Myau.combatActions().releaseOwner(this);
            if (!blocking) {
                Myau.hotbar().releaseOwner(this);
                Myau.inputs().releaseOwner(this);
                Myau.combatActions().releaseOwner(this);
                Myau.packets().releaseOwner(this, true);
                currentSlot = -1;
                switchSlot = -1;
            }
            return;
        }
        updateBlockState();
        if (!packetModeReady || mc().thePlayer.isUsingItem() && !ownsLocalUse) {
            Myau.combatActions().releaseOwner(this);
            return;
        }
        if (!skipAttackThisTick && attackDelayMs <= 0
                && (!blocking || autoBlock.getValue() == VANILLA || autoBlock.getValue() == NCP)
                && RotationUtil.distanceToEntity(target) <= swingRange.getValue()
                && Myau.combatActions().claimAttack(this))
            doAttack();
        if (blockAfterAttack && autoBlock.getValue() != NCP)
            sendBlock();
        if (autoBlock.getValue() == HYPIXEL && blockedThisTick && Myau.packets().blink.ownedBy(this))
            resetBlinkBuffer();
    }

    private void requestTargetRotation(UpdateEvent event) {
        float[] aim = RotationUtil.rotationsToBox(target.getEntityBoundingBox(), event.getYaw(),
                event.getPitch(), angleStep.getValue(), smoothing.getValue() / 100F);
        pendingYaw = aim[0];
        pendingPitch = aim[1];
        rotationRequested = event.requestRotation(this, pendingYaw, pendingPitch, 1);
    }

    private boolean rotationWinner() {
        // Multi Module Actions: losing ownership does not block the action, which then uses the
        // winner's aim instead. Without it the old ownership requirement still applies.
        if (Myau.multiModuleActions(this)) return true;
        boolean requiresServerRotation = rotations.getValue() == 2 || rotations.getValue() == 3;
        boolean requiresCameraRotation = rotations.getValue() == 1 || rotations.getValue() == 3;
        return (!requiresServerRotation || rotationRequested && Myau.rotationState().ownsRotation(this))
                && (!requiresCameraRotation
                        || cameraRotationRequested && Myau.rotations().ownsRotation(this));
    }

    /** Unlock Interactions mode for an aim this module does not currently own. */
    private boolean interactionAimPermits(float[] aim) {
        if (Myau.rotationState().ownsRotation(this) || Myau.rotations().ownsRotation(this)) return true;
        boolean contested = Myau.rotationState().active() || Myau.rotations().rotationOwner() != null;
        return !contested || Myau.interactions().aim(this, aim[0], aim[1]);
    }

    private boolean canAttack() {
        Minecraft mc = mc();
        if (target == null || !valid(target) || mc.thePlayer == null || mc.theWorld == null
                || !Myau.gameplayAllowed(this))
            return false;
        if (requirePress.getValue() && !mc.gameSettings.keyBindAttack.isKeyDown())
            return false;
        if (inventoryCheck.getValue()
                && mc.currentScreen instanceof net.minecraft.client.gui.inventory.GuiContainer)
            return false;
        if (mc.playerController.getIsHittingBlock() || Myau.packets().playerState.conflictsWith(this))
            return false;
        ItemStack held = mc.thePlayer.getHeldItem();
        if (mc.thePlayer.isUsingItem() && held != null
                && (held.getItem() instanceof net.minecraft.item.ItemFood
                        || held.getItem() instanceof net.minecraft.item.ItemBow
                        || held.getItem() instanceof net.minecraft.item.ItemPotion))
            return false;
        if (allowMining.getValue() && mc.gameSettings.keyBindAttack.isKeyDown() && mc.objectMouseOver != null
                && mc.objectMouseOver.typeOfHit
                        == net.minecraft.util.MovingObjectPosition.MovingObjectType.BLOCK)
            return false;
        if (weaponsOnly.getValue()
                && !ItemUtil.isCombatWeapon(mc().thePlayer == null ? null : mc().thePlayer.getHeldItem())
                && !(allowTools.getValue()
                        && ItemUtil.isTool(mc().thePlayer == null ? null : mc().thePlayer.getHeldItem())))
            return false;
        return true;
    }

    private boolean valid(EntityLivingBase entity) {
        Minecraft mc = mc();
        if (!Myau.targetManager().isValidEntity(entity))
            return false;
        if (RotationUtil.distanceToEntity(entity) > Math.max(swingRange.getValue(), autoBlockRange.getValue())
                || RotationUtil.angleToEntity(entity) > fov.getValue())
            return false;
        if (!throughWalls.getValue() && RotationUtil.rayTrace(entity) != null)
            return false;
        return Myau.targetManager().isTarget(entity, this, myau.management.TargetManager.Use.ACTION);
    }

    private int targetTier(EntityLivingBase entity) {
        if (RotationUtil.distanceToBox(entity.getEntityBoundingBox()) <= attackRange.getValue())
            return 0;
        if (RotationUtil.distanceToEntity(entity) <= swingRange.getValue())
            return 1;
        return 2;
    }

    private float healthScore(EntityLivingBase entity) {
        return Myau.health().health(entity, this) * 20.0F / Math.max(1, entity.getTotalArmorValue());
    }

    private boolean inCombatRange(EntityLivingBase entity) {
        return RotationUtil.distanceToEntity(entity)
                <= Math.max(attackRange.getValue(), swingRange.getValue());
    }
    private int compareTargets(EntityLivingBase a, EntityLivingBase b) {
        int tierA = targetTier(a), tierB = targetTier(b);
        if (tierA != tierB)
            return Integer.compare(tierA, tierB);
        boolean explicitA = Myau.targetManager().isExplicitTarget(a),
                explicitB = Myau.targetManager().isExplicitTarget(b);
        if (explicitA != explicitB)
            return explicitA ? -1 : 1;
        int result = 0;
        switch (sort.getValue()) {
            case 1:
                result = Float.compare(healthScore(a), healthScore(b));
                break;
            case 2:
                result = Integer.compare(a.hurtResistantTime, b.hurtResistantTime);
                break;
            case 3:
                result = Float.compare(RotationUtil.angleToEntity(a), RotationUtil.angleToEntity(b));
                break;
            default:
                break;
        }
        return result != 0
                ? result
                : Double.compare(RotationUtil.distanceToEntity(a), RotationUtil.distanceToEntity(b));
    }

    private void doAttack() {
        Minecraft mc = mc();
        if (target == null || !canAttack())
            return;
        if (!interactionAimPermits(RotationUtil.rotationsToBox(target.getEntityBoundingBox(),
                mc.thePlayer.rotationYaw, mc.thePlayer.rotationPitch, angleStep.getValue(), 0F)))
            return;
        float yaw = mc.thePlayer.rotationYaw, pitch = mc.thePlayer.rotationPitch;
        boolean externalRotation = Myau.rotationState().active() && !Myau.rotationState().ownsRotation(this);
        if (Myau.rotationState().active()) {
            yaw = Myau.rotationState().serverYaw();
            pitch = Myau.rotationState().serverPitch();
        }
        net.minecraft.util.AxisAlignedBB box =
                target.getEntityBoundingBox().expand(target.getCollisionBorderSize(),
                        target.getCollisionBorderSize(), target.getCollisionBorderSize());
        boolean strictHit = RotationUtil.rayTrace(target.getEntityBoundingBox(), yaw, pitch, attackRange.getValue()) != null;
        // Raycast requires the action's resolved aim to intersect its intended target. With
        // Multi Module Actions the attempt uses the winning aim even when it does not intersect;
        // the server may still reject that attempt.
        boolean attempt = strictHit || !Myau.raycast(this)
                && (Myau.multiModuleActions(this) || !externalRotation && rotations.getValue() == 0);
        boolean attack = RotationUtil.distanceToBox(target.getEntityBoundingBox()) <= attackRange.getValue()
                && attempt
                && (throughWalls.getValue() || RotationUtil.rayTrace(target) == null);
        if (RotationUtil.distanceToEntity(target) <= swingRange.getValue())
            mc.thePlayer.swingItem();
        boolean successful = attack && Myau.combatActions().attack(this, target);
        if (successful) {
            hitRegistered = true;
            if (interactionReblock() && blockAfterAttack) {
                sendInteractBlock(RotationUtil.rayTrace(box, yaw, pitch, 8.0));
                blockAfterAttack = false;
            }
        }
        attackDelayMs += 1000L / targetCPS.getValue();
    }

    /**
     * Modes that renew the post-attack block through the interaction pair, as V1's
     * {@code interactAttack} did. VANILLA keeps its input hold and its own C08.
     */
    private boolean interactionReblock() {
        int mode = autoBlock.getValue();
        return mode == SPOOF || mode == HYPIXEL || mode == BLINK || mode == INTERACT || mode == SWAP;
    }

    private void sendInteractBlock(net.minecraft.util.MovingObjectPosition hit) {
        if (hit == null || target == null) return;
        sendInteractBlock(new net.minecraft.util.Vec3(hit.hitVec.xCoord - target.posX,
                hit.hitVec.yCoord - target.posY, hit.hitVec.zCoord - target.posZ));
    }

    private void sendInteractBlock(net.minecraft.util.Vec3 relativeHit) {
        if (target == null || mc().thePlayer == null
                || blocking && !blockAfterAttack
                || !Myau.combatActions().ownsUse(this))
            return;
        mc().playerController.myauSyncCurrentPlayItem();
        mc().thePlayer.sendQueue.addToSendQueue(new C02PacketUseEntity(target, relativeHit));
        mc().thePlayer.sendQueue.addToSendQueue(
                new C02PacketUseEntity(target, C02PacketUseEntity.Action.INTERACT));
        sendBlock();
    }

    private void updateBlockState() {
        int mode = autoBlock.getValue();
        if (mode == NONE) {
            releaseBlock("autoblock disabled");
            return;
        }
        if (target == null) {
            releaseBlock("no target");
            return;
        }
        if (!hasBlockTarget()) {
            releaseBlock("target outside block range");
            return;
        }
        if (!canBlock()) {
            releaseBlock("sword block unavailable");
            return;
        }
        if (!canAttack()) {
            releaseBlock("attack conditions failed");
            return;
        }
        if (autoBlockRequirePress.getValue() && !manualUsePressed()) {
            releaseBlock("block press released");
            return;
        }
        if (!Myau.combatActions().claimUse(this)) {
            packetModeReady = false;
            Myau.combatActions().releaseOwner(this);
            return;
        }
        if (mc().thePlayer.isUsingItem() && !ownsLocalUse && !blocking) {
            boolean needsSlot = mode == INTERACT || mode == SWAP
                    || mode == HYPIXEL && Myau.modules().getModule(myau.module.modules.movement.NoSlow.class).isOperational()
                    || mode == SPOOF && findEmpty() != mc().thePlayer.inventory.currentItem;
            boolean needsBuffer = mode == HYPIXEL || mode == BLINK || mode == INTERACT;
            if (mode == SWAP && findSword() < 0
                    || mode == VANILLA && !Myau.inputs().hold(this, mc().gameSettings.keyBindUseItem)
                    || needsSlot && !Myau.hotbar().select(this, mc().thePlayer.inventory.currentItem, true)
                    || needsBuffer && !Myau.packets().blink.acquire(this)) {
                packetModeReady = false;
                Myau.hotbar().releaseOwner(this);
                Myau.inputs().releaseOwner(this);
                Myau.combatActions().releaseOwner(this);
                return;
            }
            // The manual block supplies the opening block; retain the mode's buffer and resume its next phase.
            startLocalBlock(mc().thePlayer.getHeldItem());
            ownsLocalUse = true;
            ownedUseStack = blockedStack;
            ownedUsePlayer = blockedPlayer;
            blocking = true;
            blockTick = switch (mode) {
                case SPOOF, HYPIXEL, BLINK, INTERACT, SWAP -> 1;
                default -> 0;
            };
        }
        if (mode == NCP) {
            // Sigma releases server use in PRE without clearing the local blocking pose.
            if (blocking) {
                mc().playerController.myauSyncCurrentPlayItem();
                sendOwnedReleasePacket();
                if (debugging.getValue())
                    logBlockDebug("releasing server block", "NCP per-tick cycle, release-intent=true", blockDebugContext());
            }
            startLocalBlock(mc().thePlayer.getHeldItem());
            blockAfterAttack = true;
            return;
        }
        if (mode == VANILLA) {
            if (Myau.inputs().hold(this, mc().gameSettings.keyBindUseItem) && !blocking)
                blockAfterAttack = true;
            return;
        }
        if (mode == SPOOF) {
            int held = mc().thePlayer.inventory.currentItem;
            if (mc().playerController.myauCurrentPlayerItem() != held
                    || blocking && blockTick != 0 || attackDelayMs > 0 && attackDelayMs <= 50L) {
                blockTick = 0;
            } else {
                if (!selectServerSlot(findEmpty()) || !selectServerSlot(held)) {
                    packetModeReady = false;
                    Myau.hotbar().releaseOwner(this);
                    return;
                }
                Myau.hotbar().releaseOwner(this);
                blockAfterAttack = true;
                blockTick = 1;
            }
            return;
        }
        if (mode == HYPIXEL || mode == BLINK) {
            if (mc().playerController.getIsHittingBlock())
                return;
            if (blockTick == 0) {
                if (!Myau.packets().blink.ownedBy(this) && !Myau.packets().blink.acquire(this)) {
                    packetModeReady = false;
                    releaseBlock("blink ownership rejected");
                    return;
                }
                blockAfterAttack = !blocking;
                if (mode == HYPIXEL)
                    blockedThisTick = true;
                else
                    blinkReset = true;
                blockTick = 1;
            } else {
                int phase = blockTick;
                boolean wasBlocking = blocking;
                if (blocking) {
                    var noSlow = Myau.modules().getModule(myau.module.modules.movement.NoSlow.class);
                    if (mode == HYPIXEL && noSlow.isOperational()) {
                        int held = mc().thePlayer.inventory.currentItem;
                        int away = (held + java.util.concurrent.ThreadLocalRandom.current().nextInt(1, 9)) % 9;
                        if (!selectServerSlot(away) || !selectServerSlot(held)) {
                            packetModeReady = false;
                            return;
                        }
                        sendOwnedReleasePacket();
                        Myau.hotbar().releaseOwner(this);
                    } else
                        stopBlocking("block phase");
                }
                blockTick = phase;
                if (wasBlocking)
                    skipAttackThisTick = true;
                if (attackDelayMs <= 50L)
                    blockTick = 0;
            }
            return;
        }
        if (mode == INTERACT) {
            if (!Myau.hotbar().select(this, mc().thePlayer.inventory.currentItem, true)) {
                packetModeReady = false;
                return;
            }
            if (!Myau.packets().blink.ownedBy(this) && !Myau.packets().blink.acquire(this)) {
                packetModeReady = false;
                releaseBlock("blink ownership rejected");
                return;
            }
            if (blockTick == 0) {
                blockTick = 1;
                blinkReset = true;
                blockAfterAttack = !blocking;
            } else if (blockTick == 1) {
                if (blocking) {
                    switchSlot = mc().thePlayer.inventory.currentItem;
                    int away = findEmpty();
                    if (!selectServerSlot(away)) {
                        packetModeReady = false;
                        releaseBlock("away slot unavailable");
                        return;
                    }
                    skipAttackThisTick = true;
                }
                if (attackDelayMs <= 50L)
                    blockTick = 0;
            }
            return;
        }
        if (mode == SWAP) {
            int sword = findSword();
            if (sword < 0) {
                releaseBlock("no second sword");
                return;
            }
            if (!Myau.hotbar().select(this, mc().thePlayer.inventory.currentItem, true)) {
                packetModeReady = false;
                return;
            }
            if (blockTick == 0) {
                blockTick = 1;
                blockAfterAttack = !blocking;
            } else if (blockTick == 1) {
                if (!blocking) {
                    blockAfterAttack = true;
                    return;
                }
                if (attackDelayMs <= 50L) {
                    int original = mc().thePlayer.inventory.currentItem;
                    if (!selectServerSlot(sword)) {
                        packetModeReady = false;
                        Myau.combatActions().releaseOwner(this);
                        return;
                    }
                    if (!sendBlock(sword >= 0 ? mc().thePlayer.inventory.getStackInSlot(sword) : null)) {
                        packetModeReady = false;
                        return;
                    }
                    switchSlot = original;
                    blockTick = 0;
                    skipAttackThisTick = true;
                }
            }
        }
    }

    private boolean selectServerSlot(int slot) {
        if (mc().thePlayer == null || slot < 0 || slot > 8
                || !Myau.hotbar().select(this, mc().thePlayer.inventory.currentItem, true))
            return false;
        mc().playerController.myauSetCurrentPlayerItem(slot);
        mc().thePlayer.sendQueue.addToSendQueue(new C09PacketHeldItemChange(slot));
        return true;
    }
    private boolean canBlock() {
        return mc().thePlayer != null && mc().playerController != null && mc().thePlayer.getHeldItem() != null
                && mc().thePlayer.getHeldItem().getItem() instanceof ItemSword
                && !mc().playerController.getIsHittingBlock()
                && (!mc().thePlayer.isUsingItem() || ownsLocalUse || blocking
                        || mc().thePlayer.getItemInUse() == mc().thePlayer.getHeldItem());
    }
    private int findSword() {
        for (int i = 0; i < 9; i++) {
            if (i == mc().thePlayer.inventory.currentItem)
                continue;
            ItemStack stack = mc().thePlayer.inventory.getStackInSlot(i);
            if (stack != null && stack.getItem() instanceof ItemSword)
                return i;
        }
        return -1;
    }
    private void sendBlock() {
        sendBlock(mc().thePlayer == null ? null : mc().thePlayer.getHeldItem());
    }
    private boolean sendBlock(ItemStack held) {
        if (blocking && !blockAfterAttack
                || mc().thePlayer == null || held == null || !Myau.combatActions().claimUse(this))
            return false;
        if (mc().playerController.myauCurrentPlayerItem() == mc().thePlayer.inventory.currentItem)
            mc().playerController.myauSyncCurrentPlayItem();
        sendOwnedBlockPacket(new C08PacketPlayerBlockPlacement(held));
        startLocalBlock(held);
        blocking = true;
        if (debugging.getValue()) {
            debugBlockMode = autoBlock.getModeString();
            debugLocalBlocking = hasLocalSwordUse();
            logBlockDebug("blocking sword", "block intent", blockDebugContext());
        }
        return true;
    }

    private void startLocalBlock(ItemStack held) {
        blockedStack = held;
        blockedInventoryStack = mc().thePlayer.getHeldItem();
        blockedPlayer = mc().thePlayer;
        if (!mc().thePlayer.isUsingItem()) {
            mc().thePlayer.setItemInUse(held, held.getMaxItemUseDuration());
            ownsLocalUse = true;
            ownedUseStack = held;
            ownedUsePlayer = mc().thePlayer;
        }
    }
    private int findEmpty() {
        int held = mc().thePlayer.inventory.currentItem;
        for (int slot = 0; slot < 9; slot++) {
            if (slot != held && mc().thePlayer.inventory.getStackInSlot(slot) == null)
                return slot;
        }
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc().thePlayer.inventory.getStackInSlot(slot);
            if (slot != held && stack != null && !stack.hasDisplayName())
                return slot;
        }
        return Math.floorMod(held - 1, 9);
    }
    private void releaseBlock(String reason) {
        releaseBlock(reason, null);
    }

    private void releaseBlock(String reason, String debugContext) {
        boolean ownedBlock = blocking || ownsLocalUse;
        if (ownedBlock && debugContext == null)
            debugContext = blockDebugContext();
        boolean releaseIntent = false;
        if (ownedBlock && mc().thePlayer != null && mc().thePlayer == blockedPlayer
                && (mc().thePlayer.getHeldItem() == blockedStack
                        || mc().thePlayer.getHeldItem() == blockedInventoryStack
                                && mc().thePlayer.getItemInUse() == ownedUseStack)) {
            sendOwnedReleasePacket();
            releaseIntent = true;
            if (ownsLocalUse && mc().thePlayer == ownedUsePlayer
                    && (mc().thePlayer.getHeldItem() == ownedUseStack
                            || mc().thePlayer.getHeldItem() == blockedInventoryStack
                                    && mc().thePlayer.getItemInUse() == ownedUseStack)
                    && mc().thePlayer.isUsingItem() && mc().thePlayer.getItemInUse() == ownedUseStack)
                mc().thePlayer.stopUsingItem();
        }
        if (ownedBlock && debugContext != null)
            logBlockDebug("unblocking sword", reason + ", release-intent=" + releaseIntent, debugContext);
        debugLocalBlocking = false;
        debugBlockMode = null;
        ownsLocalUse = false;
        ownedUseStack = null;
        ownedUsePlayer = null;
        blockedStack = null;
        blockedInventoryStack = null;
        blockedPlayer = null;
        blocking = false;
        blockTick = 0;
        blinkReset = false;
        blockedThisTick = false;
        Myau.packets().releaseOwner(this, true);
        Myau.inputs().releaseOwner(this);
        Myau.hotbar().releaseOwner(this);
        if (currentSlot >= 0 || switchSlot >= 0) {
            int restored = mc().thePlayer == null ? 0 : mc().thePlayer.inventory.currentItem;
            if (mc().thePlayer != null) {
                mc().playerController.myauSetCurrentPlayerItem(restored);
                mc().thePlayer.sendQueue.addToSendQueue(new C09PacketHeldItemChange(restored));
            }
            currentSlot = -1;
            switchSlot = -1;
        }
    }

    /** Stop item use without releasing the active mode's packet and slot claims. */
    private void stopBlocking(String reason) {
        boolean releaseIntent = false;
        if (blocking && mc().thePlayer != null && mc().thePlayer == blockedPlayer
                && (mc().thePlayer.getHeldItem() == blockedStack
                        || mc().thePlayer.getHeldItem() == blockedInventoryStack
                                && mc().thePlayer.getItemInUse() == ownedUseStack)) {
            sendOwnedReleasePacket();
            releaseIntent = true;
        }
        clearLocalBlock(reason, releaseIntent);
    }

    private void clearLocalBlock(String reason, boolean releaseIntent) {
        boolean ownedBlock = blocking;
        String debugContext = ownedBlock ? blockDebugContext() : null;
        if (ownsLocalUse && mc().thePlayer != null && mc().thePlayer == ownedUsePlayer
                && mc().thePlayer.getItemInUse() == ownedUseStack)
            mc().thePlayer.stopUsingItem();
        if (ownedBlock && debugContext != null)
            logBlockDebug("unblocking sword", reason + ", release-intent=" + releaseIntent, debugContext);
        debugLocalBlocking = false;
        debugBlockMode = null;
        ownsLocalUse = false;
        ownedUseStack = null;
        ownedUsePlayer = null;
        blockedStack = null;
        blockedInventoryStack = null;
        blockedPlayer = null;
        blocking = false;
    }

    private boolean hasLocalSwordUse() {
        Minecraft client = mc();
        return client != null && blockedPlayer != null && client.thePlayer == blockedPlayer
                && blockedStack != null && blockedStack.getItem() instanceof ItemSword
                && blockedPlayer.getItemInUse() == blockedStack;
    }

    private void observeLocalBlockState() {
        if (!debugging.getValue())
            return;
        boolean localBlocking = hasLocalSwordUse();
        if (blocking && debugLocalBlocking && !localBlocking) {
            var player = mc().thePlayer;
            String reason = player != blockedPlayer ? "player changed"
                    : player.getHeldItem() != blockedInventoryStack ? "held item changed outside Aura"
                    : player.getItemInUse() == null ? "item use cleared outside Aura" : "item use replaced outside Aura";
            logBlockDebug("local sword unblocked", reason + ", release-intent=false", blockDebugContext());
        }
        debugLocalBlocking = localBlocking;
    }

    private String blockDebugContext() {
        if (!debugging.getValue())
            return null;
        Minecraft client = mc();
        var player = client == null ? null : client.thePlayer;
        return "mode=" + (debugBlockMode == null ? autoBlock.getModeString() : debugBlockMode)
                + ", tick=" + (player == null ? "none" : player.ticksExisted)
                + ", attack-delay=" + attackDelayMs + "ms, phase=" + blockTick
                + ", hurt-time=" + (player == null ? "none" : player.hurtTime)
                + ", target-hurt-time=" + (target == null ? "none" : target.hurtTime)
                + ", local-sword-use=" + hasLocalSwordUse();
    }

    private void logBlockDebug(String action, String reason, String context) {
        if (debugging.getValue() && context != null)
            myau.util.ChatUtil.sendFormatted("Aura Autoblock: " + action + " (" + reason + "; " + context + ")");
    }

    private void sendOwnedReleasePacket() {
        C07PacketPlayerDigging packet = new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN);
        Myau.packets().playerState.sendOwned(this, packet, mc().thePlayer.sendQueue::addToSendQueue);
    }
    private void sendOwnedBlockPacket(C08PacketPlayerBlockPlacement packet) {
        Myau.packets().playerState.sendOwned(this, packet, mc().thePlayer.sendQueue::addToSendQueue);
    }

    @EventTarget
    public void onMove(MoveInputEvent event) {
        if (isOperational() && movementCorrection() && rotations.getValue() != 3
                && Myau.rotationState().active() && Myau.rotationState().ownsRotation(this))
            MoveUtil.fixStrafe(Myau.rotationState().serverYaw(), this);
    }

    @EventTarget(Priority.LOWEST)
    public void onPacket(PacketEvent event) {
        if (!isOperational() || event.isCancelled())
            return;
        if (event.getType() == EventType.SEND && event.getPacket() instanceof C09PacketHeldItemChange slot
                && autoBlock.getValue() != NCP) {
            if (blocking || ownsLocalUse)
                clearLocalBlock("held slot changed", false);
            if (mc().thePlayer != null && slot.getSlotId() == mc().thePlayer.inventory.currentItem)
                switchSlot = -1;
        }
    }

    private boolean shouldCancelUserClick() {
        return isOperational()
                && ((blocking && Myau.combatActions().ownsUse(this))
                        || target != null && valid(target) && canAttack());
    }
    @EventTarget
    public void onLeftClick(LeftClickMouseEvent event) {
        if (shouldCancelUserClick())
            event.setCancelled(true);
    }
    @EventTarget
    public void onRightClick(RightClickMouseEvent event) {
        if (shouldCancelUserClick())
            event.setCancelled(true);
    }
    @EventTarget
    public void onHitBlock(HitBlockEvent event) {
        if (shouldCancelUserClick())
            event.setCancelled(true);
    }
    @EventTarget
    public void onCancelUse(CancelUseEvent event) {
        if (isOperational() && (blocking || autoBlock.getValue() == NCP && blockAfterAttack)
                && ownsLocalUse && mc().thePlayer == ownedUsePlayer
                && mc().thePlayer != null && mc().thePlayer.getHeldItem() == ownedUseStack
                && mc().thePlayer.isUsingItem() && Myau.combatActions().claimUse(this))
            event.setCancelled(true);
    }

    @EventTarget
    public void onLoadWorld(LoadWorldEvent event) {
        resetCombat(false, "world change");
    }
    @Override
    public void onEnabled() {
        resetCombat(false, "module enabled");
    }
    @Override
    public void onDisabled() {
        resetCombat(!resettingSession, resettingSession ? "session reset" : "module disabled");
    }
    @Override
    public void resetSession() {
        resettingSession = true;
        try {
            resetCombat(false, "session reset");
            super.resetSession();
        } finally {
            resettingSession = false;
        }
    }
    @Override
    public void verifyValue(String value) {
        if (forceVisualBlock.getName().equals(value))
            return;
        if (debugging.getName().equals(value)) {
            // Changing diagnostics must not restart Aura or release its block.
            debugBlockMode = debugging.getValue() && blocking ? autoBlock.getModeString() : null;
            debugLocalBlocking = debugging.getValue() && hasLocalSwordUse();
            return;
        }
        if (autoBlock.getName().equals(value)) {
            releaseBlock("autoblock mode changed");
        }
        if (swingRange.getName().equals(value) && swingRange.getValue() < attackRange.getValue())
            attackRange.setValue(swingRange.getValue());
        if (attackRange.getName().equals(value) && swingRange.getValue() < attackRange.getValue())
            swingRange.setValue(attackRange.getValue());
        super.verifyValue(value);
    }
    private void resetCombat(boolean release, String reason) {
        String debugContext = blocking ? blockDebugContext() : null;
        target = null;
        blockTick = 0;
        hitRegistered = false;
        attackDelayMs = 0;
        lastSwitchNanos = 0;
        rotationRequested = false;
        cameraRotationRequested = false;
        switchIndex = 0;
        blinkReset = false;
        blockedThisTick = false;
        blockAfterAttack = false;
        if (release)
            releaseBlock(reason, debugContext);
        else {
            if (blocking && debugContext != null)
                logBlockDebug("unblocking sword", reason + ", release-intent=false", debugContext);
            debugLocalBlocking = false;
            debugBlockMode = null;
            blocking = false;
            ownsLocalUse = false;
            ownedUseStack = null;
            ownedUsePlayer = null;
            blockedStack = null;
            blockedInventoryStack = null;
            blockedPlayer = null;
            currentSlot = -1;
            switchSlot = -1;
        }
        Myau.rotations().cancelOwner(this);
        Myau.rotationState().releaseOwner(this);
        Myau.combatActions().releaseOwner(this);
    }
    private static final class LegacyBlockModeProperty extends ModeProperty {
        LegacyBlockModeProperty() {
            super("auto-block", 2,
                    new String[] {"NONE", "VANILLA", "SPOOF", "HYPIXEL", "BLINK", "INTERACT", "SWAP", "NCP"});
        }
        @Override
        public boolean parseString(String value) {
            if ("FAKE".equalsIgnoreCase(value) || "LEGIT".equalsIgnoreCase(value)
                    || "LAG_LEGIT".equalsIgnoreCase(value) || "LAG".equalsIgnoreCase(value)
                    || "LAG_NEW".equalsIgnoreCase(value))
                return setValue(NONE);
            return super.parseString(value);
        }
    }
}
