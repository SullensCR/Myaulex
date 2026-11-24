package myau.argentum.render.blockentity;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntitySkull;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class BlockEntityPreparationTest {
    @Test public void identicalProfileNbtRetainsCachedHeadByPropertyValue() throws Exception {
        TileEntitySkull skull=new TileEntitySkull();
        GameProfile profile=new GameProfile(UUID.randomUUID(),"cached-profile");
        profile.getProperties().put("textures",new com.mojang.authlib.properties.Property("textures","generated-value","generated-signature"));
        skull.setPlayerProfile(profile);SlotSheet.Entry cached=entry("unchanged");skull.argentum$setBakedHead(cached);
        NBTTagCompound nbt=new NBTTagCompound();skull.writeToNBT(nbt);skull.readFromNBT(nbt);
        assertSame(cached,skull.argentum$getBakedHead());
    }
    @Test public void skullTypeProfileAndNbtChangesDropCachedHead() throws Exception {
        TileEntitySkull skull = new TileEntitySkull();
        skull.argentum$setBakedHead(entry("first"));
        skull.setType(2);
        assertNull(skull.argentum$getBakedHead());

        skull.argentum$setBakedHead(entry("profile"));
        skull.setPlayerProfile(new GameProfile(UUID.randomUUID(), "preparation-test"));
        assertNull(skull.argentum$getBakedHead());
        skull.argentum$setBakedHead(entry("second"));
        NBTTagCompound update = new NBTTagCompound();
        update.setByte("SkullType", (byte) 2);
        skull.readFromNBT(update);
        assertNull(skull.argentum$getBakedHead());
    }

    @Test public void worldSlotRetirementIsMetadataOnlyAndRepeatableWithoutMinecraft() throws Exception {
        Field singleton = field(Minecraft.class, "theMinecraft");
        Object previous = singleton.get(null);
        try {
            TextureMap atlas = new TextureMap("textures");
            field(net.minecraft.client.renderer.texture.AbstractTexture.class, "glTextureId").setInt(atlas, 91);
            EntityTextureSprite sprite = new EntityTextureSprite("head-sheet");
            sprite.setIconWidth(32); sprite.setIconHeight(16); sprite.initSprite(64, 32, 0, 0, false);
            ((Map<String, TextureAtlasSprite>)field(TextureMap.class, "mapUploadedSprites").get(atlas)).put("head-sheet", sprite);
            SlotSheet sheet = SlotSheet.of(atlas, "head-sheet", 0, 16, 16, 16, key -> null);
            SlotSheet.Entry entry = entry("skin");
            ((SlotSheet.Entry[])field(SlotSheet.class, "slots").get(sheet))[0] = entry;
            ((Map<ResourceLocation, SlotSheet.Entry>)field(SlotSheet.class, "entries").get(sheet)).put(new ResourceLocation("test:skin"), entry);
            field(TextureMap.class, "argentum$playerHeads").set(atlas, sheet);

            Minecraft mc = (Minecraft)unsafe().allocateInstance(Minecraft.class);
            field(Minecraft.class, "textureMapBlocks").set(mc, atlas);
            singleton.set(null, mc);
            BakedBlockEntities.clearSlotSheets();
            BakedBlockEntities.clearSlotSheets();
            assertFalse(entry.use());
            assertEquals(91, atlas.getGlTextureId());
        } finally { singleton.set(null, previous); }
    }

    @Test public void headPreparationLeavesPendingDataAloneAndUsesReadyCacheEntries() throws Exception {
        Field singleton = field(Minecraft.class, "theMinecraft");
        Object previous = singleton.get(null);
        try {
            TextureMap atlas = new TextureMap("textures");
            field(net.minecraft.client.renderer.texture.AbstractTexture.class, "glTextureId").setInt(atlas, 91);
            EntityTextureSprite sprite = new EntityTextureSprite("head-sheet");
            sprite.setIconWidth(32); sprite.setIconHeight(16); sprite.initSprite(64, 32, 0, 0, false);
            ((Map<String, TextureAtlasSprite>)field(TextureMap.class, "mapUploadedSprites").get(atlas)).put("head-sheet", sprite);
            AtomicInteger reads = new AtomicInteger();
            SlotSheet sheet = SlotSheet.of(atlas, "head-sheet", 0, 16, 16, 16, key -> { reads.incrementAndGet(); return null; });
            field(TextureMap.class, "argentum$playerHeads").set(atlas, sheet);
            Minecraft mc = (Minecraft)unsafe().allocateInstance(Minecraft.class);
            field(Minecraft.class, "textureMapBlocks").set(mc, atlas);
            singleton.set(null, mc);
            TileEntitySkull skull = new TileEntitySkull();
            skull.setType(3);
            invokePrepareHead(atlas, skull); // no source entry means vanilla rendering remains available
            assertNull(skull.argentum$getBakedHead());

            ResourceLocation key = net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkinLegacy();
            SlotSheet.Entry ready = entry(key.getResourcePath());
            install(sheet, key, ready);
            invokePrepareHead(atlas, skull);
            invokePrepareHead(atlas, skull);
            assertSame(ready, skull.argentum$getBakedHead());
            assertEquals(1, reads.get()); // pending source read once; later cached hits do not decode again

            SlotSheet.Entry replacement = entry(key.getResourcePath());
            install(sheet, key, replacement);
            invokePrepareHead(atlas, skull);
            assertSame(replacement, skull.argentum$getBakedHead());
        } finally { singleton.set(null, previous); }
    }

    @Test public void signAndChestPreparationHelpersUseVanillaState() {
        assertFalse(BakedBlockEntities.isOpen(0, 0, 0));
        assertTrue(BakedBlockEntities.isOpen(0, 0, 1));
        assertTrue(BakedBlockEntities.isOpen(.01f, 0, 0));
        assertTrue(BakedBlockEntities.isOpen(0, .01f, 0));
        assertFalse(BakedBlockEntities.hasText(new net.minecraft.tileentity.TileEntitySign()));
        net.minecraft.tileentity.TileEntitySign sign = new net.minecraft.tileentity.TileEntitySign();
        sign.signText[2] = new net.minecraft.util.ChatComponentText("message");
        assertTrue(BakedBlockEntities.hasText(sign));
    }

    private static SlotSheet.Entry entry(String key) throws Exception {
        Constructor<SlotSheet.Entry> c = SlotSheet.Entry.class.getDeclaredConstructor(ResourceLocation.class, BakedTextureRegion.class, int.class, int.class);
        c.setAccessible(true);
        return c.newInstance(new ResourceLocation("test:" + key), new BakedTextureRegion(0, 0, 1, 1, new int[256], 16, 16), 0, 0);
    }
    private static void install(SlotSheet sheet, ResourceLocation key, SlotSheet.Entry entry) throws Exception {
        ((SlotSheet.Entry[])field(SlotSheet.class, "slots").get(sheet))[0] = entry;
        ((Map<ResourceLocation, SlotSheet.Entry>)field(SlotSheet.class, "entries").get(sheet)).put(key, entry);
    }
    private static void invokePrepareHead(TextureMap atlas, TileEntitySkull skull) throws Exception {
        var method = BakedBlockEntities.class.getDeclaredMethod("prepareHead", TextureMap.class, TileEntitySkull.class);
        method.setAccessible(true);
        method.invoke(null, atlas, skull);
    }
    private static Unsafe unsafe() throws Exception { Field f = Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); return (Unsafe)f.get(null); }
    private static Field field(Class<?> owner, String name) throws Exception { Field f = owner.getDeclaredField(name); f.setAccessible(true); return f; }
}
