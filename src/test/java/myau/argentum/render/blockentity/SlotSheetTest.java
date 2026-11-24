package myau.argentum.render.blockentity;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class SlotSheetTest {
    @Test
    public void factoryAcceptsOnlyRegisteredEntitySheets() throws Exception {
        TextureMap atlas = atlas();
        assertNull(SlotSheet.of(atlas, "missing", 0, 16, 16, 16, key -> null));
        register(atlas, "other", new PlainSprite("other"));
        assertNull(SlotSheet.of(atlas, "other", 0, 16, 16, 16, key -> null));

        register(atlas, "sheet", sprite("sheet", 32, 16, 0, 0, 128, 64));
        SlotSheet sheet = SlotSheet.of(atlas, "sheet", 1, 16, 16, 16, key -> null);
        assertNotNull(sheet);
    }

    @Test
    public void invalidSlotGeometryIsRejected() throws Exception {
        TextureMap atlas = atlas();
        register(atlas, "sheet", sprite("sheet", 32, 16, 0, 0, 128, 64));
        assertFactoryFails(atlas, 0, 16, 16, 32);
        assertFactoryFails(atlas, 0, 16, 8, 32);
        assertFactoryFails(atlas, 0, 0, 16, 32);
        assertFactoryFails(atlas, 2, 16, 16, 32);
        assertFactoryFails(atlas, 0, 16, 16, 0);

        EntityTextureSprite bad = sprite("bad", 32, 16, 0, 0, 128, 64);
        field(TextureAtlasSprite.class, "maxU").setFloat(bad, Float.POSITIVE_INFINITY);
        register(atlas, "bad", bad);
        try {
            SlotSheet.of(atlas, "bad", 0, 16, 16, 16, key -> null);
            fail("Non-finite atlas geometry was accepted");
        } catch (IllegalArgumentException expected) {
            // Invalid geometry is rejected by construction.
        }
    }

    @Test
    public void sourceFailuresAreSuppressedUntilClearAndNullResultsRetry() throws Exception {
        TextureMap atlas = atlas();
        register(atlas, "sheet", sprite("sheet", 32, 16, 0, 0, 128, 64));
        ResourceLocation failedKey = new ResourceLocation("test", "failed");
        AtomicInteger failures = new AtomicInteger();
        SlotSheet sheet = SlotSheet.of(atlas, "sheet", 0, 16, 16, 16, key -> {
            failures.incrementAndGet();
            throw new IOException("missing");
        });
        assertNull(sheet.upload(failedKey));
        assertNull(sheet.upload(failedKey));
        assertEquals(1, failures.get());
        sheet.clear();
        assertNull(sheet.upload(failedKey));
        assertEquals(2, failures.get());

        AtomicInteger nulls = new AtomicInteger();
        SlotSheet nullSheet = SlotSheet.of(atlas, "sheet", 0, 16, 16, 16, key -> {
            nulls.incrementAndGet();
            return null;
        });
        assertNull(nullSheet.upload(failedKey));
        assertNull(nullSheet.upload(failedKey));
        assertEquals(2, nulls.get());
    }

    @Test
    public void entryLifetimePinsSlotsAndClearEvictsWithoutUnderflow() throws Exception {
        TextureMap atlas = atlas();
        register(atlas, "sheet", sprite("sheet", 32, 16, 0, 0, 128, 64));
        SlotSheet sheet = SlotSheet.of(atlas, "sheet", 0, 16, 16, 16, key -> null);
        ResourceLocation key = new ResourceLocation("test", "entry");
        SlotSheet.Entry entry = entry(key);
        install(sheet, 0, entry);

        assertSame(entry, sheet.entry(key));
        assertTrue(entry.use());
        assertTrue(entry.acquire());
        assertTrue(entry.acquire());
        entry.release();
        entry.release();
        entry.release(); // unmatched releases are harmless
        assertTrue(entry.acquire());
        assertEquals(1, field(SlotSheet.Entry.class, "references").getInt(entry));
        sheet.clear();
        assertFalse(entry.use());
        assertFalse(entry.acquire());
        entry.release();
        assertNull(sheet.entry(key));
    }

    @Test
    public void idleEvictionChoosesOldestUnpinnedSlot() throws Exception {
        TextureMap atlas = atlas();
        register(atlas, "sheet", sprite("sheet", 48, 16, 0, 0, 128, 64));
        SlotSheet sheet = SlotSheet.of(atlas, "sheet", 0, 16, 16, 16, key -> null);
        SlotSheet.Entry pinned = entry(new ResourceLocation("test", "pinned"));
        SlotSheet.Entry newer = entry(new ResourceLocation("test", "newer"));
        SlotSheet.Entry older = entry(new ResourceLocation("test", "older"));
        install(sheet, 0, pinned);
        install(sheet, 1, newer);
        install(sheet, 2, older);
        field(SlotSheet.Entry.class, "references").setInt(pinned, 1);
        long now = System.nanoTime();
        field(SlotSheet.Entry.class, "lastUsed").setLong(pinned, now - 5_000_000_000L);
        field(SlotSheet.Entry.class, "lastUsed").setLong(newer, now - 4_000_000_000L);
        field(SlotSheet.Entry.class, "lastUsed").setLong(older, now - 6_000_000_000L);

        Method freeSlot = SlotSheet.class.getDeclaredMethod("freeSlot");
        freeSlot.setAccessible(true);
        assertEquals(2, freeSlot.invoke(sheet));
    }

    @Test
    public void malformedPixelsDoNotEvictAnOldEntry() throws Exception {
        TextureMap atlas = atlas();
        register(atlas, "sheet", sprite("sheet", 16, 16, 0, 0, 128, 64));
        AtomicInteger calls = new AtomicInteger();
        SlotSheet sheet = SlotSheet.of(atlas, "sheet", 0, 16, 16, 16, key -> {
            calls.incrementAndGet();
            return new int[15 * 16];
        });
        ResourceLocation oldKey = new ResourceLocation("test", "old");
        ResourceLocation newKey = new ResourceLocation("test", "new");
        SlotSheet.Entry old = entry(oldKey);
        install(sheet, 0, old);
        field(SlotSheet.Entry.class, "lastUsed").setLong(old, System.nanoTime() - 4_000_000_000L);

        assertNull(sheet.upload(newKey));

        assertEquals(1, calls.get());
        assertSame(old, sheet.entry(oldKey));
        assertTrue(old.use());
        assertNull(sheet.entry(newKey));
    }

    @Test public void reservedEntriesAreUnavailableToReadersUntilCommitOrRollback() throws Exception {
        TextureMap atlas=atlas();register(atlas,"sheet",sprite("sheet",64,64,0,0,128,128));
        SlotSheet sheet=SlotSheet.of(atlas,"sheet",0,64,16,64,key->null);
        ResourceLocation key=new ResourceLocation("test:reserved");SlotSheet.Entry entry=entry(key);install(sheet,0,entry);
        field(SlotSheet.Entry.class,"reserved").setBoolean(entry,true);
        assertFalse(entry.use());assertFalse(entry.acquire());assertNull(sheet.entry(key));
        field(SlotSheet.Entry.class,"reserved").setBoolean(entry,false);
        assertTrue(entry.use());assertSame(entry,sheet.entry(key));
    }

    private static void assertFactoryFails(TextureMap atlas, int mip, int width, int height, int textureHeight) {
        try {
            SlotSheet.of(atlas, "sheet", mip, width, height, textureHeight, key -> null);
            fail("Invalid slot geometry was accepted");
        } catch (IllegalArgumentException expected) {
            // Validation precedes source access and GL work.
        }
    }

    private static TextureMap atlas() throws Exception {
        TextureMap atlas = new TextureMap("textures");
        field(net.minecraft.client.renderer.texture.AbstractTexture.class, "glTextureId").setInt(atlas, 91);
        return atlas;
    }

    private static EntityTextureSprite sprite(String name, int width, int height, int x, int y,
                                              int atlasWidth, int atlasHeight) {
        EntityTextureSprite sprite = new EntityTextureSprite(name);
        sprite.setIconWidth(width);
        sprite.setIconHeight(height);
        sprite.initSprite(atlasWidth, atlasHeight, x, y, false);
        return sprite;
    }

    private static final class PlainSprite extends TextureAtlasSprite {
        private PlainSprite(String name) { super(name); }
    }

    @SuppressWarnings("unchecked")
    private static void register(TextureMap atlas, String name, TextureAtlasSprite sprite) throws Exception {
        Map<String, TextureAtlasSprite> uploaded = (Map<String, TextureAtlasSprite>)
                field(TextureMap.class, "mapUploadedSprites").get(atlas);
        uploaded.put(name, sprite);
    }

    private static SlotSheet.Entry entry(ResourceLocation key) throws Exception {
        Constructor<SlotSheet.Entry> constructor = SlotSheet.Entry.class.getDeclaredConstructor(
                ResourceLocation.class, BakedTextureRegion.class, int.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(key, new BakedTextureRegion(0, 0, 1, 1, new int[256], 16, 16), 0, 0);
    }

    @SuppressWarnings("unchecked")
    private static void install(SlotSheet sheet, int slot, SlotSheet.Entry entry) throws Exception {
        EntryAccess.slots(sheet)[slot] = entry;
        ((Map<ResourceLocation, SlotSheet.Entry>)field(SlotSheet.class, "entries").get(sheet)).put(entryKey(entry), entry);
    }

    private static ResourceLocation entryKey(SlotSheet.Entry entry) throws Exception {
        return (ResourceLocation)field(SlotSheet.Entry.class, "key").get(entry);
    }

    private static final class EntryAccess {
        static SlotSheet.Entry[] slots(SlotSheet sheet) throws Exception {
            return (SlotSheet.Entry[])field(SlotSheet.class, "slots").get(sheet);
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
