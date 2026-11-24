package myau.argentum.render.blockentity;

import net.minecraft.block.material.MapColor;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashMap;
import static org.junit.Assert.*;

public class BakedBlockEntitiesTest {
    private static class MapWorld extends net.minecraft.client.multiplayer.WorldClient {
        net.minecraft.world.storage.MapData map;
        String requested;
        MapWorld(){super(null,null,0,null,null);}
        @Override public net.minecraft.world.WorldSavedData loadItemData(Class<? extends net.minecraft.world.WorldSavedData> type,String key){
            assertEquals(net.minecraft.world.storage.MapData.class,type);requested=key;return map;
        }
    }
    @Test public void worldMapLookupPreservesSavedDataKeys() throws Exception {
        java.lang.reflect.Field field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        MapWorld world=(MapWorld)((sun.misc.Unsafe)field.get(null)).allocateInstance(MapWorld.class);
        world.map=new net.minecraft.world.storage.MapData("map_-1");world.map.colors[0]=4;
        assertEquals(MapColor.mapColorArray[1].getMapColor(0),BakedBlockEntities.mapPixels(world,"map_-1")[0]);
        assertEquals("map_-1",world.requested);
        world.map=null;assertNull(BakedBlockEntities.mapPixels(world,"missing"));
        assertNull(BakedBlockEntities.mapPixels(null,"map_0"));
    }
    @Test public void fontLocationsAndSpriteNamesMatchAtlasPaths() {
        assertEquals("minecraft:font/ascii", BakedBlockEntities.fontSprite(new ResourceLocation("minecraft", "textures/font/ascii.png")));
        assertEquals("custom:font/main", BakedBlockEntities.fontSprite(new ResourceLocation("custom", "textures/font/main.png")));
        assertNull(BakedBlockEntities.fontSprite(new ResourceLocation("custom", "font/main.png")));
        assertNull(BakedBlockEntities.fontSprite(new ResourceLocation("custom", "textures/font/main.jpg")));
        HashMap<String, net.minecraft.client.renderer.texture.TextureAtlasSprite> sprites = new HashMap<>();
        BakedBlockEntities.registerSprites(sprites, BakedBlockEntities.fontSprite(new ResourceLocation("minecraft", "textures/font/ascii.png")));
        assertTrue(sprites.get("entity/chest/normal") instanceof EntityTextureSprite);
        assertTrue(sprites.get("entity/banner_base") instanceof EntityTextureSprite);
        assertTrue(sprites.get("minecraft:font/ascii") instanceof EntityTextureSprite);
        assertFalse(sprites.containsKey("argentum:entity/player_heads"));
        assertEquals("argentum:entity/player_heads", BakedBlockEntities.PLAYER_HEADS);
    }

    @Test public void headAndFontPixelsCopyTopLeftAndRejectUnsupportedSizes() throws Exception {
        BufferedImage head = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        head.setRGB(1, 2, 0x7f123456);
        int[] pixels = BakedBlockEntities.headPixels(head);
        assertEquals(64 * 16, pixels.length);
        assertEquals(0x7f123456, pixels[1 + 2 * 64]);
        assertNull(BakedBlockEntities.headPixels(new BufferedImage(63, 64, BufferedImage.TYPE_INT_ARGB)));
        assertNull(BakedBlockEntities.headPixels(null));

        BufferedImage page = new BufferedImage(2, 3, BufferedImage.TYPE_INT_ARGB);
        page.setRGB(1, 2, 0x80123456);
        int[] pagePixels = BakedBlockEntities.fontPagePixels(page);
        assertEquals(256 * 256, pagePixels.length);
        assertEquals(0x80123456, pagePixels[1 + 2 * 256]);
        try { BakedBlockEntities.fontPagePixels(new BufferedImage(257, 1, BufferedImage.TYPE_INT_ARGB)); fail(); }
        catch (IOException expected) { }
    }

    @Test public void mapColorsUseVanillaPaletteAndRejectUnsupportedBuffers() {
        byte[] colors = new byte[128 * 128];
        colors[0] = 4;
        colors[1] = 5;
        int[] pixels = BakedBlockEntities.mapPixels(colors);
        assertEquals(MapColor.mapColorArray[1].getMapColor(0), pixels[0]);
        assertEquals(MapColor.mapColorArray[1].getMapColor(1), pixels[1]);
        assertNull(BakedBlockEntities.mapPixels(new byte[1]));
        assertNull(BakedBlockEntities.mapPixels(null));
    }
}
