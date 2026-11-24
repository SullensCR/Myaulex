package myau.argentum.render.blockentity;

import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.*;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;
import org.junit.Test;
import org.junit.BeforeClass;
import sun.misc.Unsafe;

import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.*;

public class BakedBlockEntitySnapshotTest {
    @BeforeClass public static void bootstrap() { net.minecraft.init.Bootstrap.register(); }

    @Test public void capturesChestLidViewersPositionAndBlockStateByValue() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            TileEntityChest tile = new TileEntityChest(1);
            tile.lidAngle = .75F; tile.prevLidAngle = .5F; tile.numPlayersUsing = 2;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(3, 4, 5);
            IBlockState state = net.minecraft.init.Blocks.chest.getDefaultState();
            try (BakedBlockEntitySnapshot handle = capture(tile, TileEntityChestRenderer.class, state, pos)) {
                pos.set(8, 9, 10); tile.lidAngle = 0; tile.prevLidAngle = 0; tile.numPlayersUsing = 0;
                var value = handle.value();
                assertEquals(new BakedBlockEntitySnapshot.Position(3, 4, 5), value.position());
                assertSame(state, value.blockState());
                assertSame(TileEntityChestRenderer.class, value.rendererClass());
                assertEquals(new BakedBlockEntitySnapshot.Chest(.75F, .5F, 2,
                        BakedBlockEntitySnapshot.ChestType.TRAPPED), value.data());
                assertTrue(((BakedBlockEntitySnapshot.Chest)value.data()).open());
            }
        }
    }

    @Test public void capturesEnderChestStaticSkullAndBannerValuesWithoutRetainingMutableState() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            TileEntityEnderChest ender = new TileEntityEnderChest();
            ender.lidAngle = .25F; ender.prevLidAngle = .5F; ender.numPlayersUsing = 1;
            try (var handle = capture(ender, TileEntityEnderChestRenderer.class, net.minecraft.init.Blocks.ender_chest.getDefaultState(), new BlockPos(1, 2, 3))) {
                assertEquals(new BakedBlockEntitySnapshot.EnderChest(.25F, .5F, 1, BakedBlockEntitySnapshot.ChestType.ENDER), handle.value().data());
            }

            TileEntitySkull skull = new TileEntitySkull(); skull.setType(2); skull.setSkullRotation(7);
            try (var handle = capture(skull, TileEntitySkullRenderer.class, net.minecraft.init.Blocks.skull.getDefaultState(), new BlockPos(1, 2, 3))) {
                skull.setType(1); skull.setSkullRotation(3);
                assertEquals(new BakedBlockEntitySnapshot.Skull(2, 7, null), handle.value().data());
            }

            TileEntityBanner banner = new TileEntityBanner();
            NBTTagList patterns = new NBTTagList(); NBTTagCompound pattern = new NBTTagCompound();
            pattern.setString("Pattern", "stripe_top"); pattern.setInteger("Color", 4); patterns.appendTag(pattern);
            set(banner, "baseColor", 2); set(banner, "patterns", patterns);
            try (var handle = capture(banner, TileEntityBannerRenderer.class, net.minecraft.init.Blocks.standing_banner.getDefaultState(), new BlockPos(4, 5, 6))) {
                NBTTagCompound changed = new NBTTagCompound(); changed.setString("Pattern", "cross"); patterns.appendTag(changed);
                set(banner, "baseColor", 7);
                assertEquals(new BakedBlockEntitySnapshot.Banner(), handle.value().data());
            }
        }
    }

    @Test public void preparedPlayerHeadIsPinnedOnceAndReleasedIdempotently() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            TileEntitySkull skull = new TileEntitySkull(); skull.setType(3);
            SlotSheet.Entry head = entry("head"); skull.argentum$setBakedHead(head);
            var handle = capture(skull, TileEntitySkullRenderer.class, net.minecraft.init.Blocks.skull.getDefaultState(), new BlockPos(0, 0, 0));
            assertNotNull(handle);
            assertEquals(1, refs(head));
            var data = (BakedBlockEntitySnapshot.Skull)handle.value().data();
            assertSame(head, data.playerHead()); assertTrue(data.bakeable());
            handle.close(); handle.close();
            assertEquals(0, refs(head));
            try { handle.value(); fail("closed handle remained readable"); } catch (IllegalStateException expected) { }
        }
    }

    @Test public void queuedHeadHandoffDropsPinsAndRetainsOnlyFrozenValuesOnWorker() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            TileEntitySkull skull = new TileEntitySkull(); skull.setType(3); skull.setSkullRotation(6);
            SlotSheet.Entry head = entry("queued-head"); skull.argentum$setBakedHead(head);
            var captured = capture(skull, TileEntitySkullRenderer.class, net.minecraft.init.Blocks.skull.getDefaultState(), new BlockPos(1, 2, 3));
            var queued = captured.handoff();
            assertEquals("queue holds metadata only", 0, refs(head));
            skull.setType(1); skull.setSkullRotation(2); skull.argentum$setBakedHead(null);
            BakedBlockEntitySnapshot[] retained = new BakedBlockEntitySnapshot[1];
            Throwable[] failure = new Throwable[1];
            Thread worker = new Thread(() -> {
                try { retained[0] = queued.tryAcquire(); }
                catch (Throwable error) { failure[0] = error; }
            });
            worker.start(); worker.join(5000);
            assertFalse(worker.isAlive()); if (failure[0] != null) throw new AssertionError(failure[0]);
            assertNotNull(retained[0]); assertEquals(1, refs(head));
            var value = retained[0].value();
            assertEquals(new BakedBlockEntitySnapshot.Position(1, 2, 3), value.position());
            assertEquals(new BakedBlockEntitySnapshot.Skull(3, 6, head), value.data());
            retained[0].close(); retained[0].close(); assertEquals(0, refs(head));
        }
    }

    @Test public void queuedHeadThatEvictsBeforeExecuteFallsBackWithoutTakingPins() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            TileEntitySkull skull = new TileEntitySkull(); skull.setType(3);
            SlotSheet.Entry head = entry("queued-evicted"); skull.argentum$setBakedHead(head);
            var queued = capture(skull, TileEntitySkullRenderer.class, net.minecraft.init.Blocks.skull.getDefaultState(), new BlockPos(0, 0, 0)).handoff();
            set(head, "evicted", true);
            assertNull(queued.tryAcquire()); assertEquals(0, refs(head));
        }
    }

    @Test public void signsPreserveFallbackFlagsAndPreparedTextDoesNotFollowSourceMutation() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            FontRenderer renderer = fixture.renderer();
            TileEntitySign blank = new TileEntitySign();
            try (var handle = capture(blank, TileEntitySignRenderer.class, net.minecraft.init.Blocks.standing_sign.getDefaultState(), new BlockPos(0, 0, 0))) {
                assertEquals(new BakedBlockEntitySnapshot.Sign(false, -1, false, null), handle.value().data());
            }
            TileEntitySign sign = new TileEntitySign(); sign.signText[0] = new ChatComponentText("A");
            var region=SignTextTest.region();publishFont(renderer,region);
            SignText layout = SignText.of(sign.signText, renderer, region, null);
            assertTrue(layout.bakeable()); sign.argentum$setBakedText(layout);
            try (var handle = capture(sign, TileEntitySignRenderer.class, net.minecraft.init.Blocks.standing_sign.getDefaultState(), new BlockPos(0, 0, 0))) {
                sign.signText[0] = new ChatComponentText("changed");
                var data = (BakedBlockEntitySnapshot.Sign)handle.value().data();
                assertTrue(data.hasText()); assertTrue(data.bakeable()); assertSame(layout, data.layout());
                assertEquals(1, data.layout().colors().length);
            }
            sign.lineBeingEdited = 0;
            try (var handle = capture(sign, TileEntitySignRenderer.class, net.minecraft.init.Blocks.standing_sign.getDefaultState(), new BlockPos(0, 0, 0))) {
                assertEquals(new BakedBlockEntitySnapshot.Sign(true, 0, false, null), handle.value().data());
            }
            sign.lineBeingEdited = -1; sign.argentum$setBakedText(null);
            try (var handle = capture(sign, TileEntitySignRenderer.class, net.minecraft.init.Blocks.standing_sign.getDefaultState(), new BlockPos(0, 0, 0))) {
                assertEquals(new BakedBlockEntitySnapshot.Sign(true, -1, false, null), handle.value().data());
            }
            SignText unsupported = SignText.of(SignTextTest.lines("§kA"), renderer, SignTextTest.region(), null);
            assertFalse(unsupported.bakeable()); sign.signText[0] = new ChatComponentText("§kA"); sign.argentum$setBakedText(unsupported);
            try (var handle = capture(sign, TileEntitySignRenderer.class, net.minecraft.init.Blocks.standing_sign.getDefaultState(), new BlockPos(0, 0, 0))) {
                assertEquals(new BakedBlockEntitySnapshot.Sign(true, -1, false, null), handle.value().data());
            }
        }
    }

    @Test public void pagePinsAreUniqueAndPartialFailureRollsBackAcquiredEntries() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            byte[] sizes = new byte[65536]; sizes[0x0100] = 5; sizes[0x0200] = 5;
            fixture.resources.values.put(SignTextTest.SIZES, new SignTextTest.Resource(SignTextTest.SIZES, sizes));
            BufferedImage pageImage = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB); pageImage.setRGB(0, 0, -1);
            fixture.resources.values.put(SignTextTest.UNICODE_PAGE, new SignTextTest.Resource(SignTextTest.UNICODE_PAGE, SignTextTest.png(pageImage)));
            var sheet = SignTextTest.cachedPage(SignTextTest.region());
            FontRenderer renderer = fixture.renderer();
            var region=SignTextTest.region();publishFont(renderer,region);
            TileEntitySign sign = new TileEntitySign(); sign.signText[0] = new ChatComponentText("\u0100\u0100");
            SignText layout = SignText.of(sign.signText, renderer, region, sheet);
            assertTrue(layout.bakeable()); assertEquals(1, layout.pageCount());
            SlotSheet.Entry first = layout.pages().get(0);
            replacePages(layout, List.of(first, first));
            sign.argentum$setBakedText(layout);
            try (var handle = capture(sign, TileEntitySignRenderer.class, net.minecraft.init.Blocks.standing_sign.getDefaultState(), new BlockPos(0, 0, 0))) {
                assertEquals(1, refs(first));
                set(first, "lastUsed", System.nanoTime() - 5_000_000_000L);
                assertEquals(-1, freeSlot(sheet)); // the sole CPU slot stays pinned without any GL upload
            }
            assertEquals(0, refs(first));

            SlotSheet.Entry second = entry("reserved-page");
            replacePages(layout, new java.util.AbstractList<SlotSheet.Entry>() {
                public SlotSheet.Entry get(int index){return List.of(first,second).get(index);}
                public int size(){return 2;}
                @Override public java.util.Iterator<SlotSheet.Entry> iterator(){
                    var iterator=List.of(first,second).iterator();
                    return new java.util.Iterator<>() {
                        public boolean hasNext(){return iterator.hasNext();}
                        public SlotSheet.Entry next(){
                            var page=iterator.next();
                            try {if(page==second&&refs(first)>0)BakedBlockEntitySnapshotTest.set(second,"reserved",true);}
                            catch(Exception failure){throw new AssertionError(failure);}
                            return page;
                        }
                    };
                }
            });
            assertNull(capture(sign, TileEntitySignRenderer.class, net.minecraft.init.Blocks.standing_sign.getDefaultState(), new BlockPos(0, 0, 0)));
            assertEquals(0, refs(first)); // failed second acquire rolled the first pin back
        }
    }

    @Test public void unsupportedClassesAndWrongThreadFallBackBeforeTileAccess() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            assertNull(capture(new CustomChest(), TileEntityChestRenderer.class, net.minecraft.init.Blocks.chest.getDefaultState(), new BlockPos(0, 0, 0)));
            assertNull(capture(new TileEntityChest(), CustomChestRenderer.class, net.minecraft.init.Blocks.chest.getDefaultState(), new BlockPos(0, 0, 0)));
            Throwable[] failure = new Throwable[1];
            Thread worker = new Thread(() -> {
                try { BakedBlockEntitySnapshot.capture(Minecraft.getMinecraft(), null, null, null, null); }
                catch (Throwable throwable) { failure[0] = throwable; }
            });
            worker.start(); worker.join(5000);
            assertFalse(worker.isAlive()); assertTrue(failure[0] instanceof IllegalStateException);
        }
    }

    @Test public void missingHeadAndUnknownTileStateKeepVanillaFallback() throws Exception {
        try (SignTextTest.Fixture fixture = new SignTextTest.Fixture()) {
            TileEntitySkull skull = new TileEntitySkull(); skull.setType(3);
            try (var handle = capture(skull, TileEntitySkullRenderer.class, net.minecraft.init.Blocks.skull.getDefaultState(), new BlockPos(0, 0, 0))) {
                var data = (BakedBlockEntitySnapshot.Skull)handle.value().data();
                assertNull(data.playerHead()); assertFalse(data.bakeable());
            }
            for(String unavailable:List.of("evicted","reserved")) {
                var head=entry(unavailable);set(head,unavailable,true);skull.argentum$setBakedHead(head);
                try(var handle=capture(skull,TileEntitySkullRenderer.class,net.minecraft.init.Blocks.skull.getDefaultState(),new BlockPos(0,0,0))){
                    assertFalse(((BakedBlockEntitySnapshot.Skull)handle.value().data()).bakeable());assertEquals(0,refs(head));
                }
            }
            assertNull(capture(new TileEntityFurnace(), TileEntityChestRenderer.class, net.minecraft.init.Blocks.chest.getDefaultState(), new BlockPos(0, 0, 0)));
        }
    }

    @Test public void stalePreparedTextFontAndAtlasStateKeepFallback() throws Exception {
        try(SignTextTest.Fixture fixture=new SignTextTest.Fixture()) {
            var renderer=fixture.renderer();var region=SignTextTest.region();publishFont(renderer,region);
            TileEntitySign sign=new TileEntitySign();sign.signText[0]=new ChatComponentText("A");sign.argentum$setBakedText(SignText.of(sign.signText,renderer,region,null));
            assertSignBakeable(sign,true);
            sign.signText[0]=new ChatComponentText("changed");assertSignBakeable(sign,false);
            sign.signText[0]=new ChatComponentText("A");renderer.setUnicodeFlag(true);assertSignBakeable(sign,false);renderer.setUnicodeFlag(false);
            publishFont(renderer,SignTextTest.region());assertSignBakeable(sign,false);publishFont(renderer,region);
            renderer.argentum$getBatcher().setCharWidth('A',9);assertSignBakeable(sign,false);
        }
    }

    @Test public void exceptionAfterHeadAcquireDoesNotLeakPins() throws Exception {
        try(SignTextTest.Fixture fixture=new SignTextTest.Fixture()) {
            TileEntitySkull skull=new TileEntitySkull();skull.setType(3);SlotSheet.Entry head=entry("exception");skull.argentum$setBakedHead(head);
            BlockPos position=new BlockPos(0,0,0){@Override public int getX(){throw new IllegalArgumentException("position failure");}};
            try{capture(skull,TileEntitySkullRenderer.class,net.minecraft.init.Blocks.skull.getDefaultState(),position);fail();}catch(IllegalArgumentException expected){assertEquals("position failure",expected.getMessage());}
            assertEquals(0,refs(head));
        }
    }

    @Test public void capturedValuesCanBeReadOnAWorkerAfterSourceMutation() throws Exception {
        try(SignTextTest.Fixture fixture=new SignTextTest.Fixture()) {
            var tile=new TileEntityChest(0);tile.lidAngle=.25f;
            try(var handle=capture(tile,TileEntityChestRenderer.class,net.minecraft.init.Blocks.chest.getDefaultState(),new BlockPos(1,2,3))) {
                tile.lidAngle=1;Throwable[] failure=new Throwable[1];
                Thread worker=new Thread(()->{try{assertEquals(.25f,((BakedBlockEntitySnapshot.Chest)handle.value().data()).lid(),0);}catch(Throwable error){failure[0]=error;}});
                worker.start();worker.join(5000);assertFalse(worker.isAlive());if(failure[0]!=null)throw new AssertionError(failure[0]);
            }
        }
    }

    private static void assertSignBakeable(TileEntitySign sign,boolean expected) {
        try(var handle=capture(sign,TileEntitySignRenderer.class,net.minecraft.init.Blocks.standing_sign.getDefaultState(),new BlockPos(0,0,0))){assertEquals(expected,((BakedBlockEntitySnapshot.Sign)handle.value().data()).bakeable());}
    }
    private static void publishFont(FontRenderer renderer,BakedTextureRegion region)throws Exception {
        Minecraft mc=Minecraft.getMinecraft();mc.fontRendererObj=renderer;
        var atlas=new net.minecraft.client.renderer.texture.TextureMap("textures");
        field(atlas.getClass(),"argentum$entityTextureRegions").set(atlas,java.util.Map.of(BakedBlockEntities.fontSprite(renderer.argentum$getFontLocation()),region));
        field(Minecraft.class,"textureMapBlocks").set(mc,atlas);
    }

    private static BakedBlockEntitySnapshot capture(TileEntity tile, Class<?> renderer, IBlockState state, BlockPos pos) {
        return BakedBlockEntitySnapshot.capture(Minecraft.getMinecraft(), tile, renderer, state, pos);
    }
    private static SlotSheet.Entry entry(String name) throws Exception {
        Constructor<SlotSheet.Entry> constructor = SlotSheet.Entry.class.getDeclaredConstructor(net.minecraft.util.ResourceLocation.class, BakedTextureRegion.class, int.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(new net.minecraft.util.ResourceLocation("test", name), SignTextTest.region(), 0, 0);
    }
    private static int refs(SlotSheet.Entry entry) throws Exception { return field(SlotSheet.Entry.class, "references").getInt(entry); }
    private static void replacePages(SignText text, List<SlotSheet.Entry> pages) throws Exception {
        Unsafe unsafe = unsafe(); unsafe.putObject(text, unsafe.objectFieldOffset(field(SignText.class, "pages")), pages);
    }
    private static int freeSlot(SlotSheet sheet) throws Exception { Method method = SlotSheet.class.getDeclaredMethod("freeSlot"); method.setAccessible(true); return (Integer)method.invoke(sheet); }
    private static void set(Object target, String fieldName, Object value) throws Exception {
        Field field = field(target.getClass(), fieldName); field.setAccessible(true);
        if (field.getType() == int.class) field.setInt(target, (Integer)value);
        else if (field.getType() == long.class) field.setLong(target, (Long)value);
        else if (field.getType() == boolean.class) field.setBoolean(target, (Boolean)value);
        else field.set(target, value);
    }
    private static Field field(Class<?> owner, String name) throws Exception { Field field = owner.getDeclaredField(name); field.setAccessible(true); return field; }
    private static Unsafe unsafe() throws Exception { Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (Unsafe)field.get(null); }
    private static final class CustomChest extends TileEntityChest { }
    private static final class CustomChestRenderer extends TileEntityChestRenderer { }
}
