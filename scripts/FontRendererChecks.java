package myau.argentum.render.terrain.compile.pipeline;

import java.nio.charset.StandardCharsets;
import java.util.*;
import myau.argentum.render.entity.NameTagBatch;
import myau.argentum.render.gui.TextBatcher;
import myau.argentum.render.gui.font.Glyph;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.argentum.render.terrain.fog.ArgentumFogService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;

/** Constructed FontRenderer owners with generated packs and retained vanilla drawing. */
final class FontRendererChecks {
    private static final ResourceLocation ASCII=new ResourceLocation("textures/font/ascii.png");
    private static final ResourceLocation SGA=new ResourceLocation("textures/font/ascii_sga.png");
    private static final ResourceLocation DEFINITION=new ResourceLocation("font/default.json");
    private static FontRenderer font(Minecraft mc,TextureManager textures,ResourceLocation sheet,boolean vanilla) {
        String previous=System.getProperty("argentum.vanillaText");
        try {
            System.setProperty("argentum.vanillaText",Boolean.toString(vanilla));
            FontRenderer font=new FontRenderer(mc.gameSettings,sheet,textures,false);
            font.onResourceManagerReload(mc.getResourceManager()); return font;
        } finally {
            if(previous==null)System.clearProperty("argentum.vanillaText"); else System.setProperty("argentum.vanillaText",previous);
        }
    }
    private static void prepare() {
        LivingEntityProbe.prepareFrame();
        GlStateManager.disableDepth(); GlStateManager.disableCull(); GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ZERO);
        GlStateManager.alphaFunc(GL11.GL_GREATER,.01f);
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE1); GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0); ArgentumFogService.INSTANCE.capture();
    }
    private static byte[] pixels() {
        var data=BufferUtils.createByteBuffer(128*128*4); GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
        byte[] out=new byte[data.remaining()];data.get(out);return out;
    }
    private static byte[] frame(FontRenderer font,String text,int color,boolean shadow,boolean unicode) {
        prepare();font.setUnicodeFlag(unicode);
        int right=font.drawString(text,8,12,color,shadow);
        check(right>8,"real FontRenderer advances position");
        check(GL11.glGetError()==0,"FontRenderer frame GL error");return pixels();
    }
    private static void compare(byte[] a,byte[] b,String label) {
        int delta=0,visible=0;
        for(int i=0;i<a.length;i++)delta=Math.max(delta,Math.abs((a[i]&255)-(b[i]&255)));
        for(int i=0;i<a.length;i+=4)if((a[i]|a[i+1]|a[i+2])!=0)visible++;
        check(delta<=1&&visible>10,label+" maxRGBA="+delta+" visible="+visible);
    }
    private static void rgb(byte[] data,int x,int y,int r,int g,int b) {
        int p=(y*128+x)*4;
        check((data[p]&255)==r&&(data[p+1]&255)==g&&(data[p+2]&255)==b,"FontRenderer RGB at "+x+","+y+" got "+(data[p]&255)+","+(data[p+1]&255)+","+(data[p+2]&255));
    }
    private static List<Integer> buffers(FontRenderer font)throws Exception {
        List<Integer> ids=new ArrayList<>();
        for(Object geometry:((Map<?,?>)get(font.argentum$getBatcher(),"geometryCache")).values()) {
            var accessor=geometry.getClass().getDeclaredMethod("segments");accessor.setAccessible(true);
            for(Object segment:(Object[])accessor.invoke(geometry)) {
                Object buffer=get(segment,"buffer");if(buffer!=null)ids.add((int)get(buffer,"glBufferId"));
            }
        }
        return ids;
    }
    private static int page(FontRenderer font,char character)throws Exception {
        Glyph glyph=font.argentum$getBatcher().fonts().glyph(character,font.getUnicodeFlag());
        check(glyph.page()!=null,"real FontRenderer baked glyph page");return Minecraft.getMinecraft().getTextureManager().getTexture(glyph.page()).getGlTextureId();
    }
    @SuppressWarnings("unchecked") static void run(Minecraft mc,ArgentumWorldRenderer owner)throws Exception {
        Object oldResources=get(mc,"mcResourceManager"),oldTextures=get(mc,"renderEngine");
        var resources=new TextBatcherChecks.Resources();resources.files.remove(DEFINITION);
        resources.png(SGA,128,128,0xff00ff00);
        byte[] sizes=new byte[65536];sizes['§']=0x01;sizes[0x1234]=0x23;sizes[0x5d0]=0x07;
        for(char c:new char[]{'A','B','C','D'})sizes[c]=0x07;
        resources.files.put(new ResourceLocation("font/glyph_sizes.bin"),sizes);
        resources.png(new ResourceLocation("textures/font/unicode_page_00.png"),256,256);
        resources.png(new ResourceLocation("textures/font/unicode_page_12.png"),256,256);
        resources.png(new ResourceLocation("textures/font/unicode_page_05.png"),256,256,0xff8080ff);
        TextureManager textures=new TextureManager(resources);
        set(mc,Minecraft.class,"mcResourceManager",resources);set(mc,Minecraft.class,"renderEngine",textures);
        int mode=GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glPushMatrix();GL11.glLoadIdentity();GL11.glOrtho(0,128,128,0,-1,1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glPushMatrix();
        List<FontRenderer> fonts=new ArrayList<>();NameTagBatch names=owner.getNameTagBatch();
        try {
            FontRenderer vanilla=font(mc,textures,ASCII,true),actual=font(mc,textures,ASCII,false);
            fonts.add(vanilla);fonts.add(actual);
            for(String text:new String[]{"ABCD","§lA§oB§mC§nD","§#ff0000A§x§0§0§f§f§0§0B§rC","§lA§#12ABCD§oB§rC","#12ABCD","§#GG0000A"}) {
                for(boolean shadow:new boolean[]{false,true})for(int color:new int[]{0xff3ba5e7,0x803ba5e7}) {
                    byte[] expected=frame(vanilla,text,color,shadow,false);
                    compare(expected,frame(actual,text,color,shadow,false),"real font "+text+" shadow="+shadow+" color="+Integer.toHexString(color));
                    compare(expected,frame(actual,text,color,shadow,false),"cached real font "+text+" shadow="+shadow+" color="+Integer.toHexString(color));
                    check(vanilla.getStringWidth(text)==actual.getStringWidth(text),"real/reference string width "+text);
                }
            }
            byte[] rgb=frame(actual,"§#ff0000A§#00ff00B§#0000ffC",-1,false,false);
            rgb(rgb,11,112,255,0,0);rgb(rgb,20,112,0,255,0);rgb(rgb,29,112,0,0,255);
            compare(rgb,frame(actual,"&#ff0000A&#00ff00B&#0000ffC",-1,false,false),"normalized amp RGB");
            compare(frame(vanilla,"AB\u1234",-1,true,true),frame(actual,"AB\u1234",-1,true,true),"Unicode font and shadow");
            vanilla.setBidiFlag(true);actual.setBidiFlag(true);
            compare(frame(vanilla,"A\u05d0B",-1,false,false),frame(actual,"A\u05d0B",-1,false,false),"bidi font");
            vanilla.setBidiFlag(false);actual.setBidiFlag(false);

            FontRenderer sgaVanilla=font(mc,textures,SGA,true),sga=font(mc,textures,SGA,false);fonts.add(sgaVanilla);fonts.add(sga);
            compare(frame(sgaVanilla,"ABCD",-1,false,false),frame(sga,"ABCD",-1,false,false),"SGA selected sheet");
            frame(sga,"ABCD",-1,false,false);check(!buffers(sga).isEmpty(),"SGA draws through cached VBOs");
            rgb(frame(sga,"ABCD",-1,false,false),11,112,0,255,0);

            byte[] plain=frame(actual,"ABCD",-1,false,false);
            prepare();actual.argentum$beginBatch(null);actual.drawString("ABCD",8,12,-1,false);actual.argentum$endBatch();compare(plain,pixels(),"FontRenderer extension element batch");
            prepare();names.begin(new Matrix4f(),true);names.enter();names.setLight(240,240);
            actual.drawString("ABCD",8,12,-1,false);names.exit();check((int)get(get(names,"instancing"),"tagCount")>0,"real FontRenderer feeds actual name backend");
            names.end();compare(plain,pixels(),"FontRenderer manual name capture");

            resources.png(new ResourceLocation("test:textures/font/supplementary.png"),2,2);
            resources.files.put(DEFINITION,"{\"providers\":[{\"type\":\"bitmap\",\"file\":\"test:font/supplementary.png\",\"height\":8,\"ascent\":7,\"chars\":[\"😀\"]}]}".getBytes(StandardCharsets.UTF_8));
            actual.onResourceManagerReload(resources);check(actual.getStringWidth("😀")==9,"supplementary font width uses one codepoint");
            rgb(frame(actual,"😀",0xff123456,false,false),11,112,0x12,0x34,0x56);
            resources.files.remove(DEFINITION);actual.onResourceManagerReload(resources);
            frame(actual,"ABCD",-1,false,false);frame(actual,"ABCD",-1,false,false);
            List<Integer> ids=buffers(actual);int page=page(actual,'A');byte[] image=resources.files.put(ASCII,new byte[]{1,2,3});
            try {actual.onResourceManagerReload(resources);throw new AssertionError("bad font reload not raised");}catch(RuntimeException expected){}
            for(int id:ids)check(!GL15.glIsBuffer(id),"failed reload retires old font VBO");check(!GL11.glIsTexture(page),"failed reload retires old atlas");
            resources.files.put(ASCII,image);actual.onResourceManagerReload(resources);compare(plain,frame(actual,"ABCD",-1,false,false),"font recovers after failed reload");
            frame(actual,"ABCD",-1,false,false);ids=buffers(actual);page=page(actual,'A');
            var retire=Minecraft.class.getDeclaredMethod("retireFontRenderers",FontRenderer.class,FontRenderer.class);retire.setAccessible(true);retire.invoke(null,actual,sga);
            for(int id:ids)check(!GL15.glIsBuffer(id),"shutdown helper retires real font VBO");check(!GL11.glIsTexture(page),"shutdown helper retires real atlas");
            check(buffers(actual).isEmpty()&&buffers(sga).isEmpty(),"both font owners cleared");
            compare(plain,frame(actual,"ABCD",-1,false,false),"font reset/reuse after retirement");
            check(GL11.glGetError()==0,"FontRenderer final GL errors");
            System.out.println("FontRenderer GPU: real constructor/reload, RGB/style/shadow/alpha/Unicode/bidi vanilla equivalence, independent RGB, SGA VBOs, element/name feeding, supplementary glyphs, failed reload/recovery and two-owner retirement passed");
        } finally {
            names.discard();for(FontRenderer font:fonts)font.argentum$shutdownTextRenderer();
            for(Object texture:new HashSet<>(((Map<?,?>)get(textures,"mapTextureObjects")).values()))if(texture instanceof AbstractTexture t)t.deleteGlTexture();
            set(mc,Minecraft.class,"mcResourceManager",oldResources);set(mc,Minecraft.class,"renderEngine",oldTextures);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glPopMatrix();GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glPopMatrix();GL11.glMatrixMode(mode);LivingEntityProbe.prepareFrame();
        }
    }
}
