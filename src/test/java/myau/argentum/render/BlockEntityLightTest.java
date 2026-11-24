package myau.argentum.render;

import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.init.Bootstrap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.nbt.NBTTagCompound;
import java.lang.reflect.Method;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.BlockPos;
import net.minecraft.world.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class BlockEntityLightTest {
    @Test public void boundariesAndForget() {
        BlockEntityLight light = new BlockEntityLight();
        light.invalidate(-16, 0, -16, -16, 0, -16);
        assertEquals(1, light.generation(new BlockPos(-16, 0, -16)));
        assertEquals(1, light.generation(new BlockPos(-17, 0, -17)));
        assertEquals(0, light.generation(new BlockPos(0, 0, 0)));
        assertEquals(0, light.generation(new BlockPos(-16, -1, -16)));
        light.invalidate(-8, 255, -8, -8, 255, -8);
        assertEquals(1, light.generation(new BlockPos(-8, 255, -8)));
        assertEquals(0, light.generation(new BlockPos(-8, 256, -8)));
        light.forgetChunk(-1, -1);
        assertEquals(0, light.generation(new BlockPos(-8, 0, -8)));
        assertEquals(0, light.generation(new BlockPos(-8, 255, -8)));
        assertEquals(1, light.generation(new BlockPos(-17, 0, -17)));
    }
    @Test public void worldIsolationAndUnload() {
        Bootstrap.register();
        WorldSettings settings = new WorldSettings(1L, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT);
        WorldClient a = new WorldClient(null, settings, 0, EnumDifficulty.NORMAL, new Profiler());
        WorldClient b = new WorldClient(null, settings, 0, EnumDifficulty.NORMAL, new Profiler());
        ChunkProviderClient provider = (ChunkProviderClient) a.getChunkProvider();
        provider.loadChunk(0, 0);
        a.argentum$getBlockEntityLight().invalidate(4, 4, 4, 4, 4, 4);
        assertEquals(1, a.argentum$getBlockEntityLight().generation(new BlockPos(4, 4, 4)));
        assertEquals(0, b.argentum$getBlockEntityLight().generation(new BlockPos(4, 4, 4)));
        provider.unloadChunk(0, 0);
        assertEquals(0, a.argentum$getBlockEntityLight().generation(new BlockPos(4, 4, 4)));
    }

    private static class CountingWorld extends WorldClient {
        int calls, value;
        CountingWorld(WorldSettings settings) { super(null, settings, 0, EnumDifficulty.NORMAL, new Profiler()); }
        @Override public int getCombinedLight(BlockPos pos, int lightValue) { calls++; return value; }
    }

    @Test public void dispatcherCachesMaterialByRendererClass() throws Exception {
        java.lang.reflect.Field singleton = net.minecraft.client.Minecraft.class.getDeclaredField("theMinecraft");
        singleton.setAccessible(true);
        Object previousMinecraft = singleton.get(null);
        if (previousMinecraft == null) {
            java.lang.reflect.Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            singleton.set(null, ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(net.minecraft.client.Minecraft.class));
        }
        TileEntityRendererDispatcher dispatcher;
        try { dispatcher = TileEntityRendererDispatcher.instance; }
        finally { singleton.set(null, previousMinecraft); }
        var backend = new myau.argentum.render.entity.instancing.ModelInstancer();
        var instancing = new myau.argentum.render.entity.instancing.EntityInstancing(backend);
        try {
        Method lookup = TileEntityRendererDispatcher.class.getDeclaredMethod("getTilePass", TileEntity.class, net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer.class, myau.argentum.render.entity.instancing.EntityInstancing.class);
        lookup.setAccessible(true);
        TileEntity tile = new TileEntityChest();
        var chest = new net.minecraft.client.renderer.tileentity.TileEntityChestRenderer();
        var skull = new net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer();
        var unsupported = new net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer<TileEntity>() {
            public void renderTileEntityAt(TileEntity t, double x, double y, double z, float partialTicks, int stage) {}
        };
        var cull = myau.argentum.render.entity.instancing.InstanceRenderPass.CULL_BACK;
        var noCull = myau.argentum.render.entity.instancing.InstanceRenderPass.NO_CULL;
        assertEquals(cull, lookup.invoke(dispatcher, tile, chest, instancing));
        tile.argentum$setPass(myau.argentum.render.entity.instancing.InstanceRenderPass.NORMAL);
        assertEquals(myau.argentum.render.entity.instancing.InstanceRenderPass.NORMAL, lookup.invoke(dispatcher, tile, new net.minecraft.client.renderer.tileentity.TileEntityChestRenderer(), instancing));
        assertEquals(noCull, lookup.invoke(dispatcher, tile, skull, instancing));
        assertNull(lookup.invoke(dispatcher, tile, unsupported, instancing));
        tile.argentum$setPass(cull);
        assertEquals(cull, lookup.invoke(dispatcher, tile, unsupported, instancing));
        assertEquals(cull, lookup.invoke(dispatcher, tile, chest, instancing));
        } finally { backend.close(null); }
    }

    @Test public void dispatcherCachesAndInvalidates() throws Exception {
        Bootstrap.register();
        WorldSettings settings = new WorldSettings(1L, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT);
        CountingWorld a = new CountingWorld(settings), b = new CountingWorld(settings);
        java.lang.reflect.Field singleton = net.minecraft.client.Minecraft.class.getDeclaredField("theMinecraft");
        singleton.setAccessible(true);
        Object previousMinecraft = singleton.get(null);
        if (previousMinecraft == null) {
            java.lang.reflect.Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            singleton.set(null, ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(net.minecraft.client.Minecraft.class));
        }
        TileEntityRendererDispatcher dispatcher;
        try { dispatcher = TileEntityRendererDispatcher.instance; }
        finally { singleton.set(null, previousMinecraft); }
        World previous = dispatcher.worldObj;
        Method lookup = TileEntityRendererDispatcher.class.getDeclaredMethod("getTileLight", TileEntity.class);
        lookup.setAccessible(true);
        TileEntity tile = new TileEntityChest();
        try {
            tile.setWorldObj(a); tile.setPos(new BlockPos(4, 4, 4)); dispatcher.setWorld(a);
            assertEquals(0, lookup.invoke(dispatcher, tile));
            assertEquals(0, lookup.invoke(dispatcher, tile));
            assertEquals(1, a.calls);
            a.value = 42; a.argentum$getBlockEntityLight().invalidate(4, 4, 4, 4, 4, 4);
            assertEquals(42, lookup.invoke(dispatcher, tile)); assertEquals(2, a.calls);
            a.argentum$getBlockEntityLight().forgetChunk(0, 0);
            assertEquals(42, lookup.invoke(dispatcher, tile)); assertEquals(3, a.calls);
            tile.setWorldObj(b); dispatcher.setWorld(b); b.value = 7;
            assertEquals(7, lookup.invoke(dispatcher, tile)); assertEquals(1, b.calls);
            tile.setPos(new BlockPos(36, 4, 4)); b.value = 8;
            assertEquals(8, lookup.invoke(dispatcher, tile)); assertEquals(2, b.calls);
            NBTTagCompound nbt = new NBTTagCompound(); nbt.setInteger("x", 68); nbt.setInteger("y", 4); nbt.setInteger("z", 4);
            tile.readFromNBT(nbt); b.value = 9;
            assertEquals(9, lookup.invoke(dispatcher, tile)); assertEquals(3, b.calls);
            ChunkProviderClient provider = (ChunkProviderClient) b.getChunkProvider();
            provider.loadChunk(4, 0);
            b.argentum$getBlockEntityLight().invalidate(68, 4, 4, 68, 4, 4); b.value = 10;
            assertEquals(10, lookup.invoke(dispatcher, tile)); assertEquals(4, b.calls);
            provider.unloadChunk(4, 0); b.value = 11;
            assertEquals(11, lookup.invoke(dispatcher, tile)); assertEquals(5, b.calls);
        } finally { dispatcher.setWorld(previous); }
    }
}
