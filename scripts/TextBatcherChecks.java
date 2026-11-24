package myau.argentum.render.terrain.compile.pipeline;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;
import myau.argentum.render.entity.NameTagBatch;
import myau.argentum.render.gui.TextBatcher;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.argentum.render.terrain.fog.ArgentumFogService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;

/** Real standalone TextBatcher calls; FontRenderer interception stays inactive. */
final class TextBatcherChecks {
    private static final ResourceLocation ASCII = new ResourceLocation("textures/font/ascii.png");
    private static final String TEXT = "A§cB§aC§9D";
    private static final int STYLE = TextBatcher.BOLD | TextBatcher.ITALIC | TextBatcher.UNDERLINED | TextBatcher.STRIKETHROUGH;
    private static final int[] COLORS = new int[32];
    private static final RuntimeException FAILURE = new IllegalStateException("deliberate text upload failure");
    static { Arrays.fill(COLORS,0xffffff); COLORS[12]=0xff5555; COLORS[10]=0x55ff55; COLORS[9]=0x5555ff; }
    static final class Resources extends SimpleReloadableResourceManager {
        final Map<ResourceLocation,byte[]> files = new HashMap<>();
        Resources() throws IOException {
            super(new IMetadataSerializer());
            png(ASCII,128,128);
            png(new ResourceLocation("test:textures/font/sheet.png"),1024,256);
            png(new ResourceLocation("test:textures/font/uniform.png"),1024,256,0xff55ffff);
            files.put(new ResourceLocation("font/glyph_sizes.bin"),new byte[65536]);
            files.put(new ResourceLocation("font/default.json"),
                    ("{\"providers\":[{\"type\":\"bitmap\",\"filter\":{\"uniform\":false},\"file\":\"test:font/sheet.png\",\"height\":8,\"ascent\":7,\"chars\":[\"ABCD\"]},"+
                     "{\"type\":\"bitmap\",\"filter\":{\"uniform\":true},\"file\":\"test:font/uniform.png\",\"height\":6,\"ascent\":5,\"chars\":[\"ABCD\"]}]}").getBytes(StandardCharsets.UTF_8));
        }
        void png(ResourceLocation id,int width,int height) throws IOException {
            png(id,width,height,-1);
        }
        void png(ResourceLocation id,int width,int height,int color) throws IOException {
            BufferedImage image = new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
            int[] pixels = new int[width*height]; Arrays.fill(pixels,color);
            image.setRGB(0,0,width,height,pixels,0,width);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ImageIO.write(image,"png",bytes); files.put(id,bytes.toByteArray());
        }
        @Override public IResource getResource(ResourceLocation id) throws IOException {
            byte[] bytes = files.get(id); if (bytes == null) throw new IOException("missing generated font " + id);
            return new SimpleResource("generated-font",id,new ByteArrayInputStream(bytes),null,null);
        }
        @Override public List<IResource> getAllResources(ResourceLocation id) throws IOException { return List.of(getResource(id)); }
    }
    private static final class Uploader extends WorldVertexBufferUploader {
        int calls,failAt;
        @Override public void draw(WorldRenderer buffer) {
            check(GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)==0 && GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)==0,"text CPU draw has VAO/buffer zero");
            check(!GL11.glIsEnabled(GL11.GL_NORMAL_ARRAY),"text draw disables unused normal array before driver submission");
            check(GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE)==GL13.GL_TEXTURE0,"text draw selects client texture zero");
            if (++calls==failAt) throw FAILURE;
            super.draw(buffer);
        }
    }
    private static byte[] pixels() {
        var data=BufferUtils.createByteBuffer(128*128*4); GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
        byte[] result=new byte[data.remaining()]; data.get(result); return result;
    }
    private static void prepare() {
        LivingEntityProbe.prepareFrame();
        GlStateManager.disableDepth(); GlStateManager.disableCull(); GlStateManager.disableAlpha();
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE1); GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0); GlStateManager.color(1,1,1,1);
        ArgentumFogService.INSTANCE.capture();
    }
    private static void draw(TextBatcher text,TextureManager textures,float x,float y,int style,float alpha,boolean unicode) {
        text.setColor(1,1,1,alpha);
        check(text.begin(TEXT,false,style,x,y,textures,COLORS,unicode)>20,"text reports an advance");
    }
    private static byte[] frame(TextBatcher text,TextureManager textures,boolean batching,int style,float alpha) {
        prepare(); text.setBatching(batching); draw(text,textures,4,8,style,alpha,false); return pixels();
    }
    private static void compare(byte[] expected,byte[] actual,String label) {
        int delta=0,visible=0;
        for(int i=0;i<expected.length;i++) delta=Math.max(delta,Math.abs((expected[i]&255)-(actual[i]&255)));
        for(int i=0;i<expected.length;i+=4) if((expected[i]|expected[i+1]|expected[i+2])!=0)visible++;
        check(delta<=1 && visible>100,label+" RGBA max delta="+delta+" visible="+visible);
    }
    private static void rgb(byte[] pixels,int x,int y,int red,int green,int blue) {
        int offset=(y*128+x)*4;
        check((pixels[offset]&255)==red && (pixels[offset+1]&255)==green && (pixels[offset+2]&255)==blue,"independent font RGB at "+x+","+y);
    }
    private static int[] blendState() {
        return new int[]{GL11.glIsEnabled(GL11.GL_BLEND)?1:0,GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA)};
    }
    private static List<Integer> buffers(TextBatcher text) throws Exception {
        List<Integer> ids=new ArrayList<>();
        for(Object geometry:((Map<?,?>)get(text,"geometryCache")).values()) {
            var accessor=geometry.getClass().getDeclaredMethod("segments"); accessor.setAccessible(true);
            for(Object segment:(Object[])accessor.invoke(geometry)) {
                Object buffer=get(segment,"buffer"); if(buffer!=null)ids.add((int)get(buffer,"glBufferId"));
            }
        }
        return ids;
    }
    private static void empty(TextBatcher text) throws Exception {
        check(!(boolean)get(text,"drawing") && get(text,"pendingKey")==null && get(text,"nameTags")==null,"text transient ownership released");
        check(((List<?>)get(text,"pendingSegments")).isEmpty(),"pending text segments released");
        for(Object value:((Map<?,?>)get(text,"elementBuffers")).values()) {
            WorldRenderer buffer=(WorldRenderer)value;
            check(!buffer.argentum$isBuilding() && buffer.getVertexCount()==0,"element buffers released");
        }
    }
    static void run(Minecraft mc,TextureManager textures,ArgentumWorldRenderer owner) throws Exception {
        Object oldResources=get(mc,"mcResourceManager"); Resources resources=new Resources(); set(mc,Minecraft.class,"mcResourceManager",resources);
        TextBatcher text=new TextBatcher(); Uploader uploader=new Uploader(); set(text,TextBatcher.class,"uploader",uploader);
        int oldMode=GL11.glGetInteger(GL11.GL_MATRIX_MODE),oldVao=GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),oldBuffer=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); GL11.glLoadIdentity(); GL11.glOrtho(0,64,64,0,-1,1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix();
        GL30.glBindVertexArray(0); GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);
        var host=BufferUtils.createFloatBuffer(256);
        GL11.glNormalPointer(GL11.GL_FLOAT,12,host); GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
        GL13.glClientActiveTexture(GL13.GL_TEXTURE3); GL11.glTexCoordPointer(2,GL11.GL_FLOAT,8,host); GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        NameTagBatch names=owner.getNameTagBatch();
        try {
            int[] widths=new int[256]; text.readWidths(ASCII,widths); text.setBlend(true);
            byte[] cpu=frame(text,textures,false,STYLE,1);
            uploader.calls=0;
            compare(cpu,frame(text,textures,true,STYLE,1),"first cached font");
            check(uploader.calls==2,"first geometry build submits both atlas pages"); uploader.calls=0;
            compare(cpu,frame(text,textures,true,STYLE,1),"cached VBO font");
            check(uploader.calls==0,"cached VBO draw bypasses CPU uploader");
            List<Integer> ids=buffers(text); check(ids.size()>=2,"two atlas pages get VBOs");
            compare(cpu,frame(text,textures,true,STYLE,1),"reused VBO font"); check(ids.equals(buffers(text)),"same-alpha VBO reuse");
            byte[] faded=frame(text,textures,false,STYLE,.5f);
            check(!Arrays.equals(cpu,faded),"changed alpha changes pixels");
            compare(faded,frame(text,textures,true,STYLE,.5f),"changed-alpha CPU stream");
            compare(faded,frame(text,textures,true,STYLE,.5f),"changed-alpha VBO stream");
            prepare(); text.setBatching(false); draw(text,textures,4,8,0,1,false); draw(text,textures,4,28,0,1,false); byte[] immediate=pixels();
            uploader.calls=0;
            prepare(); text.setBatching(true); text.beginElementBatch(null); text.beginElementBatch(null);
            draw(text,textures,4,8,0,1,false); draw(text,textures,4,28,0,1,false);
            text.endElementBatch(textures); text.endElementBatch(textures); compare(immediate,pixels(),"nested translated element batches"); empty(text);
            check(uploader.calls==2,"two strings share one element submission per page");

            prepare(); text.setBatching(false); draw(text,textures,4,8,0,1,false); draw(text,textures,4,28,0,1,true); byte[] modes=pixels();
            prepare(); text.setBatching(true); text.beginElementBatch(null); draw(text,textures,4,8,0,1,false); draw(text,textures,4,28,0,1,true);
            text.endElementBatch(textures); compare(modes,pixels(),"queued font survives Unicode atlas retirement");

            byte[] plain=frame(text,textures,false,0,1); text.setBatching(true);
            rgb(plain,12,108,255,255,255); rgb(plain,30,108,255,85,85); rgb(plain,48,108,85,255,85); rgb(plain,66,108,85,85,255); rgb(plain,2,2,0,0,0);
            for(int i=0;i<3;i++) {
                prepare(); names.begin(new Matrix4f(),true); names.enter(); names.setLight(240,240);
                draw(text,textures,4,8,0,1,false); names.exit();
                if(i>0)check((int)get(get(names,"instancing"),"tagCount")>0,"cached text feeds actual name instancing");
                names.end(); compare(plain,pixels(),"TextBatcher to name capture "+i); empty(text);
            }
            prepare(); text.setBatching(false); draw(text,textures,4,8,0,1,false); draw(text,textures,4,28,0,1,true); modes=pixels();
            prepare(); text.setBatching(true); names.begin(new Matrix4f(),true); names.enter(); names.setLight(240,240);
            draw(text,textures,4,8,0,1,false); draw(text,textures,4,28,0,1,true); names.exit(); names.end();
            compare(modes,pixels(),"name queue survives Unicode atlas retirement");

            byte[] reference=frame(text,textures,false,STYLE,1); frame(text,textures,true,STYLE,1); frame(text,textures,true,STYLE,1);
            prepare(); String defaultArrays=EntityCullingProbe.arrays();
            int vao=GL30.glGenVertexArrays(),vbo=GL15.glGenBuffers(); GL30.glBindVertexArray(vao); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,vbo); GL15.glBufferData(GL15.GL_ARRAY_BUFFER,1024L,GL15.GL_STATIC_DRAW);
            GL11.glVertexPointer(3,GL11.GL_FLOAT,16,4L); GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY); GL13.glClientActiveTexture(GL13.GL_TEXTURE3);
            String callerArrays=EntityCullingProbe.arrays(); GL11.glMatrixMode(GL11.GL_TEXTURE);
            int[] blendBefore=blendState();
            draw(text,textures,4,8,STYLE,1,false); compare(reference,pixels(),"VBO text with texture-matrix caller");
            check(Arrays.equals(blendBefore,blendState()),"caller blend enable and factors restored");
            check(GL11.glGetInteger(GL11.GL_MATRIX_MODE)==GL11.GL_TEXTURE && GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)==vao && GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)==vbo,"text caller bindings/mode restored");
            check(callerArrays.equals(EntityCullingProbe.arrays()),"caller complete array descriptors restored");
            GL30.glBindVertexArray(0); check(defaultArrays.equals(EntityCullingProbe.arrays()),"default descriptors restored beneath nonzero caller");
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0); GL30.glDeleteVertexArrays(vao); GL15.glDeleteBuffers(vbo); GL11.glMatrixMode(GL11.GL_MODELVIEW);

            prepare(); text.beginElementBatch(null); draw(text,textures,4,8,0,1,false); uploader.calls=0; uploader.failAt=2;
            try { text.endElementBatch(textures); throw new AssertionError("text upload failure not raised"); }
            catch(RuntimeException failure) { check(failure==FAILURE,"original text failure preserved"); }
            finally { uploader.failAt=0; }
            empty(text); check((int)get(text,"elementBatchDepth")==0 && get(text,"beforeImmediateText")==null,"failed element boundary cleared");
            compare(reference,frame(text,textures,true,STYLE,1),"font recovers after partial uploader failure");
            ids=buffers(text); List<Integer> pages=new ArrayList<>();
            for(Object glyph:List.of(text.fonts().glyph('A',false),text.fonts().glyph('D',false))) {
                var page=((myau.argentum.render.gui.font.Glyph)glyph).page(); if(page!=null)pages.add(textures.getTexture(page).getGlTextureId());
            }
            text.clearCaches(); for(int id:ids)check(!GL15.glIsBuffer(id),"font cache VBO deletion"); for(int id:pages)check(!GL11.glIsTexture(id),"font atlas deletion");
            compare(reference,frame(text,textures,true,STYLE,1),"font generation re-bakes after retirement");
            check(GL11.glGetError()==0,"TextBatcher GL errors");
            System.out.println("TextBatcher GPU: two atlas pages, independent RGB, formatted/alpha CPU-VBO equivalence, cached CPU uploads=0, two element submissions for two strings, name feeding, mode retirement, client/matrix/blend state, partial failure/recovery and deletion passed");
        } finally {
            names.discard(); text.clearCaches(); set(mc,Minecraft.class,"mcResourceManager",oldResources);
            GL30.glBindVertexArray(0); GL11.glPopClientAttrib(); GL30.glBindVertexArray(oldVao); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,oldBuffer);
            GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix(); GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix(); GL11.glMatrixMode(oldMode);
            java.lang.ref.Reference.reachabilityFence(host); LivingEntityProbe.prepareFrame();
        }
    }
}
