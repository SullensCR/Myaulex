package myau.argentum.render.blockentity;

import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.junit.Test;
import static org.junit.Assert.*;

public class StitcherPackingTest {
    private static TextureAtlasSprite sprite(String name,int width,int height,boolean entity) {
        TextureAtlasSprite sprite=entity?new EntityTextureSprite(name):new PlainSprite(name);
        sprite.setIconWidth(width);sprite.setIconHeight(height);return sprite;
    }
    private static class PlainSprite extends TextureAtlasSprite { PlainSprite(String name){super(name);} }

    @Test public void mixedRectanglesStayUprightAndEverySpriteIsPlaced() throws Exception {
        for(boolean powerOfTwo:new boolean[]{false,true}) {
            List<TextureAtlasSprite> input=List.of(sprite("tall",64,128,true),sprite("medium",192,64,true),
                    sprite("wide",512,16,true),sprite("ordinary",32,32,false));
            Stitcher stitcher=new Stitcher(2048,2048,powerOfTwo,0,0);
            for(TextureAtlasSprite sprite:input)stitcher.addSprite(sprite);
            stitcher.doStitch();List<TextureAtlasSprite> output=stitcher.getStichSlots();
            assertEquals(input.size(),output.size());assertTrue(output.containsAll(input));
            Field rotated=TextureAtlasSprite.class.getDeclaredField("rotated");rotated.setAccessible(true);
            for(TextureAtlasSprite a:output) {
                if(a instanceof EntityTextureSprite)assertFalse(rotated.getBoolean(a));
                assertTrue(a.getOriginX()+a.getIconWidth()<=stitcher.getCurrentWidth());
                assertTrue(a.getOriginY()+a.getIconHeight()<=stitcher.getCurrentHeight());
                for(TextureAtlasSprite b:output)if(a!=b)assertTrue(a.getOriginX()+a.getIconWidth()<=b.getOriginX()
                        ||b.getOriginX()+b.getIconWidth()<=a.getOriginX()||a.getOriginY()+a.getIconHeight()<=b.getOriginY()
                        ||b.getOriginY()+b.getIconHeight()<=a.getOriginY());
            }
        }
    }

    @Test public void holderCannotRotateEntityRectanglesButRetainsOrdinaryRotation() {
        Stitcher.Holder tall=new Stitcher.Holder(sprite("tall",16,64,true),0);
        assertFalse(tall.isRotated());tall.rotate();assertFalse(tall.isRotated());
        Stitcher.Holder ordinary=new Stitcher.Holder(sprite("normal",16,64,false),0);
        assertTrue(ordinary.isRotated());ordinary.rotate();assertFalse(ordinary.isRotated());
        Stitcher.Holder square=new Stitcher.Holder(sprite("square",32,32,true),0);
        square.rotate();assertTrue(square.isRotated());
    }
}
