package net.minecraft.client.network;

import static org.junit.Assert.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.S0CPacketSpawnPlayer;
import net.minecraft.network.play.server.S38PacketPlayerListItem;
import net.minecraft.stats.StatFileWriter;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.profiler.Profiler;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class NetHandlerPlayClientSpawnTest {
    private static Minecraft mc;
    private NetHandlerPlayClient handler;
    private EmbeddedChannel channel;

    @BeforeClass
    public static void createMinecraft() throws Exception {
        net.minecraft.init.Bootstrap.register();
        File dir = Files.createTempDirectory("myau-player-spawn-").toFile();
        mc = new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(
                        new net.minecraft.util.Session("SpawnTest", "00000000-0000-0000-0000-000000000001", "0", "legacy"),
                        new PropertyMap(), new PropertyMap(), java.net.Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(640, 480, false, false),
                new GameConfiguration.FolderInformation(dir, dir, dir, null),
                new GameConfiguration.GameInformation(false, "test"),
                new GameConfiguration.ServerInformation(null, 0)));
        mc.gameSettings = new GameSettings();
    }

    @Before
    public void setup() throws Exception {
        NetworkManager network = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        channel = new EmbeddedChannel(network);
        handler = new NetHandlerPlayClient(mc, null, network, new GameProfile(UUID.randomUUID(), "SpawnTest"));
        network.setNetHandler(handler);
        network.setConnectionState(EnumConnectionState.PLAY);
        mc.theWorld = new WorldClient(handler,
                new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0,
                EnumDifficulty.NORMAL, new Profiler());
        Field worldField = NetHandlerPlayClient.class.getDeclaredField("clientWorldController");
        worldField.setAccessible(true);
        worldField.set(handler, mc.theWorld);
        mc.thePlayer = new EntityPlayerSP(mc, mc.theWorld, handler, new StatFileWriter());
        mc.playerController = new PlayerControllerMP(mc, handler);
    }

    @After
    public void cleanup() {
        if (handler != null) handler.cleanup();
        if (channel != null) channel.finish();
        mc.thePlayer = null;
        mc.theWorld = null;
        mc.playerController = null;
    }

    @Test
    public void addSpawnRemoveKeepsSpawnedEntityAlive() {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "RemotePlayer");
        handler.handlePlayerListItem(playerList(S38PacketPlayerListItem.Action.ADD_PLAYER, profile));

        S0CPacketSpawnPlayer spawn = spawn(profile, 42);
        handler.handleSpawnPlayer(spawn);
        assertTrue(mc.theWorld.getEntityByID(42) instanceof EntityOtherPlayerMP);
        assertEquals("RemotePlayer", ((EntityOtherPlayerMP)mc.theWorld.getEntityByID(42)).getGameProfile().getName());

        handler.handlePlayerListItem(playerList(S38PacketPlayerListItem.Action.REMOVE_PLAYER, profile));
        assertNull(handler.getPlayerInfo(profile.getId()));
        assertTrue(mc.theWorld.getEntityByID(42) instanceof EntityOtherPlayerMP);
    }

    @Test
    public void missingProfileDoesNotReplaceAnEntityUsingTheSameId() {
        int reusedId = 77;
        EntityOtherPlayerMP existing = new EntityOtherPlayerMP(mc.theWorld,
                new GameProfile(UUID.randomUUID(), "Existing"));
        mc.theWorld.addEntityToWorld(reusedId, existing);

        handler.handleSpawnPlayer(spawn(new GameProfile(UUID.randomUUID(), "NotInPlayerList"), reusedId));
        assertSame(existing, mc.theWorld.getEntityByID(reusedId));

        GameProfile laterProfile = new GameProfile(UUID.randomUUID(), "LaterPlayer");
        handler.handlePlayerListItem(playerList(S38PacketPlayerListItem.Action.ADD_PLAYER, laterProfile));
        handler.handleSpawnPlayer(spawn(laterProfile, reusedId));
        assertTrue(mc.theWorld.getEntityByID(reusedId) instanceof EntityOtherPlayerMP);
        assertEquals("LaterPlayer", ((EntityOtherPlayerMP)mc.theWorld.getEntityByID(reusedId)).getGameProfile().getName());
    }

    @Test
    public void spawnAfterPlayerListRemovalIsSkipped() {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "RemovedBeforeSpawn");
        handler.handlePlayerListItem(playerList(S38PacketPlayerListItem.Action.ADD_PLAYER, profile));
        handler.handlePlayerListItem(playerList(S38PacketPlayerListItem.Action.REMOVE_PLAYER, profile));

        handler.handleSpawnPlayer(spawn(profile, 88));

        assertNull(handler.getPlayerInfo(profile.getId()));
        assertNull(mc.theWorld.getEntityByID(88));
    }

    private S0CPacketSpawnPlayer spawn(GameProfile profile, int entityId) {
        EntityOtherPlayerMP source = new EntityOtherPlayerMP(mc.theWorld, profile);
        source.setEntityId(entityId);
        return new S0CPacketSpawnPlayer(source);
    }

    private S38PacketPlayerListItem playerList(S38PacketPlayerListItem.Action action, GameProfile profile) {
        try {
            S38PacketPlayerListItem packet = new S38PacketPlayerListItem();
            Field actionField = S38PacketPlayerListItem.class.getDeclaredField("action");
            actionField.setAccessible(true);
            actionField.set(packet, action);
            packet.getEntries().add(packet.new AddPlayerData(profile, 0, WorldSettings.GameType.SURVIVAL, null));
            return packet;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
