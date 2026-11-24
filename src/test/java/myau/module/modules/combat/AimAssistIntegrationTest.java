package myau;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.util.UUID;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.Priority;
import myau.events.FrameEvent;
import myau.events.UpdateEvent;
import myau.module.modules.combat.AimAssist;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.MovementInput;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.stats.StatFileWriter;
import net.minecraft.util.Session;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class AimAssistIntegrationTest {
    private static Minecraft minecraft;
    private EmbeddedChannel channel;
    private AimAssist aim;
    private EntityOtherPlayerMP target;

    @BeforeClass
    public static void createMinecraft() throws Exception {
        net.minecraft.init.Bootstrap.register();
        var directory = Files.createTempDirectory("aim-assist-").toFile();
        minecraft = new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(
                        new Session("AimTest", "00000000-0000-0000-0000-000000000002", "0", "legacy"),
                        new PropertyMap(), new PropertyMap(), java.net.Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(640, 480, false, false),
                new GameConfiguration.FolderInformation(directory, directory, directory, null),
                new GameConfiguration.GameInformation(false, "test"),
                new GameConfiguration.ServerInformation(null, 0)));
        minecraft.gameSettings = new GameSettings();
    }

    @Before
    public void setup() throws Exception {
        Myau.shutdown();
        Myau.initializeServices(Files.createTempDirectory("aim-assist-config-"), Runnable::run);
        NetworkManager network = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        channel = new EmbeddedChannel(network);
        NetHandlerPlayClient handler = new NetHandlerPlayClient(minecraft, null, network,
                new GameProfile(UUID.randomUUID(), "AimTest"));
        network.setNetHandler(handler);
        network.setConnectionState(EnumConnectionState.PLAY);
        minecraft.theWorld = new WorldClient(handler,
                new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0,
                EnumDifficulty.NORMAL, minecraft.mcProfiler);
        EntityPlayerSP player = new EntityPlayerSP(minecraft, minecraft.theWorld, handler, new StatFileWriter());
        player.setEntityId(-1);
        player.movementInput = new MovementInput();
        player.setPosition(0, 0, 0);
        minecraft.thePlayer = player;
        minecraft.playerController = new PlayerControllerMP(minecraft, handler);
        minecraft.inGameHasFocus = true;
        minecraft.currentScreen = null;
        minecraft.theWorld.doPreChunk(0, 0, true);
        target = new EntityOtherPlayerMP(minecraft.theWorld,
                new GameProfile(UUID.randomUUID(), "Target"));
        target.setPosition(1, 0, 2);
        minecraft.theWorld.addEntityToWorld(73, target);
        var view = Minecraft.class.getDeclaredField("renderViewEntity");
        view.setAccessible(true);
        view.set(minecraft, player);
        Myau.tick(true);
        Myau.modules().modules().forEach(module -> module.setEnabled(false));
        aim = Myau.modules().getModule(AimAssist.class);
    }

    @After
    public void cleanup() {
        Myau.shutdown();
        channel.finishAndReleaseAll();
        minecraft.thePlayer = null;
        minecraft.theWorld = null;
        EventManager.clear();
    }

    @Test
    public void preTickSelectsAValidTargetAndGuiFocusClearsIt() {
        aim.setEnabled(true);
        Myau.tick(true);
        assertNotNull(aim.currentTarget());
        assertTrue(aim.targetActive());
        minecraft.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        Myau.tick(true);
        assertFalse(aim.targetActive());
        assertNull(aim.currentTarget());
    }

    @Test
    public void silentModeRequestsOwnedRotationAndRespectsManualGate() {
        aim.mode.setValue(3);
        aim.setEnabled(true);
        Myau.tick(true);
        aim.onFrame(new FrameEvent(1F, 0.05, 0F, 0F));
        assertTrue(Myau.beginPlayerUpdate(minecraft.thePlayer, 0, 0));
        assertTrue(Myau.rotationState().ownsRotation(aim));
        assertTrue(Math.abs(Myau.rotationState().serverYaw()) > 0.1F);
        assertEquals(Myau.rotationState().serverYaw(), Myau.rotationState().movementYaw(99F), 0F);
        Myau.endPlayerUpdate(minecraft.thePlayer, 0, 0, true);

        aim.requireMouseMoved.setValue(true);
        float[] blocked = aim.aimStep(20F, 10F, 0.05F, 20, 0, 0);
        assertEquals(0F, blocked[0], 0F);
        assertEquals(0F, blocked[1], 0F);
    }

    @Test
    public void tinyMouseStepsAccumulateUntilTheyReachTheSensitivityQuantum() {
        float sensitivity = minecraft.gameSettings.mouseSensitivity * 0.6F + 0.2F;
        float quantum = sensitivity * sensitivity * sensitivity * 8F * 0.15F;
        float tinyStep = quantum * 0.4F;

        assertEquals(0F, aim.quantizeStep(tinyStep, 0F)[0], 0F);
        assertEquals(0F, aim.quantizeStep(tinyStep, 0F)[0], 0F);
        assertEquals(quantum, aim.quantizeStep(tinyStep, 0F)[0], 0.000001F);
    }

    @Test
    public void preemptedSilentRotationDoesNotAccumulateAcrossFrames() throws Exception {
        aim.mode.setValue(3);
        aim.setEnabled(true);
        Myau.tick(true);
        aim.onFrame(new FrameEvent(1F, 0.05, 0F, 0F));
        Object higherPriority = new Object() {
            @EventTarget(Priority.HIGHEST)
            public void preempt(UpdateEvent event) {
                event.requestRotation(this, 90F, 0F, 10);
            }
        };
        EventManager.register(higherPriority);
        assertTrue(Myau.beginPlayerUpdate(minecraft.thePlayer, 0F, 0F));
        assertFalse(Myau.rotationState().ownsRotation(aim));
        Myau.endPlayerUpdate(minecraft.thePlayer, 0F, 0F, true);

        var storedYaw = AimAssist.class.getDeclaredField("silentServerYaw");
        storedYaw.setAccessible(true);
        float before = storedYaw.getFloat(aim);
        aim.onFrame(new FrameEvent(1F, 0.05, 0F, 0F));
        assertEquals(before, storedYaw.getFloat(aim), 0F);

        EventManager.unregister(higherPriority);
        assertTrue(Myau.beginPlayerUpdate(minecraft.thePlayer, 0F, 0F));
        assertTrue(Myau.rotationState().ownsRotation(aim));
        Myau.endPlayerUpdate(minecraft.thePlayer, 0F, 0F, true);
    }

    @Test
    public void nearVerticalSilentPitchRemainsWithinTransmittedBounds() throws Exception {
        target.setPosition(0F, 6F, 0.05F);
        aim.rangeMax.setValue(8F);
        aim.aimRandomization.setValue(100);
        aim.vSpeed.setValue(30F);
        aim.mode.setValue(3);
        aim.setEnabled(true);
        Myau.tick(true);
        for (int frame = 0; frame < 60; frame++) {
            aim.onFrame(new FrameEvent(1F, 0.05, 0F, 0F));
        }
        assertTrue(Myau.beginPlayerUpdate(minecraft.thePlayer, 0F, 0F));
        assertTrue(Myau.rotationState().ownsRotation(aim));
        assertTrue(Math.abs(Myau.rotationState().serverPitch()) <= 90F);
        var storedPitch = AimAssist.class.getDeclaredField("silentServerPitch");
        storedPitch.setAccessible(true);
        assertTrue(Math.abs(storedPitch.getFloat(aim)) <= 90F);
        Myau.endPlayerUpdate(minecraft.thePlayer, 0F, 0F, true);
    }
}
