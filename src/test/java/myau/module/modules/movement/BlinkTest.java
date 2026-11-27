package myau.module.modules.movement;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.server.S06PacketUpdateHealth;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import org.junit.Test;

public class BlinkTest {
    @Test
    public void defaultsAndDependentSliderBounds() {
        Blink blink = new Blink();
        assertFalse(blink.isEnabled());
        assertFalse(blink.inbound.getValue());
        assertTrue(blink.outbound.getValue());
        assertFalse(blink.inboundPulse.getValue());
        assertFalse(blink.outboundPulse.getValue());
        assertTrue(blink.disableOnInteraction.getValue());
        assertTrue(blink.disableOnHit.getValue());

        for (var duration : new myau.property.properties.IntProperty[]{
                blink.inboundDuration, blink.outboundDuration}) {
            assertEquals(Integer.valueOf(100), duration.getValue());
            assertEquals(Integer.valueOf(25), duration.getMinimum());
            assertEquals(Integer.valueOf(500), duration.getMaximum());
            assertFalse(duration.setValue(24));
            assertFalse(duration.setValue(501));
            assertTrue(duration.setValue(25));
            assertTrue(duration.setValue(500));
            assertThrows(NumberFormatException.class, () -> duration.parseString("1.5"));
        }

        assertSame(blink.inbound, blink.inboundPulse.getParent());
        assertSame(blink.inboundPulse, blink.inboundDuration.getParent());
        assertSame(blink.outbound, blink.outboundPulse.getParent());
        assertSame(blink.outboundPulse, blink.outboundDuration.getParent());
        assertFalse(blink.inboundDuration.isVisible());
        blink.inboundPulse.setValue(true);
        assertTrue(blink.inboundDuration.isVisible());
    }

    @Test
    public void onlyBlockAndEntityActionsCountAsInteractions() {
        assertTrue(Blink.isInteraction(new C02PacketUseEntity()));
        assertTrue(Blink.isInteraction(new C08PacketPlayerBlockPlacement()));
        assertTrue(Blink.isInteraction(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.START_DESTROY_BLOCK, BlockPos.ORIGIN, EnumFacing.DOWN)));
        assertTrue(Blink.isInteraction(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK, BlockPos.ORIGIN, EnumFacing.DOWN)));
        assertTrue(Blink.isInteraction(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK, BlockPos.ORIGIN, EnumFacing.DOWN)));
        assertFalse(Blink.isInteraction(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.DROP_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN)));
        assertFalse(Blink.isInteraction(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN)));
        assertFalse(Blink.isInteraction(new C0APacketAnimation()));
    }

    @Test
    public void damageUsesLocalHurtStatusOrHealthLoss() {
        Entity entity = new Entity(null) {
            @Override protected void entityInit() {}
            @Override protected void readEntityFromNBT(NBTTagCompound tag) {}
            @Override protected void writeEntityToNBT(NBTTagCompound tag) {}
            @Override public int getEntityId() { return 42; }
        };
        assertTrue(Blink.isDamage(new S19PacketEntityStatus(entity, (byte) 2), 42, 20.0F));
        assertFalse(Blink.isDamage(new S19PacketEntityStatus(entity, (byte) 2), 7, 20.0F));
        assertFalse(Blink.isDamage(new S19PacketEntityStatus(entity, (byte) 3), 42, 20.0F));
        assertTrue(Blink.isDamage(new S06PacketUpdateHealth(10.0F, 20, 5.0F), 42, 20.0F));
        assertFalse(Blink.isDamage(new S06PacketUpdateHealth(20.0F, 20, 5.0F), 42, 20.0F));
        assertFalse(Blink.isDamage(new S06PacketUpdateHealth(10.0F, 20, 5.0F), 42, Float.NaN));
    }
}
