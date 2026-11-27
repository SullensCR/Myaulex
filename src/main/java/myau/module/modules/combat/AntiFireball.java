package myau.module.modules.combat;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.LoadWorldEvent;
import myau.events.TickEvent;
import myau.events.UpdateEvent;
import myau.events.PlayerActionEvent;
import myau.module.Module;
import myau.util.RotationUtil;
import myau.util.ItemUtil;
import myau.util.MoveUtil;
import myau.events.MoveInputEvent;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.IntProperty;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.network.play.client.C0APacketAnimation;

public final class AntiFireball extends Module {
    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }
    private final Set<EntityFireball> far = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<EntityFireball> near = Collections.newSetFromMap(new IdentityHashMap<>());
    private EntityFireball target;
    private boolean rotationRequested;
    public final FloatProperty range = new FloatProperty("range", 5.0F, 3.0F, 8.0F);
    public final IntProperty fov = new IntProperty("fov", 360, 1, 360);
    public final BooleanProperty rotations = new BooleanProperty("rotations", true);
    public final BooleanProperty swing = new BooleanProperty("swing", true);
    public final BooleanProperty movementCorrectionOption = new BooleanProperty("movement-correction", true);

    public AntiFireball() {
        super("AntiFireball", false);
        movementCorrectionOption.setDisplayName("Movement Correction");
    }

    /** This module's Movement correction policy; off keeps physics on the camera yaw. */
    private boolean movementCorrection() {
        return movementCorrectionOption.getValue();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (!isOperational() || event.getType() != EventType.PRE)
            return;
        if (mc().thePlayer == null || mc().thePlayer.isDead || mc().theWorld == null
                || !Myau.gameplayAllowed(this)) {
            clearTargets();
            return;
        }
        far.removeIf(entity -> !mc().theWorld.loadedEntityList.contains(entity));
        near.removeIf(entity -> !mc().theWorld.loadedEntityList.contains(entity));
        for (Object entity : mc().theWorld.loadedEntityList) {
            if (!(entity instanceof EntityFireball))
                continue;
            EntityFireball fireball = (EntityFireball) entity;
            if (!far.contains(fireball) && !near.contains(fireball)) {
                (RotationUtil.distanceToEntity(fireball) > 3.0D ? far : near).add(fireball);
            }
        }
        target = mc().thePlayer.capabilities.allowFlying
                ? null
                : far.stream()
                          .filter(this::valid)
                          .min((a, b)
                                          -> Double.compare(RotationUtil.distanceToEntity(a),
                                                  RotationUtil.distanceToEntity(b)))
                          .orElse(null);
        rotationRequested = false;
    }

    @EventTarget(Priority.LOWEST)
    public void onUpdate(UpdateEvent event) {
        if (!isOperational() || event.getType() != EventType.PRE)
            return;
        if (!valid(target)) {
            releaseRotation();
            return;
        }
        float[] rotation = RotationUtil.rotationsToBox(
                target.getEntityBoundingBox(), event.getYaw(), event.getPitch(), 180, 0);
        if (rotations.getValue()
                && !ItemUtil.isBlock(mc().thePlayer == null ? null : mc().thePlayer.getHeldItem())
                && !ItemUtil.isBow(mc().thePlayer == null ? null : mc().thePlayer.getHeldItem())
                && !(mc().thePlayer.getHeldItem() != null
                        && mc().thePlayer.getHeldItem().getItem()
                                        instanceof net.minecraft.item.ItemFireball)) {
            rotationRequested = event.requestRotation(this, rotation[0], rotation[1], 0);
            if (rotationRequested && movementCorrection())
                event.requestMovementYaw(this, rotation[0]);
        }
    }

    @EventTarget(Priority.LOWEST)
    public void onAttack(PlayerActionEvent ignored) {
        if (!Myau.isCurrentPlayerUpdate(mc().thePlayer) || !isOperational() || !valid(target) || mc().thePlayer.isRiding())
            return;
        boolean needsRotation = rotations.getValue()
                && !ItemUtil.isBlock(mc().thePlayer == null ? null : mc().thePlayer.getHeldItem())
                && !ItemUtil.isBow(mc().thePlayer == null ? null : mc().thePlayer.getHeldItem())
                && !(mc().thePlayer.getHeldItem() != null
                        && mc().thePlayer.getHeldItem().getItem() instanceof net.minecraft.item.ItemFireball);
        if (needsRotation && (!rotationRequested || !Myau.rotationState().ownsRotation(this)))
            return;
        if (mc().playerController.getIsHittingBlock() || Myau.packets().playerState.digging
                || Myau.packets().playerState.placing || !Myau.combatActions().claimAttack(this))
            return;
        boolean inHitRange = RotationUtil.distanceToEntity(target) <= range.getValue();
        if (swing.getValue())
            mc().thePlayer.swingItem();
        else
            mc().thePlayer.sendQueue.addToSendQueue(new C0APacketAnimation());
        if (inHitRange && !Myau.combatActions().attack(this, target))
            return;
        if (!inHitRange)
            Myau.combatActions().claimAttack(this);
    }

    @EventTarget
    public void onMove(MoveInputEvent event) {
        if (isOperational() && movementCorrection() && Myau.rotationState().active()
                && Myau.rotationState().ownsRotation(this))
            MoveUtil.fixStrafe(Myau.rotationState().serverYaw(), this);
    }

    @EventTarget
    public void onLoadWorld(LoadWorldEvent event) {
        clearTargets();
    }

    @Override
    public void onEnabled() {
        clearTargets();
    }
    @Override
    public void onDisabled() {
        clearTargets();
    }

    private boolean valid(EntityFireball entity) {
        return mc().thePlayer != null && !mc().thePlayer.isDead && mc().theWorld != null
                && entity != null
                && mc().theWorld.loadedEntityList.contains(entity) && !entity.getEntityBoundingBox().hasNaN()
                && RotationUtil.distanceToEntity(entity) <= range.getValue() + 3.0D
                && RotationUtil.angleToEntity(entity) <= fov.getValue()
                && Myau.gameplayAllowed(this);
    }

    private void clearTargets() {
        far.clear();
        near.clear();
        target = null;
        rotationRequested = false;
        releaseRotation();
    }

    private void releaseRotation() {
        Myau.rotations().cancelOwner(this);
        Myau.rotationState().releaseOwner(this);
    }
}
