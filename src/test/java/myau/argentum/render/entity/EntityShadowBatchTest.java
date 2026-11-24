package myau.argentum.render.entity;

import java.lang.reflect.Field;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.BlockPos;
import net.minecraft.world.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class EntityShadowBatchTest {
    private static Object field(Object object, String name) throws Exception {
        Field f = object.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(object);
    }
    private static class LitWorld extends WorldClient {
        int reads;
        int lightReads;
        int rawLight = 15;
        boolean solid = true;
        LitWorld() { super(null, new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0, EnumDifficulty.NORMAL, new Profiler()); }
        @Override public IBlockState getBlockState(BlockPos pos) { reads++; return (pos.getY() == 0 && solid ? Blocks.stone : Blocks.air).getDefaultState(); }
        @Override public int getLightFromNeighbors(BlockPos pos) { lightReads++; return rawLight; }
        @Override public float getLightBrightness(BlockPos pos) { return 1; }
    }
    @Test public void cpuLifecycleAndPacking() throws Exception {
        Bootstrap.register();
        EntityShadowBatch batch = new EntityShadowBatch();
        assertFalse(batch.isActive());
        assertFalse(batch.record(null, null, 0, 0, 0, 1, 0, 1));
        batch.discard(); batch.close(null); batch.close(null);
        LitWorld world = new LitWorld();
        EntityPig pig = new EntityPig(world);
        pig.setPosition(0.5, 1, 0.5); pig.lastTickPosX = 0.5; pig.lastTickPosY = 1; pig.lastTickPosZ = 0.5;
        Field active = EntityShadowBatch.class.getDeclaredField("active"); active.setAccessible(true); active.setBoolean(batch, true);
        assertTrue(batch.record(world, pig, 0.5, 1, 0.5, 1, 0, 0.4f));
        Object instances = field(batch, "instances");
        Field data = instances.getClass().getSuperclass().getDeclaredField("data"); data.setAccessible(true);
        int[] values = (int[]) data.get(instances);
        assertEquals(0f, Float.intBitsToFloat(values[0]), 0.0001f);
        assertEquals(1.015625f, Float.intBitsToFloat(values[1]), 0.0001f);
        assertEquals(1f, Float.intBitsToFloat(values[3]), 0.0001f);
        assertEquals(1.125f, Float.intBitsToFloat(values[5]), 0.0001f);
        assertEquals(0.5f, Float.intBitsToFloat(values[9]), 0.0001f);
        int reads = world.reads;
        int lightReads = world.lightReads;
        batch.record(world, pig, 0.5, 1, 0.5, 1, 0, 0.4f);
        assertEquals(reads, world.reads);
        assertEquals(lightReads, world.lightReads);
        batch.discard(); active.setBoolean(batch, true);
        batch.record(world, pig, 0.5, 1, 0.5, 1, 0, 0.4f);
        assertTrue(world.reads > reads);
        Field initialized = EntityShadowBatch.class.getDeclaredField("initialized"); initialized.setAccessible(true); initialized.setBoolean(batch, true);
        batch.beginFrame();
        assertFalse(batch.isActive());
        assertEquals(0, ((myau.argentum.api.render.instancing.InstanceDataBuffer) instances).count());
        active.setBoolean(batch, true);
        int before = world.reads;
        batch.record(world, pig, 0.5, 1, 0.5, 1, 0, 0.4f);
        assertTrue(world.reads > before);
        batch.close(null);
    }

    @Test public void childSizeAndRejectionFollowVanillaMath() throws Exception {
        Bootstrap.register();
        EntityShadowBatch batch = new EntityShadowBatch();
        LitWorld world = new LitWorld();
        EntityPig pig = new EntityPig(world);
        pig.setPosition(.5, 1, .5);
        pig.lastTickPosX = pig.lastTickPosZ = .5;
        pig.lastTickPosY = 1;
        pig.setGrowingAge(-100);
        Field active = EntityShadowBatch.class.getDeclaredField("active");
        active.setAccessible(true);
        active.setBoolean(batch, true);
        batch.record(world, pig, -.75, 1, .5, 1, .5f, .4f);
        var instances = (myau.argentum.api.render.instancing.InstanceDataBuffer)field(batch, "instances");
        Field data = instances.getClass().getSuperclass().getDeclaredField("data");
        data.setAccessible(true);
        int[] values = (int[])data.get(instances);
        assertEquals(1, instances.count());
        assertEquals(-1.25f, Float.intBitsToFloat(values[0]), .0001f);
        assertEquals(1.75f, Float.intBitsToFloat(values[5]), .0001f);
        for (int scenario = 0; scenario < 3; scenario++) {
            batch.discard();
            active.setBoolean(batch, true);
            world.rawLight = scenario == 0 ? 3 : 15;
            world.solid = scenario != 1;
            assertTrue(batch.record(world, pig, .5, 1, .5, scenario == 2 ? -1 : 1, 0, .4f));
            assertEquals(0, instances.count());
        }
        batch.close(null);
    }
}
