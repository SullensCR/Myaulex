package net.minecraft.client.network;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Blocks;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.S21PacketChunkData;
import net.minecraft.network.play.server.S26PacketMapChunkBulk;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.BlockPos;
import net.minecraft.util.Session;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class ChunkDataBoundsTest
{
    private static Minecraft mc;
    private NetHandlerPlayClient handler;
    private EmbeddedChannel channel;

    @BeforeClass
    public static void initializeMinecraft() throws Exception
    {
        Bootstrap.register();
        File directory = Files.createTempDirectory("myau-chunk-data-").toFile();
        mc = new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(
                        new Session("ChunkTest", "00000000-0000-0000-0000-000000000001", "0", "legacy"),
                        new PropertyMap(), new PropertyMap(), java.net.Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(640, 480, false, false),
                new GameConfiguration.FolderInformation(directory, directory, directory, null),
                new GameConfiguration.GameInformation(false, "test"),
                new GameConfiguration.ServerInformation(null, 0)));
        mc.gameSettings = new GameSettings();
    }

    @Before
    public void setup() throws Exception
    {
        NetworkManager network = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        channel = new EmbeddedChannel(network);
        handler = new NetHandlerPlayClient(mc, null, network, new GameProfile(UUID.randomUUID(), "ChunkTest"));
        network.setNetHandler(handler);
        network.setConnectionState(EnumConnectionState.PLAY);
        setClientWorld(new WorldClient(handler,
                new WorldSettings(1L, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                0, EnumDifficulty.NORMAL, new Profiler()));
    }

    @After
    public void cleanup()
    {
        if (handler != null)
        {
            handler.cleanup();
        }

        if (channel != null)
        {
            channel.finish();
        }

        mc.theWorld = null;
    }

    @Test
    public void shortSelectedSectionIsRejectedBeforeChunkMutation()
    {
        Chunk chunk = newChunk(mc.theWorld, 0, 0);
        byte[] truncated = new byte[256];

        assertFalse(Chunk.isValidChunkData(truncated, 1, true, true));

        for (int attempt = 0; attempt < 2; ++attempt)
        {
            try
            {
                chunk.fillChunk(truncated, 1, true);
                fail("short section data must be rejected");
            }
            catch (IllegalArgumentException expected)
            {
                assertNull(chunk.getBlockStorageArray()[0]);
            }
        }
    }

    @Test
    public void malformedS21IsDroppedBeforeLoadAndWarnsOnce() throws Exception
    {
        S21PacketChunkData malformed = readChunkPacket(7, -3, true, 1, new byte[256]);
        ChunkProviderClient provider = (ChunkProviderClient)mc.theWorld.getChunkProvider();

        handler.handleChunkData(malformed);
        assertEquals(0, provider.getLoadedChunkCount());
        assertTrue(wasMalformedWarningLogged());

        handler.handleChunkData(malformed);
        assertEquals(0, provider.getLoadedChunkCount());
        assertTrue(wasMalformedWarningLogged());
    }

    @Test
    public void malformedLaterS26EntryDoesNotApplyEarlierValidEntry() throws Exception
    {
        WorldClient sourceWorld = newWorld(0);
        Chunk first = newChunk(sourceWorld, 4, 5);
        Chunk second = newChunk(sourceWorld, 6, 5);
        setSourceSection(first, Blocks.stone.getDefaultState());
        setSourceSection(second, Blocks.stone.getDefaultState());
        S26PacketMapChunkBulk packet = new S26PacketMapChunkBulk(List.of(first, second));

        Field chunksDataField = S26PacketMapChunkBulk.class.getDeclaredField("chunksData");
        chunksDataField.setAccessible(true);
        S21PacketChunkData.Extracted[] chunksData = (S21PacketChunkData.Extracted[])chunksDataField.get(packet);
        chunksData[1].dataSize = 1;
        chunksData[1].data = new byte[256];

        ChunkProviderClient provider = (ChunkProviderClient)mc.theWorld.getChunkProvider();
        handler.handleMapChunkBulk(packet);

        assertEquals(0, provider.getLoadedChunkCount());
        assertTrue(wasMalformedWarningLogged());
    }

    @Test
    public void fullChunkWithZeroMaskStillUnloadsChunk()
    {
        ChunkProviderClient provider = (ChunkProviderClient)mc.theWorld.getChunkProvider();
        newChunk(mc.theWorld, 2, 3);
        assertEquals(1, provider.getLoadedChunkCount());

        handler.handleChunkData(readChunkPacket(2, 3, true, 0, new byte[0]));

        assertEquals(0, provider.getLoadedChunkCount());
    }

    @Test
    public void noSkylightPartialUpdateRetainsUntouchedSectionLightsAndBiomes() throws Exception
    {
        WorldClient nether = newWorld(-1);
        setClientWorld(nether);
        Chunk chunk = newChunk(nether, 0, 0);
        int sectionBytes = 8192 + 2048;
        byte[] initial = new byte[2 * sectionBytes + 256];
        putState(initial, 0, Blocks.dirt.getDefaultState());
        putState(initial, 8192, Blocks.dirt.getDefaultState());
        Arrays.fill(initial, 2 * 8192, 2 * 8192 + 2048, (byte)0x33);
        Arrays.fill(initial, 2 * 8192 + 2048, 2 * sectionBytes, (byte)0x5A);
        Arrays.fill(initial, 2 * sectionBytes, initial.length, (byte)42);
        chunk.fillChunk(initial, 3, true);
        byte[] untouchedLight = chunk.getBlockStorageArray()[1].getBlocklightArray().getData().clone();
        byte[] untouchedBiomes = chunk.getBiomeArray().clone();

        byte[] partial = new byte[sectionBytes];
        putState(partial, 0, Blocks.gold_block.getDefaultState());
        Arrays.fill(partial, 8192, partial.length, (byte)0x7C);
        handler.handleChunkData(readChunkPacket(0, 0, false, 1, partial));

        assertEquals(Blocks.gold_block.getDefaultState(), chunk.getBlockState(new BlockPos(0, 0, 0)));
        assertEquals(Blocks.dirt.getDefaultState(), chunk.getBlockState(new BlockPos(0, 16, 0)));
        byte[] updatedLight = new byte[2048];
        Arrays.fill(updatedLight, (byte)0x7C);
        assertArrayEquals(updatedLight, chunk.getBlockStorageArray()[0].getBlocklightArray().getData());
        assertArrayEquals(untouchedLight, chunk.getBlockStorageArray()[1].getBlocklightArray().getData());
        assertArrayEquals(untouchedBiomes, chunk.getBiomeArray());
    }

    @Test
    public void fullUnsignedMaskLoadsAllSectionsAndBiomeData()
    {
        Chunk chunk = newChunk(mc.theWorld, 0, 0);
        int sectionBytes = 8192 + 2048 + 2048;
        byte[] data = new byte[16 * sectionBytes + 256];
        putState(data, 0, Blocks.stone.getDefaultState());
        data[16 * sectionBytes] = 42;

        assertTrue(Chunk.isValidChunkData(data, 0xFFFF, true, true));
        chunk.fillChunk(data, 0xFFFF, true);

        assertNotNull(chunk.getBlockStorageArray()[0]);
        assertNotNull(chunk.getBlockStorageArray()[15]);
        assertEquals(Blocks.stone.getDefaultState(), chunk.getBlockState(new BlockPos(0, 0, 0)));
        assertEquals(42, chunk.getBiomeArray()[0] & 255);
    }

    @Test
    public void s21ReadsSectionMaskAsUnsignedSixteenBitValue() throws Exception
    {
        byte[] data = new byte[8192 + 2048 + 2048 + 256];
        PacketBuffer input = new PacketBuffer(Unpooled.buffer());
        input.writeInt(0);
        input.writeInt(0);
        input.writeBoolean(true);
        input.writeShort(0x8000);
        input.writeByteArray(data);

        S21PacketChunkData packet = new S21PacketChunkData();

        try
        {
            packet.readPacketData(input);
        }
        finally
        {
            input.release();
        }

        assertEquals(0x8000, packet.getExtractedSize());
        assertTrue(Chunk.isValidChunkData(packet.getExtractedDataBytes(), packet.getExtractedSize(), true, true));
    }

    private static WorldClient newWorld(int dimension)
    {
        return new WorldClient(null,
                new WorldSettings(1L, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                dimension, EnumDifficulty.NORMAL, new Profiler());
    }

    private static Chunk newChunk(WorldClient world, int x, int z)
    {
        return ((ChunkProviderClient)world.getChunkProvider()).loadChunk(x, z);
    }

    private void setClientWorld(WorldClient world) throws Exception
    {
        mc.theWorld = world;
        Field worldField = NetHandlerPlayClient.class.getDeclaredField("clientWorldController");
        worldField.setAccessible(true);
        worldField.set(handler, world);
    }

    private boolean wasMalformedWarningLogged() throws Exception
    {
        Field warningField = NetHandlerPlayClient.class.getDeclaredField("malformedChunkDataWarningLogged");
        warningField.setAccessible(true);
        return warningField.getBoolean(handler);
    }

    private static S21PacketChunkData readChunkPacket(int x, int z, boolean full, int mask, byte[] data)
    {
        PacketBuffer input = new PacketBuffer(Unpooled.buffer());
        input.writeInt(x);
        input.writeInt(z);
        input.writeBoolean(full);
        input.writeShort(mask);
        input.writeByteArray(data);
        S21PacketChunkData packet = new S21PacketChunkData();

        try
        {
            packet.readPacketData(input);
        }
        catch (java.io.IOException failure)
        {
            throw new AssertionError(failure);
        }
        finally
        {
            input.release();
        }

        return packet;
    }

    private static void setSourceSection(Chunk chunk, net.minecraft.block.state.IBlockState state)
    {
        ExtendedBlockStorage section = new ExtendedBlockStorage(0, true);
        section.getData()[0] = (char)Block.BLOCK_STATE_IDS.get(state);
        chunk.getBlockStorageArray()[0] = section;
    }

    private static void putState(byte[] data, int offset, net.minecraft.block.state.IBlockState state)
    {
        int id = Block.BLOCK_STATE_IDS.get(state);
        data[offset] = (byte)id;
        data[offset + 1] = (byte)(id >>> 8);
    }
}
