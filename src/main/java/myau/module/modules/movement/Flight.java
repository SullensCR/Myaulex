package myau.module.modules.movement;

import java.util.concurrent.ThreadLocalRandom;
import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.MoveEvent;
import myau.events.PlayerUpdateEvent;
import myau.events.StrafeEvent;
import myau.events.UpdateEvent;
import myau.module.Module;
import myau.property.properties.IntProperty;
import myau.property.properties.ModeProperty;
import myau.util.MoveUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.potion.Potion;

public final class Flight extends Module {
    public final ModeProperty mode = new ModeProperty("mode", 0, new String[]{"ABILITY", "NCP", "MOTION"});
    public final IntProperty vertical = new IntProperty("vertical", 10, 0, 30, () -> mode.getValue() == 2);
    public final IntProperty horizontal = new IntProperty("horizontal", 10, 0, 30, () -> mode.getValue() == 2);

    public Flight() {
        super("Flight", false);
        vertical.childOf(mode);
        horizontal.childOf(mode);
    }
    @Override public String[] getSuffix() { return new String[]{mode.getModeString()}; }

    private boolean available() {
        var mc = Minecraft.getMinecraft();
        return isOperational() && mc.thePlayer != null && mc.theWorld != null
                && !mc.thePlayer.isDead && !mc.thePlayer.isRiding()
                && Myau.gameplayAllowed(this);
    }

    private boolean ownsPhysics() {
        return available() && Myau.isCurrentPlayerUpdate(Minecraft.getMinecraft().thePlayer)
                && Myau.movement().owns(this);
    }

    @EventTarget public void onUpdate(UpdateEvent event) {
        if (event.getType() != EventType.PRE || !available() || !Myau.movement().claim(this)) return;
        if (mode.getValue() == 0) Myau.movement().abilityFlight(this);
    }

    @EventTarget public void onMove(MoveEvent event) {
        if (!ownsPhysics() || mode.getValue() != 2) return;
        var p = Minecraft.getMinecraft().thePlayer;
        double speed = horizontal.getValue() / 20D;
        if (p.movementInput.moveForward == 0 && p.movementInput.moveStrafe == 0) {
            event.x = event.z = 0;
        } else {
            double yaw = Math.toRadians(MoveUtil.getMoveYaw());
            event.x = -Math.sin(yaw) * speed;
            event.z = Math.cos(yaw) * speed;
        }
        event.y = vertical.getValue() / 20D
                * ((p.movementInput.jump ? 1 : 0) - (p.movementInput.sneak ? 1 : 0));
        p.motionX = event.x;
        p.motionY = event.y;
        p.motionZ = event.z;
    }

    @EventTarget public void onWalking(PlayerUpdateEvent event) {
        if (!ownsPhysics() || mode.getValue() != 1) return;
        var p = Minecraft.getMinecraft().thePlayer;
        double random = ThreadLocalRandom.current().nextDouble(1.0E-10, 1.0E-5);
        Myau.movement().walkingYOffset(this, 1.0E-5 + (p.ticksExisted % 2 == 0 ? random : -random));
        p.motionY = 0;
    }

    @EventTarget public void onStrafe(StrafeEvent event) {
        if (!ownsPhysics() || mode.getValue() != 1) return;
        var p = Minecraft.getMinecraft().thePlayer;
        double speed = allowedHorizontalDistance();
        event.setFriction((float)(event.getForward() != 0 && event.getStrafe() != 0 ? speed * 0.98F : speed));
        double residual = ThreadLocalRandom.current().nextDouble() / 2000D;
        p.motionX *= residual;
        p.motionZ *= residual;
    }

    private static double allowedHorizontalDistance() {
        var p = Minecraft.getMinecraft().thePlayer;
        boolean modifiers = false;
        double speed;
        if (p.myauIsInWeb()) {
            speed = 0.105;
        } else if (p.isInWater() || p.isInLava()) {
            speed = 0.11500000208616258;
            int depth = EnchantmentHelper.getDepthStriderModifier(p);
            if (depth > 0) {
                speed *= switch (Math.min(depth, 3)) {
                    case 1 -> 1.4304347400741908;
                    case 2 -> 1.7347825295420372;
                    default -> 1.9217390955733897;
                };
                modifiers = true;
            }
        } else if (p.isSneaking()) {
            speed = 0.0663000026345253;
        } else {
            speed = 0.221;
            modifiers = true;
        }
        if (modifiers) {
            if (Math.abs(p.moveForward) >= 0.8F || Math.abs(p.moveStrafing) >= 0.8F) speed *= 1.3F;
            var potion = p.getActivePotionEffect(Potion.moveSpeed);
            if (potion != null && potion.getDuration() > 0) speed *= 1 + 0.2 * (potion.getAmplifier() + 1);
            if (p.isPotionActive(Potion.moveSlowdown)) speed = 0.29;
        }
        return speed;
    }
}
