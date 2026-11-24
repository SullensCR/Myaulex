package myau.argentum.render.blockentity;

import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import javax.imageio.ImageIO;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.ThreadDownloadImageData;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapData;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryUtil;

/** Generated resources through real atlas loading; no game loop or installed data. */
public final class BakedAtlasProbe {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static Field field(Class<?> type,String name)throws Exception{var f=type.getDeclaredField(name);f.setAccessible(true);return f;}
    private static BufferedImage image(int w,int h,int color){var i=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);int[] p=new int[w*h];Arrays.fill(p,color);i.setRGB(0,0,w,h,p,0,w);return i;}
    static final class Resources implements IReloadableResourceManager {
        final Map<ResourceLocation,byte[]> images=new HashMap<>();boolean fail;
        void put(String path,int w,int h,int color)throws Exception{var out=new ByteArrayOutputStream();ImageIO.write(image(w,h,color),"png",out);images.put(new ResourceLocation(path),out.toByteArray());}
        public Set<String> getResourceDomains(){return Set.of("minecraft","probe");}
        public IResource getResource(ResourceLocation key)throws IOException {
            if(fail)throw new AssertionError("injected atlas resource failure");
            byte[] data=images.get(key);if(data==null)throw new FileNotFoundException(key.toString());
            return new IResource(){public ResourceLocation getResourceLocation(){return key;}public InputStream getInputStream(){return new ByteArrayInputStream(data);}
                public boolean hasMetadata(){return false;}public <T extends IMetadataSection>T getMetadata(String ignored){return null;}public String getResourcePackName(){return "generated";}};
        }
        public List<IResource> getAllResources(ResourceLocation key)throws IOException{return List.of(getResource(key));}
        public void reloadResources(List<IResourcePack> packs){}public void registerReloadListener(IResourceManagerReloadListener listener){}
    }
    private static final class MapWorld extends WorldClient {
        MapData map;
        MapWorld(){super(null,null,0,null,null);}
        @Override public WorldSavedData loadItemData(Class<? extends WorldSavedData> type,String name){return map.mapName.equals(name)?map:null;}
    }
    private static void texels(TextureMap atlas,int x,int y,int width,int height,int color,int levels){
        texels(atlas,x,y,width,height,color,levels,width,height);
    }
    private static void texels(TextureMap atlas,int x,int y,int width,int height,int color,int levels,int contentWidth,int contentHeight){
        int old=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas.getGlTextureId());
        try {for(int level=0;level<=levels;level++){
            int aw=GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,level,GL11.GL_TEXTURE_WIDTH),ah=GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,level,GL11.GL_TEXTURE_HEIGHT);
            var read=MemoryUtil.memAllocInt(aw*ah);
            try {GL11.glGetTexImage(GL11.GL_TEXTURE_2D,level,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,read);
                for(int row=0;row<(height>>level);row++)for(int col=0;col<(width>>level);col++)check(read.get(((y>>level)+row)*aw+(x>>level)+col)==(row<(contentHeight>>level)&&col<(contentWidth>>level)?color:0),"atlas mip texel "+level);
            }finally{MemoryUtil.memFree(read);}
        }}finally{GL11.glBindTexture(GL11.GL_TEXTURE_2D,old);}
    }
    private static void slotTexels(TextureMap atlas,SlotSheet.Entry entry,int physicalHeight,int color,int levels){
        BakedTextureRegion r=entry.region();
        int old=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas.getGlTextureId());
        int aw=GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_WIDTH),ah=GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_HEIGHT);GL11.glBindTexture(GL11.GL_TEXTURE_2D,old);
        texels(atlas,Math.round(r.u()*aw),Math.round(r.v()*ah),r.texelWidth(),physicalHeight,color,levels,r.texelWidth()==256?16:r.texelWidth(),r.texelWidth()==256?16:physicalHeight);
    }
    @SuppressWarnings("unchecked")public static void main(String[] args)throws Exception{
        Minecraft previous=Minecraft.getMinecraft();boolean config=field(myau.config.Config.class,"blockEntityBaking").getBoolean(null);
        try(var context=new GlfwProbeContext(128,96)){
            var uf=field(sun.misc.Unsafe.class,"theUnsafe");var unsafe=(sun.misc.Unsafe)uf.get(null);
            Minecraft mc=(Minecraft)unsafe.allocateInstance(Minecraft.class);mc.gameSettings=new GameSettings();field(Minecraft.class,"theMinecraft").set(null,mc);
            Resources resources=new Resources();field(Minecraft.class,"mcResourceManager").set(mc,resources);
            TextureManager textures=new TextureManager(resources);field(Minecraft.class,"renderEngine").set(mc,textures);
            FontRenderer font=(FontRenderer)unsafe.allocateInstance(FontRenderer.class);field(FontRenderer.class,"locationFontTexture").set(font,new ResourceLocation("textures/font/ascii.png"));mc.fontRendererObj=font;
            Map<String,TextureAtlasSprite> names=new HashMap<>();BakedBlockEntities.registerSprites(names);
            int ordinal=1;Map<String,Integer> colors=new HashMap<>();
            for(String name:names.keySet()) {
                int color=name.contains("font/")?-1:0xff000000|(ordinal++*0x10101);colors.put(name,color);
                if(!name.equals(BakedBlockEntities.WITHER_SKULL))resources.put(new ResourceLocation(name).getResourceDomain()+":textures/"+new ResourceLocation(name).getResourcePath()+".png",name.contains("double")?128:64,name.contains("sign")?32:64,color);
            }
            resources.put("textures/font/unicode_page_00.png",16,16,0xff2468ac);
            resources.put("textures/font/unicode_page_01.png",256,256,-1);byte[] sizes=new byte[65536];sizes[0x0100]=5;
            resources.images.put(new ResourceLocation("font/glyph_sizes.bin"),sizes);
            mc.fontRendererObj=new FontRenderer(mc.gameSettings,new ResourceLocation("textures/font/ascii.png"),textures,false);mc.fontRendererObj.onResourceManagerReload(resources);
            TextureMap atlas=new TextureMap("textures");atlas.setMipmapLevels(4);
            try {
                field(myau.config.Config.class,"blockEntityBaking").setBoolean(null,true);
                atlas.loadSprites(resources,map->{});check(atlas.argentum$getEntityTextureRegions().size()==names.size()-1,"successful static regions only");
                check(!atlas.argentum$getEntityTextureRegions().containsKey(BakedBlockEntities.WITHER_SKULL),"missing static source falls back");
                SignTextChecks.run(mc,atlas);
                Map<String,TextureAtlasSprite> uploaded=(Map<String,TextureAtlasSprite>)field(TextureMap.class,"mapUploadedSprites").get(atlas);
                List<TextureAtlasSprite> sprites=new ArrayList<>(uploaded.values());
                for(TextureAtlasSprite a:sprites) {
                    if(a instanceof EntityTextureSprite)check(!field(TextureAtlasSprite.class,"rotated").getBoolean(a),"stitched entity sprite upright");
                    for(TextureAtlasSprite b:sprites)if(a!=b)check(a.getOriginX()+a.getIconWidth()<=b.getOriginX()||b.getOriginX()+b.getIconWidth()<=a.getOriginX()||a.getOriginY()+a.getIconHeight()<=b.getOriginY()||b.getOriginY()+b.getIconHeight()<=a.getOriginY(),"actual atlas rectangles do not overlap");
                }
                for(String name:colors.keySet())if(!name.equals(BakedBlockEntities.WITHER_SKULL)) {
                    TextureAtlasSprite sprite=atlas.getAtlasSprite(name);texels(atlas,sprite.getOriginX(),sprite.getOriginY(),sprite.getIconWidth(),sprite.getIconHeight(),colors.get(name),4);
                }
                SlotSheet heads=atlas.argentum$getPlayerHeads(),pages=atlas.argentum$getFontPages(),maps=atlas.argentum$getMaps();
                check(heads!=null&&pages!=null&&maps!=null,"three reserved sheets published");
                ThreadDownloadImageData head=new ThreadDownloadImageData(null,null,null,null);head.setBufferedImage(image(64,64,0xff123456));ResourceLocation skin=new ResourceLocation("probe:skin");
                ((Map<ResourceLocation,ITextureObject>)field(TextureManager.class,"mapTextureObjects").get(textures)).put(skin,head);
                SlotSheet.Entry he=heads.upload(skin);check(he!=null&&he.region().texelHeight()==64,"logical skin height preserved");slotTexels(atlas,he,16,0xff123456,4);
                SlotSheet.Entry page=pages.upload(new ResourceLocation("textures/font/unicode_page_00.png"));check(page!=null,"font page source decoded");slotTexels(atlas,page,256,0xff2468ac,4);
                MapWorld world=(MapWorld)unsafe.allocateInstance(MapWorld.class);world.map=new MapData("map_7");Arrays.fill(world.map.colors,(byte)4);mc.theWorld=world;
                SlotSheet.Entry map=maps.upload(new ResourceLocation("argentum:map_7"));check(map!=null,"world map source decoded");slotTexels(atlas,map,128,net.minecraft.block.material.MapColor.mapColorArray[1].getMapColor(0),4);
                int atlasId=atlas.getGlTextureId();atlas.loadSprites(resources,m->{});
                check(!he.use()&&!page.use()&&!map.use(),"reload retires populated slot entries");check(atlas.argentum$getPlayerHeads()!=heads,"reload replaces sheet owner");
                field(myau.config.Config.class,"blockEntityBaking").setBoolean(null,false);heads=atlas.argentum$getPlayerHeads();he=heads.upload(skin);atlas.loadSprites(resources,m->{});
                check(!he.use()&&atlas.argentum$getEntityTextureRegions().isEmpty()&&atlas.argentum$getPlayerHeads()==null,"disabled reload clears all baking handles");
                check(atlas.getAtlasSprite(BakedBlockEntities.CHEST)==atlas.getMissingSprite(),"disabled reload removes optional sprites");
                TextureMap other=new TextureMap("other");other.setMipmapLevels(0);try{other.loadSprites(resources,m->{});check(other.argentum$getPlayerHeads()==null&&other.argentum$getEntityTextureRegions().isEmpty(),"non-block atlas unaffected");}finally{other.deleteGlTexture();}
                field(myau.config.Config.class,"blockEntityBaking").setBoolean(null,true);atlas.loadSprites(resources,m->{});heads=atlas.argentum$getPlayerHeads();he=heads.upload(skin);
                try{atlas.loadSprites(resources,m->{throw new IllegalStateException("injected register failure");});throw new AssertionError("failure expected");}catch(IllegalStateException expected){check(expected.getMessage().equals("injected register failure"),"original registration error preserved");}
                check(!he.use()&&atlas.argentum$getPlayerHeads()==null&&atlas.argentum$getEntityTextureRegions().isEmpty(),"failed reload retires old handles");
                atlas.loadSprites(resources,m->{});he=atlas.argentum$getPlayerHeads().upload(skin);resources.fail=true;
                try{atlas.loadSprites(resources,m->{});throw new AssertionError("resource failure expected");}catch(AssertionError expected){check(expected.getMessage().equals("injected atlas resource failure"),"original resource error preserved");}finally{resources.fail=false;}
                check(!he.use()&&atlas.argentum$getPlayerHeads()==null&&atlas.argentum$getEntityTextureRegions().isEmpty(),"resource-load failure retires old handles");
                atlas.loadSprites(resources,m->{});he=atlas.argentum$getPlayerHeads().upload(skin);atlasId=atlas.getGlTextureId();atlas.deleteGlTexture();
                check(!he.use()&&atlas.argentum$getPlayerHeads()==null&&!GL11.glIsTexture(atlasId),"atlas deletion evicts borrowed entries and deletes owned texture");
                check(GL11.glGetError()==0,"final atlas GL error");
                System.out.println("Baked atlas GPU: real registration/load/stitch, upright non-overlap, exact static and reserved mip texels, head/font/world-map sources, missing fallback, reload/disabled/failure/delete retirement passed");
            }finally{mc.fontRendererObj.argentum$shutdownTextRenderer();textures.deleteTexture(new ResourceLocation("textures/font/ascii.png"));atlas.deleteGlTexture();TextureUtil.missingTexture.deleteGlTexture();}
        }finally{field(myau.config.Config.class,"blockEntityBaking").setBoolean(null,config);field(Minecraft.class,"theMinecraft").set(null,previous);}
    }
}
