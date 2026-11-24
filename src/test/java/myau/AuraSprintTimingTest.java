package myau;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.PacketEvent;
import myau.module.modules.combat.Aura;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInputFromOptions;
import org.junit.BeforeClass;
import org.junit.Test;

/** Compares real player physics against a manual vanilla hit with identical starting state. */
public class AuraSprintTimingTest {
    @BeforeClass
    public static void createMinecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Test
    public void silentSprintHitMatchesVanillaPhysics() throws Exception {
        assertParity("SILENT");
    }

    @Test
    public void lockViewSprintHitMatchesVanillaPhysics() throws Exception {
        assertParity("LOCK_VIEW");
    }

    private void assertParity(String rotation) throws Exception {
        for (boolean holdSprint : new boolean[] {false, true}) {
            double[] vanilla = sprintHit(null, holdSprint);
            double[] aura = sprintHit(rotation, holdSprint);
            for (int i = 0; i < vanilla.length; i++)
                assertEquals(rotation + " sprint key " + holdSprint + " state component " + i,
                        vanilla[i], aura[i], 1.0e-7);
        }
    }

    private double[] sprintHit(String rotation, boolean holdSprint) throws Exception {
        var fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        try {
            var mc = Minecraft.getMinecraft();
            var player = mc.thePlayer;
            var target = mc.theWorld.getEntityByID(73);
            player.setPosition(8, 64, 8);
            target.setPosition(8, 64, 10);
            mc.theWorld.setBlockState(new BlockPos(8, 63, 8), Blocks.stone.getDefaultState(), 2);
            player.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
            player.onGround = true;
            player.motionZ = 0.3;
            player.setSprinting(true);
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), true);
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), holdSprint);
            player.movementInput = new MovementInputFromOptions(mc.gameSettings);
            player.onUpdateWalkingPlayer();
            if (rotation != null) {
                var aura = Myau.modules().getModule(Aura.class);
                aura.autoBlock.parseString("NONE");
                aura.rotations.parseString(rotation);
                var correction = aura.sharedOverrides();
                correction.set(myau.config.ClientSettings.MOVEMENT_CORRECTION, true);
                aura.setSharedOverrides(correction);
                aura.smoothing.setValue(0);
                aura.angleStep.setValue(90);
                aura.setEnabled(true);
            }
            List<Object> sent = new ArrayList<>();
            EventManager.register(new Object() {
                @EventTarget
                public void packet(PacketEvent event) {
                    if (event.getType() == EventType.SEND) sent.add(event.getPacket());
                }
            });
            Myau.tick(true);
            if (rotation == null) {
                player.swingItem();
                mc.playerController.attackEntity(player, target);
            }
            player.onUpdate();
            Myau.tick(false);
            assertEquals("Exactly one real attack", 1, sent.stream()
                    .filter(p -> p instanceof C02PacketUseEntity use
                            && use.getAction() == C02PacketUseEntity.Action.ATTACK).count());
            var movement = sent.stream().filter(C03PacketPlayer.class::isInstance)
                    .map(C03PacketPlayer.class::cast).findFirst().orElseThrow();
            assertTrue(movement.isMoving());
            assertEquals(player.posZ, movement.getPositionZ(), 0);
            assertTrue(sent.indexOf(movement) > sent.indexOf(sent.stream()
                    .filter(C02PacketUseEntity.class::isInstance).findFirst().orElseThrow()));
            return new double[] {player.posX, player.posY, player.posZ,
                    player.motionX, player.motionY, player.motionZ, player.isSprinting() ? 1 : 0};
        } finally {
            fixture.cleanup();
        }
    }
}
