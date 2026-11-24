package myau;

import static org.junit.Assert.*;

import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import myau.config.Config;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.PacketEvent;
import myau.module.modules.combat.Backtrack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.*;
import net.minecraft.util.MovingObjectPosition;
import org.junit.*;

/** Real NetworkManager -> queue -> NetHandler movement, without a window/server. */
public class BacktrackIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private EntityOtherPlayerMP target;
    private Backtrack backtrack;
    private EmbeddedChannel channel;
    private final List<Packet<?>> processed = new ArrayList<>();

    @BeforeClass public static void createMinecraft() throws Exception { CombatFoundationIntegrationTest.createMinecraft(); }

    @Before public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        var field = CombatFoundationIntegrationTest.class.getDeclaredField("channel");
        field.setAccessible(true);
        channel = (EmbeddedChannel) field.get(fixture);
        mc = Minecraft.getMinecraft();
        var handlerWorld = net.minecraft.client.network.NetHandlerPlayClient.class.getDeclaredField("clientWorldController");
        handlerWorld.setAccessible(true);
        handlerWorld.set(mc.thePlayer.sendQueue, mc.theWorld);
        target = (EntityOtherPlayerMP) mc.theWorld.getEntityByID(73);
        mc.thePlayer.ticksExisted = 100;
        mc.thePlayer.setLastAttacker(target);
        target.setPosition(0, 0, 3);
        target.serverPosX = 0; target.serverPosY = 0; target.serverPosZ = 112;
        target.setPositionAndRotation2(0, 0, 3.5, 0, 0, 3, false);
        mc.objectMouseOver = new MovingObjectPosition(target);
        Myau.settings().npcDetection.setValue(false);
        Myau.packets().updateWorld(mc.theWorld, mc.thePlayer.getEntityId());
        backtrack = Myau.modules().getModule(Backtrack.class);
        backtrack.delay.setValue(1000);
        EventManager.register(new Object() {
            @EventTarget public void packet(PacketEvent event) {
                if (event.getType() == EventType.RECEIVE) processed.add(event.getPacket());
            }
        });
    }

    @After public void cleanup() { fixture.cleanup(); }

    private void tick() { Myau.tick(false); }
    private void activate() {
        backtrack.setEnabled(true);
        tick();
        assertTrue("server is farther than the visible target", Myau.packets().delay.ownedBy(backtrack));
    }
    private S14PacketEntity move(int amount) {
        return new S14PacketEntity.S15PacketEntityRelMove(73, (byte) 0, (byte) 0, (byte) amount, false);
    }
    private Object tracking() throws Exception {
        var field = Backtrack.class.getDeclaredField("tracking"); field.setAccessible(true); return field.get(backtrack);
    }
    private double offsetZ() throws Exception {
        Object tracking = tracking();
        var field = tracking.getClass().getDeclaredField("offset"); field.setAccessible(true);
        return ((net.minecraft.util.Vec3) field.get(tracking)).zCoord;
    }

    @Test public void sourceControlsAreValidatedAndOffByDefault() {
        assertFalse(backtrack.isEnabled());
        assertEquals(5, backtrack.cooldown.getValue().intValue());
        assertEquals(2F, backtrack.targetDistanceMin.getValue(), 0);
        assertEquals(5F, backtrack.targetDistanceMax.getValue(), 0);
        assertFalse(backtrack.delay.setValue(9));
        assertFalse(backtrack.delay.setValue(1001));
        assertFalse(backtrack.targetDistanceMin.setValue(Float.NaN));
        assertFalse(backtrack.maxHurtTime.setValue(11));
        assertTrue(Myau.properties().propertiesFor(backtrack).stream().noneMatch(p -> p.getName().contains("indicator") || p.getName().contains("render")));
    }

    @Test public void relativePacketsStayQueuedThenUseNormalHandlerOnce() throws Exception {
        activate();
        var first = move(16); var second = move(8);
        channel.writeInbound(first, second);
        assertEquals(2, Myau.packets().delay.size());
        assertEquals(112, target.serverPosZ);
        assertEquals(0.75, offsetZ(), 0);
        assertTrue(processed.isEmpty());
        assertTrue(Myau.packets().delay.release(backtrack, true));
        assertEquals(List.of(first, second), processed);
        assertEquals(136, target.serverPosZ);
        assertEquals(0, offsetZ(), 0);
        assertEquals(0, Myau.packets().delay.size());
    }

    @Test public void teleportReconciliationIgnoresOlderRelativeMoves() throws Exception {
        activate();
        var first = move(16);
        var teleport = new S18PacketEntityTeleport(73, 0, 0, 160, (byte) 0, (byte) 0, false);
        var second = move(8);
        channel.writeInbound(first, teleport, second);
        assertEquals(5.25, offsetZ(), 0);
        tick();
        assertTrue(Myau.packets().delay.ownedBy(backtrack));
        Myau.packets().delay.release(backtrack, true);
        assertEquals(List.of(first, teleport, second), processed);
        assertEquals(168, target.serverPosZ);
        assertEquals(0, offsetZ(), 0);
    }

    @Test public void latestOfTwoTeleportsControlsAbsoluteReconciliation() throws Exception {
        activate();
        var first = new S18PacketEntityTeleport(73, 0, 0, 144, (byte) 0, (byte) 0, false);
        var second = new S18PacketEntityTeleport(73, 0, 0, 160, (byte) 0, (byte) 0, false);
        var relative = move(8);
        channel.writeInbound(first, move(4), second, relative);
        assertEquals(5.25, offsetZ(), 0);
        Myau.packets().delay.release(backtrack, true);
        assertEquals(168, target.serverPosZ);
        assertEquals(0, offsetZ(), 0);
    }

    @Test public void closerRemotePositionStopsAndCooldownUsesTicks() {
        activate();
        var approaching = move(-32);
        channel.writeInbound(approaching);
        tick();
        assertFalse(Myau.packets().delay.active());
        assertEquals(List.of(approaching), processed);
        target.setPositionAndRotation2(0, 0, 3.5, 0, 0, 3, false);
        for (int i = 0; i < 4; i++) { tick(); assertFalse(Myau.packets().delay.active()); }
        tick();
        assertTrue(Myau.packets().delay.ownedBy(backtrack));
    }

    @Test public void sourceAndExistingImmediateExclusionsRemainImmediate() {
        activate();
        Myau.packets().receive(new S06PacketUpdateHealth(), () -> {});
        Myau.packets().receive(new S29PacketSoundEffect(), () -> {});
        Myau.packets().receive(new S19PacketEntityStatus(target, (byte) 2), () -> {});
        Myau.packets().receive(new S00PacketKeepAlive(), () -> {});
        Myau.packets().receive(new S21PacketChunkData(), () -> {});
        assertEquals(5, processed.size());
        assertEquals(0, Myau.packets().delay.size());
        channel.writeInbound(move(16));
        assertEquals(1, Myau.packets().delay.size());
    }

    @Test public void correctionAndOptionalSelfVelocityFlushBeforeTheirOwnHandling() {
        for (boolean correction : new boolean[] {false, true}) {
            backtrack.setEnabled(false);
            backtrack.disableOnHit.setValue(true);
            activate();
            var queued = move(8);
            channel.writeInbound(queued);
            Packet<?> stop = correction ? new S08PacketPlayerPosLook()
                    : new S12PacketEntityVelocity(mc.thePlayer.getEntityId(), 0.1, 0, 0);
            Myau.packets().receive(stop, () -> {});
            assertFalse(Myau.packets().delay.active());
            assertEquals(queued, processed.get(processed.size() - 2));
            assertEquals(stop, processed.get(processed.size() - 1));
        }
    }

    @Test public void otherVelocityDoesNotEndOwnerAndFalseSettingDelaysSelfVelocity() {
        activate();
        Myau.packets().receive(new S12PacketEntityVelocity(mc.thePlayer.getEntityId(), 0, 0, 0), () -> {});
        Myau.packets().receive(new S12PacketEntityVelocity(target.getEntityId(), 0, 0, 0), () -> {});
        assertTrue(processed.isEmpty());
        assertEquals(2, Myau.packets().delay.size());
    }

    @Test public void missingWorldFocusFiltersRecentCombatAndEquipmentGateActivation() throws Exception {
        backtrack.setEnabled(true);
        mc.thePlayer.ticksExisted += 21;
        tick(); assertFalse(Myau.packets().delay.active());
        mc.thePlayer.setLastAttacker(target);
        backtrack.requireWeapon.setValue(true);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        tick(); assertFalse(Myau.packets().delay.active());
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
        backtrack.requireMousePressed.setValue(true);
        tick(); assertFalse(Myau.packets().delay.active());
        backtrack.requireMousePressed.setValue(false);
        mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        tick(); assertFalse(Myau.packets().delay.active());
        mc.currentScreen = null;
        Myau.friends().change("add", target.getName());
        tick(); assertFalse(Myau.packets().delay.active());
        Myau.friends().change("remove", target.getName());
        target.hurtTime = 10; backtrack.maxHurtTime.setValue(9);
        tick(); assertFalse(Myau.packets().delay.active());
        target.hurtTime = 0;
        activate();
        mc.theWorld = null;
        backtrack.onTick(new myau.events.TickEvent(EventType.POST));
        assertFalse(Myau.packets().delay.active());
    }

    @Test public void anotherQueueOwnerIsNeverReplacedAndCleanupIsOwnerScoped() {
        Object owner = new Object();
        assertTrue(Myau.packets().delay.acquire(owner, -1));
        backtrack.setEnabled(true); tick();
        assertTrue(Myau.packets().delay.ownedBy(owner));
        backtrack.setEnabled(false);
        assertTrue(Myau.packets().delay.ownedBy(owner));
    }

    @Test public void settingsRestartFlushesButSessionTeardownDiscardsAndKeepsPreference() {
        activate();
        channel.writeInbound(move(8));
        backtrack.delay.setValue(500);
        assertEquals(1, processed.size());
        assertFalse(Myau.packets().delay.active());
        tick(); assertTrue(Myau.packets().delay.active());
        channel.writeInbound(move(8));
        Myau.worldChanging();
        assertEquals(1, processed.size());
        assertEquals(0, Myau.packets().delay.size());
        assertTrue(backtrack.isEnabled());
    }

    @Test public void commandsControlSettingsAndToggleLocally() {
        List<String> messages = new ArrayList<>();
        var commands = new myau.command.CommandManager(messages::add);
        assertTrue(commands.intercept(".module Backtrack delay 150"));
        assertEquals(150, backtrack.delay.getValue().intValue());
        assertTrue(commands.intercept(".toggle Backtrack"));
        assertTrue(backtrack.isEnabled());
        assertTrue(commands.intercept(".module Backtrack delay 1001"));
        assertEquals(150, backtrack.delay.getValue().intValue());
        assertTrue(commands.intercept(".module Backtrack"));
        assertTrue(messages.stream().anyMatch(text -> text.contains("require_weapon")));
    }

    @Test public void settingsProfilesAndBindsRoundTripSeparately() throws Exception {
        backtrack.delay.setValue(250); backtrack.setKey(19);
        Config.save("backtrack-test");
        Config.savePersistent();
        backtrack.delay.setValue(500); backtrack.setKey(20);
        Config.load("backtrack-test");
        assertEquals(250, backtrack.delay.getValue().intValue());
        assertEquals(20, backtrack.getKey());
        var field = CombatFoundationIntegrationTest.class.getDeclaredField("configDirectory"); field.setAccessible(true);
        var folder = (java.nio.file.Path) field.get(fixture);
        assertTrue(Files.readString(folder.resolve("keybinds.json")).contains("Backtrack"));
        assertFalse(Files.readString(folder.resolve("backtrack-test.json")).contains("keybind"));
    }
}
