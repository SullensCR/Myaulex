package myau.argentum.render.blockentity;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

/** Borrowed atlas cache and real mip uploads; no registration or live baking. */
public final class SlotSheetProbe {
    private static final int[] UNPACK={GL11.GL_UNPACK_ALIGNMENT,GL11.GL_UNPACK_ROW_LENGTH,GL11.GL_UNPACK_SKIP_ROWS,GL11.GL_UNPACK_SKIP_PIXELS,GL11.GL_UNPACK_SWAP_BYTES,GL11.GL_UNPACK_LSB_FIRST};
    private static final int[] VALUES={8,7,2,1,1,1};
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static Field field(Class<?> type,String name)throws Exception{var f=type.getDeclaredField(name);f.setAccessible(true);return f;}
    private static int host(int unit){int id=GL11.glGenTextures();GlStateManager.setActiveTexture(unit);GlStateManager.bindTexture(id);return id;}
    private static void state(int zero,int two,int three,int pbo,boolean regression)throws Exception{
        check(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)==GL13.GL_TEXTURE3&&GlStateManager.getActiveTextureUnit()==GL13.GL_TEXTURE2,"independent actual/cached active unit");
        for(int[] value:new int[][]{{GL13.GL_TEXTURE0,zero},{GL13.GL_TEXTURE2,two},{GL13.GL_TEXTURE3,three}}){
            GL13.glActiveTexture(value[0]);check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)==value[1]&&GlStateManager.getBoundTexture(value[0])==value[1],"cold/warm caller bindings on "+value[0]);
        }
        GL13.glActiveTexture(GL13.GL_TEXTURE3);check(GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING)==pbo,"unpack PBO restored");
        for(int i=0;i<UNPACK.length;i++)check(GL11.glGetInteger(UNPACK[i])==(regression?(i==0?4:0):VALUES[i]),"unpack field restored "+i);
        check(GL11.glGetError()==0,"slot upload GL error");
    }
    private static void pixels(int atlas,int slot,int expected){
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);GL13.glActiveTexture(GL13.GL_TEXTURE0);int bound=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas);
            for(int level=0;level<=2;level++){
                int width=128>>level;var data=BufferUtils.createIntBuffer(width*width);GL11.glGetTexImage(GL11.GL_TEXTURE_2D,level,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,data);
                int x=(16+(slot%2)*16)>>level,y=(16+(slot/2)*16)>>level,size=16>>level;
                for(int row=0;row<size;row++)for(int col=0;col<size;col++)check(data.get((y+row)*width+x+col)==expected,"slot "+slot+" mip "+level+" exact pixels");
                check(data.get(0)==0xff102030&&data.get(width*width-1)==0xff102030,"outside slot canaries preserved");
            }
        } finally {GL11.glBindTexture(GL11.GL_TEXTURE_2D,bound);GL13.glActiveTexture(active);}
    }
    private static void age(SlotSheet.Entry entry,long seconds)throws Exception{field(SlotSheet.Entry.class,"lastUsed").setLong(entry,System.nanoTime()-seconds*1_000_000_000L);}
    @SuppressWarnings("unchecked")public static void main(String[] args)throws Exception{
        Minecraft previous=Minecraft.getMinecraft();boolean regression=Boolean.getBoolean("probe.preFix");
        try(var context=new GlfwProbeContext(32,32)){
            var unsafeField=field(sun.misc.Unsafe.class,"theUnsafe");var unsafe=(sun.misc.Unsafe)unsafeField.get(null);
            Minecraft mc=(Minecraft)unsafe.allocateInstance(Minecraft.class);mc.gameSettings=new GameSettings();field(Minecraft.class,"theMinecraft").set(null,mc);
            TextureMap atlas=new TextureMap("textures");int id=GL11.glGenTextures();field(AbstractTexture.class,"glTextureId").setInt(atlas,id);GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);GlStateManager.bindTexture(id);
            for(int level=0;level<=2;level++){int width=128>>level;var data=BufferUtils.createIntBuffer(width*width);while(data.hasRemaining())data.put(0xff102030);data.flip();GL11.glTexImage2D(GL11.GL_TEXTURE_2D,level,GL11.GL_RGBA8,width,width,0,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,data);}
            EntityTextureSprite sprite=new EntityTextureSprite("probe:slots");sprite.setIconWidth(32);sprite.setIconHeight(32);sprite.initSprite(128,128,16,16,false);
            ((Map<String,TextureAtlasSprite>)field(TextureMap.class,"mapUploadedSprites").get(atlas)).put("probe:slots",sprite);
            Map<ResourceLocation,int[]> data=new HashMap<>();AtomicInteger reads=new AtomicInteger();
            ResourceLocation a=new ResourceLocation("probe:a"),b=new ResourceLocation("probe:b"),c=new ResourceLocation("probe:c"),d=new ResourceLocation("probe:d"),e=new ResourceLocation("probe:e"),bad=new ResourceLocation("probe:bad");
            int index=0;for(ResourceLocation key:List.of(a,b,c,d,e)){int[] pixels=new int[256];Arrays.fill(pixels,new int[]{0xffff0000,0xff00ff00,0xff0000ff,-1,0xff00ffff}[index++]);data.put(key,pixels);}
            data.put(bad,new int[7]);SlotSheet sheet=SlotSheet.of(atlas,"probe:slots",2,16,16,16,key->{reads.incrementAndGet();return data.get(key);});
            int zero=host(GL13.GL_TEXTURE0),two=host(GL13.GL_TEXTURE2),three=host(GL13.GL_TEXTURE3),pbo=regression?0:GL15.glGenBuffers();
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE2);GL13.glActiveTexture(GL13.GL_TEXTURE3);
            if(!regression){GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER,pbo);GL15.glBufferData(GL21.GL_PIXEL_UNPACK_BUFFER,256L,GL15.GL_STATIC_DRAW);}
            for(int i=0;i<UNPACK.length;i++)GL11.glPixelStorei(UNPACK[i],regression?(i==0?4:0):VALUES[i]);
            Object[] cache=(Object[])field(GlStateManager.class,"textureState").get(null);field(cache[0].getClass(),"textureName").setInt(cache[0],-1);
            try {
                check(unsafe.shouldBeInitialized(TextureUtil.class),"upload reaches cold mip utility");
                SlotSheet.Entry first=sheet.upload(a);check(first!=null,"first upload published");state(zero,two,three,pbo,regression);pixels(id,0,0xffff0000);
                check(sheet.upload(a)==first&&reads.get()==1,"cache hit avoids decode/upload");check(first.region().texels()==data.get(a),"source array ownership preserved");
                check(first.region().u()==.125f&&first.region().v()==.125f&&first.region().width()==.125f,"region maps physical slot");
                SlotSheet.Entry second=sheet.upload(b),third=sheet.upload(c),fourth=sheet.upload(d);pixels(id,1,0xff00ff00);pixels(id,2,0xff0000ff);pixels(id,3,-1);
                check(sheet.upload(e)==null&&reads.get()==4,"fresh full sheet does not decode or evict");
                check(first.acquire(),"pin first slot");age(first,10);age(second,6);age(third,4);age(fourth,3);
                SlotSheet.Entry replacement=sheet.upload(e);check(replacement!=null&&!second.use()&&first.use(),"oldest unpinned entry evicted");pixels(id,1,0xff00ffff);pixels(id,0,0xffff0000);
                first.release();age(first,20);check(sheet.upload(bad)==null&&first.use(),"malformed pixels roll back reservation");
                data.put(e,new int[256]);Arrays.fill(data.get(e),0xffff00ff);sheet.refresh(e);check(sheet.entry(e)==replacement,"refresh preserves identity");pixels(id,1,0xffff00ff);state(zero,two,three,pbo,regression);
                sheet.clear();check(!first.use()&&!replacement.acquire()&&sheet.entry(e)==null,"clear invalidates old entries");check(GL11.glIsTexture(id),"borrowed atlas survives clear");pixels(id,1,0xffff00ff);
                check(sheet.upload(a)!=null,"cache reusable after clear");pixels(id,0,0xffff0000);state(zero,two,three,pbo,regression);
                System.out.println("SlotSheet GPU: cold mip/PBO and caller restoration, exact atlas/mip offsets/canaries, decode cache, pinned oldest eviction, validation rollback, refresh, clear/reuse and borrowed atlas lifetime passed");
            } finally {
                sheet.clear();GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER,0);if(pbo!=0)GL15.glDeleteBuffers(pbo);
                for(int texture:new int[]{zero,two,three})GlStateManager.deleteTexture(texture);
                atlas.deleteGlTexture();TextureUtil.missingTexture.deleteGlTexture();
            }
        } finally {field(Minecraft.class,"theMinecraft").set(null,previous);}
    }
}
