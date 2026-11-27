package myau.module.modules.combat;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.PacketEvent;
import myau.events.PlayerUpdateEvent;
import myau.module.Module;
import myau.module.modules.movement.Flight;
import myau.property.properties.ModeProperty;
import myau.property.properties.BooleanProperty;
import myau.property.properties.IntProperty;
import myau.util.ChatUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C03PacketPlayer.C04PacketPlayerPosition;

public final class Criticals extends Module {
    public final ModeProperty mode = new ModeProperty("mode", 0, new String[]{"Groundless", "Rewound", "Motion"});
    public final IntProperty ascendOffset = new IntProperty("ascend-offset", 100, 0, 100_000,
            () -> mode.getValue() == 1);
    public final BooleanProperty debug = new BooleanProperty("debug", false);
    private static final long MOTION_DELAY_NANOS = 500_000_000L;
    private long lastMotionNanos;
    private int motionTick;
    private int debugWalkingTick;
    private final java.util.Map<String, Long> debugSkipTimes = new java.util.HashMap<>();
    private String debugLastMovement = "none observed since debug was enabled";

    public Criticals() {
        super("Criticals", false);
        ascendOffset.childOf(mode);
        ascendOffset.setDisplayName("Ascent offset (millionths of a block)");
    }
    @Override public String[] getSuffix() { return new String[]{mode.getModeString()}; }
    public boolean groundless() { return isOperational() && mode.getValue() == 0; }

    @Override public void onEnabled() {
        resetMotion();
        debug("module enabled; delay=500ms in Motion; server critical damage is not confirmed by client particles");
    }
    @Override public void onDisabled() {
        if (motionTick != 0) debug("sequence cleared: module stopped or settings changed; next-step=" + motionTick);
        resetMotion();
    }
    @Override public void resetSession() { super.resetSession(); resetMotion(); }

    @Override public void verifyValue(String name) {
        if (debug.getName().equals(name)) {
            resetDebug();
            debug("debug enabled; next-step=" + motionTick
                    + "; packet observations are before buffering and do not confirm server critical damage");
            return;
        }
        super.verifyValue(name);
    }

    private void resetMotion() {
        motionTick = 0;
        lastMotionNanos = System.nanoTime() - MOTION_DELAY_NANOS;
        resetDebug();
    }

    private void resetDebug() {
        debugWalkingTick = 0;
        debugSkipTimes.clear();
        debugLastMovement = "none observed since debug was enabled";
    }

    private void debug(String message) {
        if (!debug.getValue()) return;
        var player = Minecraft.getMinecraft().thePlayer;
        ChatUtil.sendFormatted("Criticals [" + mode.getModeString() + "]: " + message
                + " (tick=" + (player == null ? "none" : player.ticksExisted) + ")");
    }

    private void debugSkip(String key, String reason) {
        if (!debug.getValue() || !isOperational()) return;
        long now = System.nanoTime();
        Long previous = debugSkipTimes.get(key);
        if (previous != null && now - previous < 1_000_000_000L) return;
        debugSkipTimes.put(key, now);
        debug("skipped: " + reason);
    }

    private String motionSkipReason(EntityPlayerSP player) {
        var mc = Minecraft.getMinecraft();
        if (!isOperational()) return "module is not operational";
        if (mode.getValue() != 2) return "Motion is not selected";
        if (player == null || mc.theWorld == null) return "no player or world";
        if (player != mc.thePlayer || player.worldObj != mc.theWorld) return "player/world session changed";
        if (player.isDead) return "player is dead";
        if (!player.onGround) return "local player is airborne";
        if (player.isOnLadder()) return "player is on a ladder";
        if (player.isRiding()) return "player is riding";
        if (!Myau.gameplayAllowed(this)) return "gameplay blocked by overlay, focus or pause policy";
        return null;
    }

    @EventTarget public void onWalking(PlayerUpdateEvent event) {
        var player = Minecraft.getMinecraft().thePlayer;
        debugWalkingTick = 0;
        String reason = motionSkipReason(player);
        if (reason == null && !Myau.isCurrentPlayerUpdate(player)) reason = "no current player-update scope";
        if (reason == null && motionTick == 0) reason = "waiting for an eligible attack; no pending Motion sequence";
        if (reason == null && !Myau.movement().claim(this)) {
            Object owner = Myau.movement().owner();
            reason = "movement owned by " + (owner instanceof Module module ? module.getName() : "another component");
        }
        if (reason != null) {
            if (mode.getValue() == 2) debugSkip("walking:" + reason, reason
                    + (motionTick == 0 ? "" : "; discarded pending step " + motionTick));
            motionTick = 0;
            Myau.movement().releaseOwner(this);
            return;
        }
        debugWalkingTick = debug.getValue() ? motionTick : 0;
        if (debug.getValue()) debug("prepared step " + motionTick + "/2; Y-offset="
                + (motionTick == 1 ? "0.0005" : "0.0001") + "; reported on-ground=false; local on-ground=" + player.onGround);
        Myau.movement().walkingYOffset(this, motionTick == 1 ? 0.0005 : 0.0001);
        Myau.movement().walkingOnGround(this, false);
        motionTick = motionTick == 1 ? 2 : 0;
    }

    public void beforeAttack(EntityPlayerSP player, Entity target) {
        if (mode.getValue() == 2) {
            String reason = motionSkipReason(player);
            if (reason != null) {
                debugSkip("attack:" + reason, "attack: " + reason);
                motionTick = 0;
                return;
            }
            long now = System.nanoTime();
            if (target instanceof EntityLivingBase && now - lastMotionNanos >= MOTION_DELAY_NANOS) {
                player.onCriticalHit(target);
                lastMotionNanos = now;
                if (motionTick == 0) motionTick = 1;
                debug("armed by attack; next-step=" + motionTick
                        + "; this attack precedes the pending walking offsets; particles are local feedback only");
            } else if (!(target instanceof EntityLivingBase)) {
                debugSkip("target", "attack target is not a living entity");
            } else if (debug.getValue()) {
                long remaining = (MOTION_DELAY_NANOS - (now - lastMotionNanos) + 999_999L) / 1_000_000L;
                debugSkip("cooldown", "Motion cooldown; remaining=" + remaining + "ms of 500ms");
            }
            return;
        }
        if (!isOperational()) return;
        if (mode.getValue() != 1) {
            debugSkip("groundless", "no attack-time sequence in Groundless; the packet pipeline forces movement on-ground=false");
            return;
        }
        String reason = rewoundSkipReason(player, target);
        if (reason != null) {
            debugSkip("rewound:" + reason, reason + "; attack is not held");
            return;
        }
        var queue = player.sendQueue;
        double x = player.posX, y = player.posY, z = player.posZ;
        if (!player.onGround) {
            if (player.motionY < 0) {
                debug("reporting current position for natural descent before the immediate attack; no synthetic dip");
                queue.addToSendQueue(new C04PacketPlayerPosition(x, y, z, false));
            } else if (player.motionY > 0 && ascendOffset.getValue() > 0) {
                double offset = ascendOffset.getValue() / 1_000_000D;
                if (!player.worldObj.getCollidingBoundingBoxes(player,
                        player.getEntityBoundingBox().addCoord(0, -offset, 0)).isEmpty()) {
                    debugSkip("rewound:ascent-collision", "ascent dip intersects a collision; attack is not held");
                    return;
                }
                debug("preparing ascent dip; Y-offset=-" + offset
                        + "; current position then lowered position before the immediate attack");
                queue.addToSendQueue(new C04PacketPlayerPosition(x, y, z, false));
                queue.addToSendQueue(new C04PacketPlayerPosition(x, y - offset, z, false));
            } else {
                String skip = player.motionY > 0 ? "ascent offset is zero" : "local player is airborne without vertical motion";
                debugSkip("rewound:" + skip, skip + "; attack is not held");
            }
            return;
        }
        debug("injecting Rewound's three position packets before the attack");
        queue.addToSendQueue(new C04PacketPlayerPosition(x, y + 0.11, z, false));
        queue.addToSendQueue(new C04PacketPlayerPosition(x, y + 0.1100013579, z, false));
        queue.addToSendQueue(new C04PacketPlayerPosition(x, y + 0.0000013579, z, false));
        player.onCriticalHit(target);
    }

    private String rewoundSkipReason(EntityPlayerSP player, Entity target) {
        var mc = Minecraft.getMinecraft();
        if (player == null || mc.theWorld == null) return "no player or world";
        if (player != mc.thePlayer || player.worldObj != mc.theWorld) return "player/world session changed";
        if (player.isDead) return "player is dead";
        if (!(target instanceof EntityLivingBase living)) return "target is not a living entity";
        if (target.isDead || target.worldObj != mc.theWorld) return "target is dead or belongs to another world";
        if (player.isOnLadder()) return "player is on a ladder";
        if (player.myauIsInWeb()) return "player is in a web";
        if (player.isInWater()) return "player is in water";
        if (player.isInLava()) return "player is in lava";
        if (player.isRiding()) return "player is riding";
        if (player.isPotionActive(net.minecraft.potion.Potion.blindness)) return "player is blinded";
        if (living.hurtTime > 10) return "target hurt-time exceeds 10";
        if (!Myau.gameplayAllowed(this)) return "gameplay blocked by overlay, focus or pause policy";
        var flight = Myau.modules().getModule(Flight.class);
        if (flight != null && flight.isOperational()) return "Flight is operational";
        if (!Myau.movement().allowsAttackPositionReports()) return "movement owner does not allow attack position reports";
        return null;
    }

    @EventTarget(Priority.LOWEST) public void onPacket(PacketEvent event) {
        if (!debug.getValue() || !isOperational() || event.getType() != EventType.SEND) return;
        var player = Minecraft.getMinecraft().thePlayer;
        if (player == null) return;
        if (event.getPacket() instanceof C03PacketPlayer movement) {
            debugLastMovement = "position=" + movement.isMoving()
                    + (movement.isMoving() ? ", Y=" + movement.getPositionY() : ", Y omitted")
                    + ", on-ground=" + movement.isOnGround() + ", cancelled=" + event.isCancelled()
                    + (mode.getValue() == 0 ? " (Groundless forces on-ground=false after this observation)" : "");
            if (mode.getValue() == 2 && debugWalkingTick != 0
                    && Myau.isCurrentPlayerUpdate(player) && Myau.movement().owns(this)) {
                debug("step " + debugWalkingTick + "/2 outgoing movement request: " + debugLastMovement
                        + (movement.isMoving() ? "" : "; tiny Y-offset was NOT included (normal position threshold)")
                        + "; buffered=" + (Myau.packets().blink.active() || Myau.packets().lag.active()));
            }
        } else if (event.getPacket() instanceof C02PacketUseEntity attack
                && attack.getAction() == C02PacketUseEntity.Action.ATTACK) {
            debug("ATTACK request; next-step=" + motionTick + "; previous movement request: " + debugLastMovement
                    + "; attack cancelled=" + event.isCancelled()
                    + "; buffered=" + (Myau.packets().blink.active() || Myau.packets().lag.active())
                    + "; local fall-distance=" + player.fallDistance + ", sprinting=" + player.isSprinting()
                    + ", water=" + player.isInWater() + ", lava=" + player.isInLava()
                    + ", blindness=" + player.isPotionActive(net.minecraft.potion.Potion.blindness)
                    + "; observation is before buffering, not server confirmation");
        }
    }
}
