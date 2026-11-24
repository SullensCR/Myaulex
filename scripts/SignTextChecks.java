package myau.argentum.render.blockentity;

import java.nio.ByteBuffer;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiUtilRenderComponents;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryUtil;

/** Layout acceptance against the active native font drawing path, not a sign-render hook. */
final class SignTextChecks {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static IChatComponent[] lines(String... text){IChatComponent[] out=new IChatComponent[4];for(int i=0;i<text.length;i++)out[i]=new ChatComponentText(text[i]);return out;}
    private static void reset(){
        GL11.glViewport(0,0,128,96);GlStateManager.matrixMode(GL11.GL_PROJECTION);GlStateManager.loadIdentity();GL11.glOrtho(0,128,96,0,-1,1);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();GlStateManager.translate(64,48,0);
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);GlStateManager.enableTexture2D();GlStateManager.disableLighting();GlStateManager.disableDepth();GlStateManager.disableCull();
        GlStateManager.enableAlpha();GlStateManager.alphaFunc(GL11.GL_GREATER,.1f);GlStateManager.enableBlend();GlStateManager.blendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.color(1,1,1,1);GL11.glClearColor(1,1,1,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
    }
    private static byte[] read(){ByteBuffer pixels=MemoryUtil.memAlloc(128*96*4);try{GL11.glReadPixels(0,0,128,96,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);byte[] out=new byte[pixels.remaining()];pixels.get(out);return out;}finally{MemoryUtil.memFree(pixels);}}
    private static void compare(FontRenderer font,TextureMap atlas,IChatComponent[] text)throws Exception {
        BakedTextureRegion region=atlas.argentum$getEntityTextureRegions().get(BakedBlockEntities.fontSprite());
        SignText layout=SignText.of(text,font,region,atlas.argentum$getFontPages());check(layout.bakeable(),"fixture layout accepted");
        reset();for(int row=0;row<4;row++)if(text[row]!=null){var wrapped=GuiUtilRenderComponents.splitText(text[row],90,font,false,true);String line=wrapped.isEmpty()?"":wrapped.getFirst().getFormattedText();font.drawString(line,-font.getStringWidth(line)/2,row*10-20,0);}
        byte[] expected=read();reset();GlStateManager.bindTexture(atlas.getGlTextureId());float[] v=layout.vertices();int[] colors=layout.colors();
        GL11.glBegin(GL11.GL_QUADS);
        try {for(int glyph=0;glyph<colors.length;glyph++){
            BakedTextureRegion texture=layout.texture(glyph);int color=colors[glyph];GL11.glColor4ub((byte)(color>>16),(byte)(color>>8),(byte)color,(byte)255);
            for(int corner=0;corner<4;corner++){int i=glyph*16+corner*4;GL11.glTexCoord2f(texture.u()+v[i+2]*texture.width(),texture.v()+v[i+3]*texture.height());GL11.glVertex2f(v[i],v[i+1]);}
        }}finally{GL11.glEnd();GlStateManager.resetColor();}
        byte[] actual=read();int changed=0,max=0,ink=0;for(int i=0;i<actual.length;i++){int delta=Math.abs((actual[i]&255)-(expected[i]&255));if(delta>1)changed++;max=Math.max(max,delta);if((i&3)!=3&&(actual[i]&255)<240)ink++;}
        check(changed==0,"native/layout RGBA mismatch: "+changed+", max "+max);check(ink>0,"nonempty sign pixels");
        check(layout.current(text,font,region),"uploaded layout current");
    }
    static void run(Minecraft mc,TextureMap atlas)throws Exception {
        FontRenderer font=mc.fontRendererObj;
        compare(font,atlas,lines("A","AB","  A","A\nB"));
        compare(font,atlas,lines("§cA§rA","§lAB","§oAB","§l§oA"));
        compare(font,atlas,lines("§l\u0100\u0100"));
        font.setUnicodeFlag(true);compare(font,atlas,lines("§l\u0100\u0100"));font.setUnicodeFlag(false);
        BakedTextureRegion region=atlas.argentum$getEntityTextureRegions().get(BakedBlockEntities.fontSprite());
        IChatComponent[] text=lines("\u0100");SignText cached=SignText.of(text,font,region,atlas.argentum$getFontPages());check(cached.pageCount()==1,"actual Unicode page retained once");
        atlas.argentum$getFontPages().clear();check(!cached.current(text,font,region),"real uploaded page clear invalidates layout");
        check(SignText.of(text,font,region,atlas.argentum$getFontPages()).bakeable(),"page reupload recovers layout");
        for(String rgb:Arrays.asList("§#12AB34A","§x§1§2§A§B§3§4A","&#12AB34A"))check(!SignText.of(lines(rgb),font,region,null).bakeable(),"RGB keeps fallback");
        check(GL11.glGetError()==0,"sign layout GL error");
        GlStateManager.color(1,1,1,1);
        System.out.println("SignText GPU: native/font versus atlas-layout pixels, multiline/odd widths, colors/reset/bold/italic, Unicode pages in both modes, uploaded page reuse/clear/reupload and RGB fallback passed");
    }
}
