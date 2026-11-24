package myau.module.modules.combat;

import myau.Myau;
import myau.module.Module;
import myau.module.modules.movement.Flight;
import myau.property.properties.ModeProperty;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.client.C03PacketPlayer.C04PacketPlayerPosition;

public final class Criticals extends Module {
    public final ModeProperty mode = new ModeProperty("mode", 0, new String[]{"Groundless", "Rewound"});

    public Criticals() { super("Criticals", false); }
    @Override public String[] getSuffix() { return new String[]{mode.getModeString()}; }
    public boolean groundless() { return isOperational() && mode.getValue() == 0; }

    public void beforeAttack(EntityPlayerSP player, Entity target) {
        var flight = Myau.modules().getModule(Flight.class);
        if (!isOperational() || mode.getValue() != 1 || !(target instanceof EntityLivingBase living)
                || !player.onGround || player.isOnLadder() || player.myauIsInWeb()
                || player.isInWater() || player.isInLava() || player.isRiding()
                || living.hurtTime > 10 || (flight != null && flight.isOperational())) return;
        var queue = Minecraft.getMinecraft().thePlayer.sendQueue;
        double x = player.posX, y = player.posY, z = player.posZ;
        queue.addToSendQueue(new C04PacketPlayerPosition(x, y + 0.11, z, false));
        queue.addToSendQueue(new C04PacketPlayerPosition(x, y + 0.1100013579, z, false));
        queue.addToSendQueue(new C04PacketPlayerPosition(x, y + 0.0000013579, z, false));
        player.onCriticalHit(target);
    }
}
