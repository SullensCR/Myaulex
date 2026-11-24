package myau.module.modules.combat;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.PacketArrivalEvent;
import myau.events.TickEvent;
import myau.management.DelayManager;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.IntProperty;
import myau.util.ItemUtil;
import myau.util.KeyBindUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S06PacketUpdateHealth;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S14PacketEntity;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import net.minecraft.network.play.server.S29PacketSoundEffect;
import net.minecraft.util.Vec3;

/** Slinky's functional Backtrack; state is serialized by the packet pipeline monitor. */
public final class Backtrack extends Module {
    public final FloatProperty targetDistanceMin = new FloatProperty("target-dist-min", 2F, 0F, 12F);
    public final FloatProperty targetDistanceMax = new FloatProperty("target-dist-max", 5F, 0F, 12F);
    public final IntProperty delay = new IntProperty("delay", 100, 10, 1000);
    public final IntProperty maxHurtTime = new IntProperty("max_hurt_time", 10, 1, 10);
    public final IntProperty cooldown = new IntProperty("cooldown", 5, 0, 100);
    public final BooleanProperty disableOnHit = new BooleanProperty("disable_on_hit", false);
    public final BooleanProperty requireMousePressed = new BooleanProperty("require_mouse_pressed", false);
    public final BooleanProperty requireWeapon = new BooleanProperty("require_weapon", false);

    private Tracking tracking;
    private int cooldownTicks;

    public Backtrack() { super("Backtrack", false); }

    @Override public void onEnabled() { reset(); }
    @Override public void onDisabled() { reset(); }

    private void reset() {
        synchronized (Myau.packets()) {
            tracking = null;
            cooldownTicks = 0;
            Myau.packets().delay.release(this, true);
        }
    }

    private void stop(boolean coolDown) {
        boolean wasActive = tracking != null;
        tracking = null;
        if (wasActive && coolDown) cooldownTicks = cooldown.getValue();
        Myau.packets().delay.release(this, true);
    }

    @EventTarget(Priority.LOWEST)
    public void onTick(TickEvent event) {
        if (event.getType() != EventType.POST || !isOperational()) return;
        synchronized (Myau.packets()) {
            if (cooldownTicks > 0 && --cooldownTicks > 0) return;
            Minecraft mc = Minecraft.getMinecraft();
            EntityPlayer target = Myau.targetManager().combatTarget();
            boolean allowed = mc.thePlayer != null && !mc.thePlayer.isDead && mc.theWorld != null
                    && Myau.gameplayAllowed(this)
                    && (!requireMousePressed.getValue() || KeyBindUtil.isKeyDown(mc.gameSettings.keyBindAttack.getKeyCode()))
                    && (!requireWeapon.getValue() || ItemUtil.isCombatWeapon(mc.thePlayer.getHeldItem()))
                    && mc.thePlayer.ticksExisted - mc.thePlayer.getLastAttackerTime() <= 20
                    && target != null && target.hurtTime <= maxHurtTime.getValue();
            if (allowed) {
                double distance = Myau.targetManager().combatDistanceSquared(target);
                float low = targetDistanceMin.getValue(), high = targetDistanceMax.getValue();
                allowed = low * low <= distance && distance <= high * high;
            }
            if (!allowed) { stop(true); return; }
            Vec3 self = position(mc.thePlayer);
            Vec3 server = target instanceof EntityOtherPlayerMP other
                    ? other.getServerInterpolationPosition() : position(target);
            if (tracking != null) {
                Vec3 candidate = tracking.absolute ? tracking.offset : server.add(tracking.offset);
                if (tracking.target != target || tracking.world != mc.theWorld
                        || !Myau.packets().delay.ownedBy(this) || metric(self, server, candidate) < -0.05) {
                    stop(true);
                }
            } else if (server.distanceTo(self) - position(target).distanceTo(self) > 0.01) {
                Tracking next = new Tracking(target, mc.thePlayer.getEntityId(), mc.theWorld);
                if (Myau.packets().delay.acquireMillis(this, delay.getValue(), next)) tracking = next;
            }
        }
    }

    /** Inspect packet values and captured identities only, never live entities on Netty. */
    @EventTarget(Priority.HIGHEST)
    public void onArrival(PacketArrivalEvent event) {
        synchronized (Myau.packets()) {
            Tracking active = tracking;
            if (active == null || event.getWorld() != active.world) return;
            if (event.getPacket() instanceof S08PacketPlayerPosLook
                    || active.disableOnHit && event.getPacket() instanceof S12PacketEntityVelocity velocity
                    && velocity.getEntityID() == active.selfId) stop(false);
        }
    }

    public static double metric(Vec3 self, Vec3 server, Vec3 delayed) {
        return self.distanceTo(delayed) - self.distanceTo(server);
    }

    private static Vec3 position(EntityPlayer player) { return new Vec3(player.posX, player.posY, player.posZ); }

    @Override public String[] getSuffix() { return new String[] {delay.getValue() + " ms"}; }

    private final class Tracking implements DelayManager.Observer {
        private final EntityPlayer target;
        private final int targetId, selfId;
        private final WorldClient world;
        private final boolean disableOnHit = Backtrack.this.disableOnHit.getValue();
        private Vec3 offset = new Vec3(0, 0, 0);
        private boolean absolute;
        private Packet<?> lastTeleport;

        Tracking(EntityPlayer target, int selfId, WorldClient world) {
            this.target = target;
            this.targetId = target.getEntityId();
            this.selfId = selfId;
            this.world = world;
        }

        @Override public boolean immediate(Packet<?> packet) {
            return packet instanceof S06PacketUpdateHealth || packet instanceof S29PacketSoundEffect
                    || packet instanceof S19PacketEntityStatus status && status.myauEntityId() == targetId;
        }

        @Override public void queued(Packet<?> packet) {
            if (tracking != this) return;
            Vec3 value = movement(packet);
            if (value == null) return;
            if (packet instanceof S18PacketEntityTeleport) {
                offset = value;
                absolute = true;
                lastTeleport = packet;
            } else offset = offset.add(value);
        }

        @Override public void delivered(Packet<?> packet) {
            if (tracking != this || lastTeleport != null && lastTeleport != packet) return;
            Vec3 value = movement(packet);
            if (value == null) return;
            offset = offset.subtract(value);
            if (packet == lastTeleport) {
                absolute = false;
                lastTeleport = null;
            }
        }

        private Vec3 movement(Packet<?> packet) {
            if (packet instanceof S14PacketEntity move && move.myauEntityId() == targetId)
                return new Vec3(move.func_149062_c() / 32.0, move.func_149061_d() / 32.0, move.func_149064_e() / 32.0);
            if (packet instanceof S18PacketEntityTeleport teleport && teleport.getEntityId() == targetId)
                return new Vec3(teleport.getX() / 32.0, teleport.getY() / 32.0, teleport.getZ() / 32.0);
            return null;
        }
    }
}
