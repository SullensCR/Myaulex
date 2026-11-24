package myau.argentum.render.blockentity;

import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.BlockPos;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.init.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.Random;

import static org.junit.Assert.*;

public class EnderChestBakingInvalidationTest {
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    private static final class NotificationWorld extends WorldClient {
        int rebuilds;
        BlockPos from, to;
        NotificationWorld() { super(null, null, 0, EnumDifficulty.NORMAL, new Profiler()); }
        @Override public void markBlockRangeForRenderUpdate(BlockPos from, BlockPos to) {
            this.rebuilds++;
            this.from = from;
            this.to = to;
        }
        @Override public void playSoundEffect(double x, double y, double z, String sound, float volume, float pitch) { }
    }

    @Test public void clientTickNotifiesOnlyWhenOpenSemanticsChange() throws Exception {
        NotificationWorld world = (NotificationWorld) unsafe().allocateInstance(NotificationWorld.class);
        field(net.minecraft.world.World.class, "isRemote").setBoolean(world, true);
        field(net.minecraft.world.World.class, "rand").set(world, new Random(0));
        var pos = new BlockPos(4, 5, 6);
        var chest = new TileEntityEnderChest();
        chest.setWorldObj(world);
        chest.setPos(pos);

        chest.update();
        chest.update();
        assertEquals(0, world.rebuilds);

        chest.lidAngle = .1F;
        chest.numPlayersUsing = 1;
        chest.update();
        assertEquals(1, world.rebuilds);
        assertEquals(pos, world.from);
        assertEquals(pos, world.to);
        chest.update();
        assertEquals(1, world.rebuilds);

        chest.numPlayersUsing = 0;
        chest.lidAngle = .1F;
        chest.update();
        assertEquals(1, world.rebuilds); // previous angle still makes the chest open this tick
        chest.update();
        assertEquals(2, world.rebuilds);
        chest.update();
        assertEquals(2, world.rebuilds);

        var nbt = new net.minecraft.nbt.NBTTagCompound();
        chest.writeToNBT(nbt);
        assertEquals(pos.getX(), nbt.getInteger("x"));
        assertEquals(pos.getY(), nbt.getInteger("y"));
        assertEquals(pos.getZ(), nbt.getInteger("z"));
        assertFalse(nbt.hasKey("argentum$open"));
    }

    @Test public void serverWorldNeverSchedulesClientTerrainRebuilds() throws Exception {
        NotificationWorld world = (NotificationWorld) unsafe().allocateInstance(NotificationWorld.class);
        field(net.minecraft.world.World.class, "isRemote").setBoolean(world, false);
        field(net.minecraft.world.World.class, "rand").set(world, new Random(0));
        var chest = new TileEntityEnderChest();
        chest.setWorldObj(world);
        chest.setPos(new BlockPos(1, 2, 3));
        chest.lidAngle = .1F;
        chest.update();
        assertEquals(0, world.rebuilds);
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (Unsafe) field.get(null);
    }
    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name); field.setAccessible(true); return field;
    }
}
