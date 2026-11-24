package myau;

import static org.junit.Assert.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.LivingUpdateEvent;
import myau.events.PacketEvent;
import myau.events.PlayerActionEvent;
import myau.events.PlayerUpdateEvent;
import myau.events.UpdateEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.stats.StatFileWriter;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Session;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/** Exercises the outer EntityPlayerSP update path with an in-memory connection. */
public class PlayerUpdateLifecycleTest {
    private static Minecraft mc;
    private EmbeddedChannel channel;

    @BeforeClass
    public static void createMinecraft() throws Exception {
        net.minecraft.init.Bootstrap.register();
        var directory = Files.createTempDirectory("player-update-lifecycle-").toFile();
        mc = new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(
                        new Session("LifecycleTest", "00000000-0000-0000-0000-000000000001", "0", "legacy"),
                        new PropertyMap(), new PropertyMap(), java.net.Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(640, 480, false, false),
                new GameConfiguration.FolderInformation(directory, directory, directory, null),
                new GameConfiguration.GameInformation(false, "test"),
                new GameConfiguration.ServerInformation(null, 0)));
        mc.gameSettings = new GameSettings();
    }

    @Before
    public void setup() throws Exception {
        Myau.shutdown();
        Myau.initializeServices(Files.createTempDirectory("player-update-config-"), Runnable::run);
        NetworkManager network = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        channel = new EmbeddedChannel(network);
        NetHandlerPlayClient handler = new NetHandlerPlayClient(
                mc, null, network, new GameProfile(UUID.randomUUID(), "LifecycleTest"));
        network.setNetHandler(handler);
        network.setConnectionState(EnumConnectionState.PLAY);
        mc.theWorld = new WorldClient(handler,
                new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0,
                EnumDifficulty.NORMAL, mc.mcProfiler);
        mc.thePlayer = new EntityPlayerSP(mc, mc.theWorld, handler, new StatFileWriter());
        // Fixed fixture entity IDs must never collide with the global player ID counter.
        mc.thePlayer.setEntityId(-1);
        mc.thePlayer.movementInput = new MovementInput();
        mc.thePlayer.setPosition(0, 0, 0);
        mc.playerController = new PlayerControllerMP(mc, handler);
        mc.inGameHasFocus = true;
        mc.currentScreen = null;
        mc.theWorld.doPreChunk(0, 0, true);
        var view = Minecraft.class.getDeclaredField("renderViewEntity");
        view.setAccessible(true);
        view.set(mc, mc.thePlayer);
    }

    @After
    public void cleanup() {
        Myau.shutdown();
        if (channel != null)
            channel.finishAndReleaseAll();
        mc.thePlayer = null;
        mc.theWorld = null;
        EventManager.clear();
    }

    @Test
    public void outerUpdateUsesCurrentRotationBeforePhysicsAndOrdersActionsBeforeC03AndPost() {
        Object owner = new Object();
        List<String> order = new ArrayList<>();
        float[] inputYaw = {Float.NaN};
        float[] inputCameraYaw = {Float.NaN};
        float[] actionYaw = {Float.NaN};
        float[] packetYaw = {Float.NaN};
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                if (event.getType() == EventType.PRE) {
                    order.add("pre");
                    event.requestRotation(owner, 90, 20, 1);
                    event.requestMovementYaw(owner, 90);
                } else {
                    order.add("post");
                }
            }

            @EventTarget
            public void living(LivingUpdateEvent ignored) {
                order.add("physics");
                inputYaw[0] = Myau.rotationState().movementYaw(-1);
                inputCameraYaw[0] = mc.thePlayer.rotationYaw;
            }

            @EventTarget
            public void action(PlayerActionEvent ignored) {
                order.add("action");
                actionYaw[0] = mc.thePlayer.rotationYaw;
            }

            @EventTarget
            public void walking(PlayerUpdateEvent ignored) {
                order.add("walking");
            }

            @EventTarget
            public void packet(PacketEvent event) {
                if (event.getType() == EventType.SEND && event.getPacket() instanceof C03PacketPlayer) {
                    order.add("c03");
                    packetYaw[0] = ((C03PacketPlayer) event.getPacket()).getYaw();
                }
            }
        });
        mc.thePlayer.rotationYaw = 30;
        mc.thePlayer.rotationPitch = 10;

        mc.thePlayer.onUpdate();

        assertEquals(90, inputYaw[0], 0.001F);
        assertEquals(30, inputCameraYaw[0], 0.001F);
        assertEquals(90, actionYaw[0], 0.001F);
        assertEquals(90, packetYaw[0], 0.001F);
        assertEquals(List.of("pre", "action", "physics", "walking", "c03", "post"), order);
        assertEquals(30, mc.thePlayer.rotationYaw, 0.001F);
        assertEquals(10, mc.thePlayer.rotationPitch, 0.001F);
        assertFalse(Myau.rotationState().active());
    }

    @Test
    public void releaseAndPreemptionDoNotReusePriorMovementYaw() {
        Object owner = new Object();
        Object preemptor = new Object();
        boolean[] request = {true};
        boolean[] preempt = {false};
        List<Float> movementYaws = new ArrayList<>();
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                if (event.getType() != EventType.PRE)
                    return;
                if (request[0]) {
                    event.requestRotation(owner, 90, 0, 4);
                    event.requestMovementYaw(owner, 90);
                }
                if (preempt[0])
                    event.requestRotation(preemptor, 140, 0, 10);
            }

            @EventTarget
            public void living(LivingUpdateEvent ignored) {
                movementYaws.add(Myau.rotationState().movementYaw(30));
            }
        });
        mc.thePlayer.rotationYaw = 30;
        mc.thePlayer.onUpdate();
        request[0] = false;
        mc.thePlayer.onUpdate();
        preempt[0] = true;
        request[0] = true;
        mc.thePlayer.onUpdate();

        assertEquals(90, movementYaws.get(0), 0.001F);
        assertEquals(30, movementYaws.get(1), 0.001F);
        assertEquals(30, movementYaws.get(2), 0.001F);
        assertFalse(Myau.rotationState().active());
    }

    @Test
    public void directWalkingFallbackDispatchesOneBalancedLifecycle() {
        List<EventType> updates = new ArrayList<>();
        int[] actions = {0}, earlyActions = {0};
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                updates.add(event.getType());
            }
            @EventTarget
            public void action(PlayerUpdateEvent ignored) {
                actions[0]++;
            }
            @EventTarget
            public void earlyAction(PlayerActionEvent ignored) {
                earlyActions[0]++;
            }
        });

        mc.thePlayer.onUpdateWalkingPlayer();

        assertEquals(List.of(EventType.PRE, EventType.POST), updates);
        assertEquals(1, actions[0]);
        assertEquals(1, earlyActions[0]);
        assertFalse(Myau.rotationState().active());
    }

    @Test
    public void failedActionRestoresCameraAndReleasesMovementLease() {
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                event.requestRotation(this, 90, 20, 1);
                event.requestMovementYaw(this, 90);
            }
            @EventTarget
            public void action(PlayerActionEvent ignored) {
                throw new AssertionError("action fixture failure");
            }
        });
        mc.thePlayer.rotationYaw = 30;
        mc.thePlayer.rotationPitch = 10;
        try {
            mc.thePlayer.onUpdate();
            fail("Expected action failure");
        } catch (AssertionError expected) {
            assertEquals("action fixture failure", expected.getMessage());
        }
        assertEquals(30, mc.thePlayer.rotationYaw, 0);
        assertEquals(10, mc.thePlayer.rotationPitch, 0);
        assertFalse(Myau.rotationState().active());
    }

    @Test
    public void failedPhysicsRestoresCameraAndSkipsPost() {
        List<EventType> updates = new ArrayList<>();
        Object observer = new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                updates.add(event.getType());
            }
        };
        EventManager.register(observer);
        EntityPlayerSP previous = mc.thePlayer;
        EntityPlayerSP failing =
                new EntityPlayerSP(mc, mc.theWorld, previous.sendQueue, new StatFileWriter()) {
                    @Override
                    public void onLivingUpdate() {
                        throw new IllegalStateException("fixture failure");
                    }
                };
        failing.movementInput = new MovementInput();
        failing.setPosition(0, 0, 0);
        failing.rotationYaw = 25;
        failing.rotationPitch = 12;
        mc.thePlayer = failing;

        try {
            failing.onUpdate();
            fail("Expected the fixture exception");
        } catch (IllegalStateException expected) {
            assertEquals("fixture failure", expected.getMessage());
        }

        assertEquals(List.of(EventType.PRE), updates);
        assertEquals(25, failing.rotationYaw, 0.001F);
        assertEquals(12, failing.rotationPitch, 0.001F);
        assertFalse(Myau.rotationState().active());
        mc.thePlayer = previous;
    }

    @Test
    public void mountedUpdateBalancesPreAndPostWithoutSilentAnglesOrActions() {
        Object owner = new Object();
        List<EventType> updates = new ArrayList<>();
        int[] actions = {0}, earlyActions = {0};
        float[] movementYaw = {Float.NaN};
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                updates.add(event.getType());
                if (event.getType() == EventType.PRE) {
                    event.requestRotation(owner, 90, 0, 0);
                    event.requestMovementYaw(owner, 90);
                }
            }
            @EventTarget
            public void action(PlayerUpdateEvent ignored) {
                actions[0]++;
            }
            @EventTarget
            public void earlyAction(PlayerActionEvent ignored) {
                earlyActions[0]++;
            }
            @EventTarget
            public void living(LivingUpdateEvent ignored) {
                movementYaw[0] = Myau.rotationState().movementYaw(30);
            }
        });
        EntityBoat boat = new EntityBoat(mc.theWorld);
        boat.setPosition(0, 0, 0);
        mc.theWorld.addEntityToWorld(81, boat);
        mc.thePlayer.mountEntity(boat);
        mc.thePlayer.rotationYaw = 30;

        mc.thePlayer.onUpdate();

        assertTrue(mc.thePlayer.isRiding());
        assertEquals(List.of(EventType.PRE, EventType.POST), updates);
        assertEquals(0, actions[0]);
        assertEquals(0, earlyActions[0]);
        assertEquals(30, movementYaw[0], 0.001F);
        assertEquals(30, mc.thePlayer.rotationYaw, 0.001F);
        assertFalse(Myau.rotationState().active());
    }

    @Test
    public void replacementPlayerSkipsCombatPostAndRestoresOriginalCamera() {
        List<EventType> updates = new ArrayList<>();
        EntityPlayerSP original = mc.thePlayer;
        EntityPlayerSP replacement =
                new EntityPlayerSP(mc, mc.theWorld, original.sendQueue, new StatFileWriter());
        replacement.movementInput = new MovementInput();
        replacement.setPosition(0, 0, 0);
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                updates.add(event.getType());
            }
            @EventTarget
            public void action(PlayerUpdateEvent ignored) {
                mc.thePlayer = replacement;
            }
        });
        original.rotationYaw = 25;
        original.rotationPitch = 12;

        original.onUpdate();

        assertEquals(List.of(EventType.PRE), updates);
        assertEquals(25, original.rotationYaw, 0.001F);
        assertEquals(12, original.rotationPitch, 0.001F);
        assertFalse(Myau.rotationState().active());
        mc.thePlayer = original;
    }

    @Test
    public void worldReplacementDuringPhysicsSuppressesOldScopeActionsAndPost() {
        var previousWorld = mc.theWorld;
        var replacement = new WorldClient(mc.thePlayer.sendQueue,
                new WorldSettings(2, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0,
                EnumDifficulty.NORMAL, mc.mcProfiler);
        int[] actions = {0}, post = {0};
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                if (event.getType() == EventType.PRE) {
                    event.requestRotation(this, 90, 25, 5);
                    event.requestMovementYaw(this, 90);
                } else
                    post[0]++;
            }
            @EventTarget
            public void living(LivingUpdateEvent event) {
                mc.theWorld = replacement;
            }
            @EventTarget
            public void action(PlayerUpdateEvent event) {
                actions[0]++;
            }
        });
        mc.thePlayer.rotationYaw = 30;
        mc.thePlayer.onUpdate();
        assertEquals(0, actions[0]);
        assertEquals(0, post[0]);
        assertEquals(30, mc.thePlayer.rotationYaw, 0);
        assertFalse(Myau.rotationState().active());
        mc.theWorld = previousWorld;
    }

    @Test
    public void releaseAtResolvedActionBoundaryRestoresCameraForTheWalkingPacket() {
        Object owner = new Object();
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                if (event.getType() == EventType.PRE)
                    event.requestRotation(owner, 90, 20, 5);
            }
            @EventTarget
            public void action(PlayerUpdateEvent event) {
                Myau.releaseOwner(owner);
            }
        });
        mc.thePlayer.rotationYaw = 30;
        mc.thePlayer.rotationPitch = 10;
        mc.thePlayer.onUpdate();
        C03PacketPlayer movement = null;
        for (Object packet; (packet = channel.readOutbound()) != null;) {
            if (packet instanceof C03PacketPlayer current)
                movement = current;
        }
        assertNotNull(movement);
        assertEquals(30, movement.getYaw(), 0.001);
        assertEquals(10, movement.getPitch(), 0.001);
        assertEquals(30, mc.thePlayer.rotationYaw, 0);
        assertFalse(Myau.rotationState().active());
    }
}
