import myau.argentum.api.render.instancing.TextureArrayManager;
import myau.argentum.render.terrain.TerrainGlScope;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

/** Generated resources and real array copies; no Minecraft loop or installed data. */
public final class TextureArrayProbe {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static Object field(Object object, String name) throws Exception {
        var f=object.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(object);
    }
    static void set(Object object, Class<?> type, String name, Object value) throws Exception {
        var f=type.getDeclaredField(name); f.setAccessible(true); f.set(object,value);
    }
    static IResourceManager resources() throws Exception {
        var image=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<2;y++)for(int x=0;x<2;x++)image.setRGB(x,y,0xff3366cc);
        var output=new ByteArrayOutputStream(); ImageIO.write(image,"png",output);
        byte[] png=output.toByteArray();
        return new IResourceManager() {
            public Set<String> getResourceDomains(){return Set.of("probe");}
            public List<IResource> getAllResources(ResourceLocation location){return List.of(getResource(location));}
            public IResource getResource(ResourceLocation location){return new IResource(){
                public ResourceLocation getResourceLocation(){return location;}
                public InputStream getInputStream(){return new ByteArrayInputStream(png);}
                public boolean hasMetadata(){return false;}
                public <T extends IMetadataSection> T getMetadata(String section){return null;}
                public String getResourcePackName(){return "generated-probe";}
            };}
        };
    }
    static final class ColorTexture extends AbstractTexture {
        final int width,height,filter; int rgba;
        ColorTexture(int width,int height,int rgba,int filter){this.width=width;this.height=height;this.rgba=rgba;this.filter=filter;}
        public void loadTexture(IResourceManager resources){
            GlStateManager.bindTexture(getGlTextureId());
            var pixels=BufferUtils.createByteBuffer(width*height*4);
            for(int i=0;i<width*height;i++)pixels.put((byte)(rgba>>>24)).put((byte)(rgba>>>16)).put((byte)(rgba>>>8)).put((byte)rgba);
            pixels.flip();
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,width,height,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
        }
    }
    record State(int active,int cached,int cache0,int cache1,int tex0,int tex1,int array,int draw,int read) {}
    static State state(){
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);int a=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);int b=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);int c=GL11.glGetInteger(GL30.GL_TEXTURE_BINDING_2D_ARRAY);
        GL13.glActiveTexture(active);
        return new State(active,GlStateManager.getActiveTextureUnit(),GlStateManager.getBoundTexture(GL13.GL_TEXTURE0),
            GlStateManager.getBoundTexture(GL13.GL_TEXTURE1),a,b,c,GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING),GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING));
    }
    static void pixel(TextureArrayManager.Selection selection,int rgba){
        check(selection!=null,"missing selection");
        int old=selection.pool().bind();
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            int width=GL11.glGetTexLevelParameteri(GL30.GL_TEXTURE_2D_ARRAY,0,GL11.GL_TEXTURE_WIDTH);
            int height=GL11.glGetTexLevelParameteri(GL30.GL_TEXTURE_2D_ARRAY,0,GL11.GL_TEXTURE_HEIGHT);
            int depth=GL11.glGetTexLevelParameteri(GL30.GL_TEXTURE_2D_ARRAY,0,GL12.GL_TEXTURE_DEPTH);
            var pixels=BufferUtils.createByteBuffer(width*height*depth*4);
            GL11.glGetTexImage(GL30.GL_TEXTURE_2D_ARRAY,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
            int start=selection.layer()*width*height*4;
            for(int p:new int[]{start,start+(width*height-1)*4}){
                int value=(pixels.get(p)&255)<<24|(pixels.get(p+1)&255)<<16|(pixels.get(p+2)&255)<<8|(pixels.get(p+3)&255);
                check(value==rgba,"array layer pixels: expected "+Integer.toHexString(rgba)+" got "+Integer.toHexString(value));
            }
        } finally {selection.pool().restore(old);}
    }
    static int[] textures(TextureArrayManager manager) throws Exception {
        var ids=new ArrayList<Integer>();ids.add((int)field(manager,"fallbackTexture"));
        for(Object pool:((Map<?,?>)field(manager,"pools")).values())ids.add((int)field(pool,"texture"));
        return ids.stream().mapToInt(Integer::intValue).toArray();
    }
    public static void main(String[] args) throws Exception {
        boolean checkFbo=!List.of(args).contains("--cache-only");
        for(int cycle=0;cycle<2;cycle++)run(cycle,checkFbo);
    }
    static void run(int cycle,boolean checkFbo) throws Exception {
        var manager=new TextureArrayManager();
        try(var context=new GlfwProbeContext(32,32)){
            var unsafeField=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");unsafeField.setAccessible(true);
            var unsafe=(sun.misc.Unsafe)unsafeField.get(null);
            var mc=(Minecraft)unsafe.allocateInstance(Minecraft.class);
            set(null,Minecraft.class,"theMinecraft",mc);
            mc.gameSettings=new net.minecraft.client.settings.GameSettings();
            var resources=resources();var registry=new TextureManager(resources);set(mc,Minecraft.class,"renderEngine",registry);
            var owned=new ArrayList<ColorTexture>();
            var red=new ColorTexture(2,2,0xff0000ff,GL11.GL_NEAREST);
            var green=new ColorTexture(2,2,0x00ff00ff,GL11.GL_NEAREST);
            var redId=new ResourceLocation("probe:red");var greenId=new ResourceLocation("probe:green");
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
            registry.loadTexture(redId,red);owned.add(red);registry.loadTexture(greenId,green);owned.add(green);
            int sentinel0=GL11.glGenTextures(),sentinel1=GL11.glGenTextures();
            GlStateManager.bindTexture(sentinel0);GlStateManager.setActiveTexture(GL13.GL_TEXTURE1);GlStateManager.bindTexture(sentinel1);
            int read=GL30.glGenFramebuffers();GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);
            State before=state();
            try {
                try(var scope=new TerrainGlScope()){
                    check(manager.initialize(),"texture arrays unsupported on this context");
                    var first=manager.select(redId,1);var second=manager.select(greenId,1);
                    check(first.pool()==second.pool()&&first.layer()!=second.layer(),"distinct layers in same pool");
                    pixel(first,0xff0000ff);pixel(second,0x00ff00ff);
                    check(manager.select(redId,1)==first,"same-generation selection cache");
                    if(checkFbo)check(GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING)==before.read(),"read framebuffer restoration");
                    manager.select(new ResourceLocation("probe:lazy.png"),1);
                    check(GlStateManager.getActiveTextureUnit()==before.cached()&&GlStateManager.getBoundTexture(GL13.GL_TEXTURE0)==before.cache0()
                        &&GlStateManager.getBoundTexture(GL13.GL_TEXTURE1)==before.cache1(),"missing-resource Minecraft cache restoration");
                }
                check(before.equals(state()),"caller texture/FBO state restoration: "+before+" != "+state());
                GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
                int temporary=GL11.glGenTextures();GlStateManager.bindTexture(temporary);GlStateManager.deleteTexture(temporary);
                check(GlStateManager.getBoundTexture(GL13.GL_TEXTURE0)==-1,"invalidated texture cache fixture");
                GlStateManager.setActiveTexture(GL13.GL_TEXTURE1);
                try(var scope=new TerrainGlScope()){manager.select(new ResourceLocation("probe:unknown.png"),1);}
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)==GlStateManager.getBoundTexture(GL13.GL_TEXTURE0),"invalidated cache becomes coherent");
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                check(GlStateManager.getActiveTextureUnit()==GL13.GL_TEXTURE1,"invalidated-cache active unit");
                int generation=red.argentum$getGeneration();
                red.deleteGlTexture();check(red.argentum$getGeneration()==generation+1,"allocated deletion generation");
                GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);red.rgba=0x0000ffff;red.loadTexture(resources);
                try(var scope=new TerrainGlScope()){
                    pixel(manager.select(redId,2),0x0000ffff);
                    var filtered=new ColorTexture(3,2,0xffff00ff,GL11.GL_LINEAR);owned.add(filtered);
                    registry.loadTexture(new ResourceLocation("probe:other"),filtered);
                    var different=manager.select(new ResourceLocation("probe:other"),2);pixel(different,0xffff00ff);
                    check(different.pool()!=manager.select(redId,2).pool(),"different dimensions/filter pool");
                    var mip=new ColorTexture(2,2,0xffffffff,GL11.GL_NEAREST_MIPMAP_NEAREST);owned.add(mip);
                    registry.loadTexture(new ResourceLocation("probe:mip"),mip);check(manager.select(new ResourceLocation("probe:mip"),2)==null,"mipmap fallback");
                    TextureArrayManager.Selection a=null,b=null;
                    for(int i=0;i<3;i++){
                        var texture=new ColorTexture(1024,1024,0x112233ff+i*0x11000000,GL11.GL_NEAREST);owned.add(texture);
                        var id=new ResourceLocation("probe:large"+i);registry.loadTexture(id,texture);
                        var selection=manager.select(id,4);
                        if(i==0)a=selection;else if(i==1)b=selection;else check(selection==null,"same-frame full-pool fallback");
                    }
                    check(a!=null&&b!=null&&a.pool()==b.pool(),"natural two-layer pool");
                    pixel(a,0x112233ff);pixel(b,0x222233ff);
                    pixel(manager.select(new ResourceLocation("probe:large2"),5),0x332233ff);
                    pixel(b,0x222233ff);
                    int[] ids=textures(manager);int fbo=(int)field(manager,"framebuffer");
                    manager.delete();manager.delete();
                    for(int id:ids)check(!GL11.glIsTexture(id),"array texture deletion");
                    check(!GL30.glIsFramebuffer(fbo),"copy framebuffer deletion");
                    check(manager.initialize(),"reinitialization");pixel(manager.select(greenId,6),0x00ff00ff);manager.delete();
                }
                check(GL11.glGetError()==GL11.GL_NO_ERROR,"GL error");
                System.out.println("cycle "+cycle+": layer pixels, generation, eviction, missing-resource cache, split FBO and cleanup passed");
            } finally {
                manager.delete();for(var texture:owned)texture.deleteGlTexture();
                for(String name:List.of("lazy.png","unknown.png")){
                    var lazy=registry.getTexture(new ResourceLocation("probe:"+name));if(lazy instanceof AbstractTexture texture)texture.deleteGlTexture();
                }
                GL11.glDeleteTextures(sentinel0);GL11.glDeleteTextures(sentinel1);GL30.glDeleteFramebuffers(read);
            }
        }
    }
}
