package myau.argentum.render.blockentity;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.Arrays;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.settings.GameSettings;
import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevel;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

/** Valid reserved-sheet factory and actual mip upload/readback with generated images. */
public final class EntityTextureSpriteProbe {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void set(Object target,Class<?> type,String name,Object value)throws Exception {
        Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(target,value);
    }
    private static BufferedImage image(int width,int height,int color){
        var result=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);int[] pixels=new int[width*height];Arrays.fill(pixels,color);
        result.setRGB(0,0,width,height,pixels,0,width);return result;
    }
    private static void upload(EntityTextureSprite sprite,int levels)throws Exception {
        int id=GL11.glGenTextures();
        try {
            TextureUtil.allocateTextureImpl(id,levels,sprite.getIconWidth(),sprite.getIconHeight());
            int[][] pixels=sprite.getFrameTextureData(0);
            TextureUtil.uploadTextureMipmap(pixels,sprite.getIconWidth(),sprite.getIconHeight(),0,0,false,false);
            for(int level=0;level<=levels;level++) {
                int width=sprite.getIconWidth()>>level,height=sprite.getIconHeight()>>level;
                check(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,level,GL11.GL_TEXTURE_WIDTH)==width,"GPU mip width "+level);
                check(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,level,GL11.GL_TEXTURE_HEIGHT)==height,"GPU mip height "+level);
                var read=BufferUtils.createIntBuffer(width*height);
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D,level,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,read);
                int[] actual=new int[width*height];read.get(actual);check(Arrays.equals(pixels[level],actual),"exact mip ARGB upload/readback "+level);
            }
            check(GL11.glGetError()==0,"sprite mip GL error");
        } finally {GlStateManager.deleteTexture(id);check(!GL11.glIsTexture(id),"owned probe texture deleted");}
    }
    public static void main(String[] args)throws Exception {
        Minecraft previous=Minecraft.getMinecraft();
        try(var gl=new GlfwProbeContext(32,32)) {
            var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);var unsafe=(sun.misc.Unsafe)field.get(null);
            Minecraft mc=(Minecraft)unsafe.allocateInstance(Minecraft.class);mc.gameSettings=new GameSettings();set(null,Minecraft.class,"theMinecraft",mc);
            check(unsafe.shouldBeInitialized(TextureUtil.class),"factory reaches cold TextureUtil initialization");
            EntityTextureSprite blank=EntityTextureSprite.blank("entity/reserved",32,64,4);
            check(!unsafe.shouldBeInitialized(TextureUtil.class),"factory executed vanilla mip path");
            check(blank.getFrameCount()==1&&!blank.hasAnimationMetadata(),"reserved sheet is one static frame");
            check(blank.embeddium$getTransparencyLevel()==SpriteTransparencyLevel.TRANSPARENT,"blank transparency metadata");
            int[][] levels=blank.getFrameTextureData(0);check(levels.length==5,"requested mip chain length");
            for(int i=0;i<levels.length;i++) {
                check(levels[i].length==(32>>i)*(64>>i),"rectangular blank mip length "+i);
                for(int pixel:levels[i])check(pixel==0,"blank mip remains zero ARGB "+i);
            }
            int host=GL11.glGenTextures(),pbo=GL15.glGenBuffers();
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE3);GlStateManager.bindTexture(host);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER,pbo);GL15.glBufferData(GL21.GL_PIXEL_UNPACK_BUFFER,128L,GL15.GL_STATIC_DRAW);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT,8);
            try {
                EntityTextureSprite zero=EntityTextureSprite.blank("entity/zero_mip",16,32,0);
                check(zero.getFrameTextureData(0).length==1,"zero-mip factory");
                check(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)==GL13.GL_TEXTURE3&&GlStateManager.getActiveTextureUnit()==GL13.GL_TEXTURE3&&GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)==host&&GlStateManager.getBoundTexture(GL13.GL_TEXTURE3)==host,"warm factory does not change texture state");
                check(GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING)==pbo&&GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT)==8,"warm factory does not change unpack state");
            } finally {GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER,0);GL15.glDeleteBuffers(pbo);GlStateManager.deleteTexture(host);GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT,4);}
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);upload(blank,4);
            EntityTextureSprite populated=new EntityTextureSprite("entity/populated");
            populated.loadSprite(new BufferedImage[]{image(32,64,0xffff0000),image(16,32,0xff00ff00),null,null,null},null);
            populated.generateMipmaps(4);levels=populated.getFrameTextureData(0);
            for(int pixel:levels[0])check(pixel==0xffff0000,"base source preserved");
            for(int i=1;i<levels.length;i++)for(int pixel:levels[i])check(pixel==0xff00ff00,"supplied/generated mip color "+i);
            check(populated.embeddium$getTransparencyLevel()==SpriteTransparencyLevel.OPAQUE,"populated mip metadata");upload(populated,4);
            populated.loadSprite(new BufferedImage[]{image(64,32,0x804080c0),null,null,null,null},null);populated.generateMipmaps(4);upload(populated,4);
            check(populated.embeddium$getTransparencyLevel()==SpriteTransparencyLevel.TRANSLUCENT,"reuse refreshes transparency");
            TextureUtil.missingTexture.deleteGlTexture();check(GL11.glGetError()==0,"final sprite GL state");
            System.out.println("EntityTextureSprite GPU: cold factory, rectangular blank/zero-mip chains, warm caller state, supplied/generated mip colors, exact all-level ARGB upload/readback, reuse/transparency and owned texture deletion passed");
        } finally {set(null,Minecraft.class,"theMinecraft",previous);}
    }
}
