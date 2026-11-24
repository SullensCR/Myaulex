package myau.argentum.render.blockentity;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.nio.*;
import java.util.*;
import javax.imageio.ImageIO;
import myau.platform.GlfwProbeContext;
import myau.argentum.render.terrain.RenderPassConfigurationBuilder;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.model.ModelBanner;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.*;
import net.minecraft.util.*;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFacing;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.impl.CompactChunkVertex;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryUtil;

/** Real native tile drawing versus compact-buffer geometry with generated patterned resources. */
public final class TileGeometryProbe {
    private static int cases;
    private static Field field(Class<?> type,String name)throws Exception {for(;type!=null;type=type.getSuperclass())try{var f=type.getDeclaredField(name);f.setAccessible(true);return f;}catch(NoSuchFieldException ignored){}throw new NoSuchFieldException(name);}
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static BufferedImage pattern(int width,int height){var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<height;y++)for(int x=0;x<width;x++)image.setRGB(x,y,((x/8+y/8)&1)==0?0xffe8a070:0xff70b8e0);return image;}
    private static void png(BakedAtlasProbe.Resources resources,String name,BufferedImage image)throws Exception{var bytes=new ByteArrayOutputStream();ImageIO.write(image,"png",bytes);resources.images.put(new ResourceLocation(name),bytes.toByteArray());}
    private static void reset(boolean nativeLighting){
        GL11.glViewport(0,0,192,192);GlStateManager.matrixMode(GL11.GL_PROJECTION);GlStateManager.loadIdentity();GL11.glOrtho(-1.4,1.4,-1.4,1.4,.1,10);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();GlStateManager.translate(0,0,-4);GlStateManager.rotate(25,1,0,0);GlStateManager.rotate(-35,0,1,0);GlStateManager.translate(-8.5,-8.5,-8.5);
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE1);GlStateManager.disableTexture2D();GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();GlStateManager.disableCull();GlStateManager.disableFog();GlStateManager.enableDepth();GlStateManager.depthMask(true);GlStateManager.depthFunc(GL11.GL_LEQUAL);GlStateManager.enableAlpha();GlStateManager.alphaFunc(GL11.GL_GREATER,.1f);GlStateManager.color(1,1,1,1);
        GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);GL11.glClearColor(0,0,0,0);GL11.glClearDepth(1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        if(nativeLighting)RenderHelper.enableStandardItemLighting();else RenderHelper.disableStandardItemLighting();
    }
    private static byte[] read(){var pixels=MemoryUtil.memAlloc(192*192*4);try{GL11.glReadPixels(0,0,192,192,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);byte[] out=new byte[pixels.remaining()];pixels.get(out);return out;}finally{MemoryUtil.memFree(pixels);}}
    private static float coordinate(ByteBuffer b,int at,int axis){int high=Short.toUnsignedInt(b.getShort(at+axis*2)),low=(Short.toUnsignedInt(b.getShort(at+6))>>(axis*5))&31;return CompactChunkVertex.decodePosition((high<<5)|low);}
    private static void draw(BlockEntityBakerTest.Fixture fixture,TextureMap atlas){
        var buffers=fixture.buffers.getLast();var decal=buffers.getRenderPassConfiguration().getMaterialForRenderType(RenderPassConfigurationBuilder.DECAL).pass;
        GlStateManager.bindTexture(atlas.getGlTextureId());
        for(var pass:buffers.getBuilderPasses()){
            if(pass==decal){GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);GL11.glPolygonOffset(-1,-1);}
            ByteBuffer bytes=buffers.get(pass).getVertexBuffer(ModelQuadFacing.UNASSIGNED).slice().duplicate().order(ByteOrder.nativeOrder());
            GL11.glBegin(GL11.GL_QUADS);
            try{for(int at=0;at<bytes.remaining();at+=24){GL11.glColor4ub(bytes.get(at+8),bytes.get(at+9),bytes.get(at+10),bytes.get(at+11));GL11.glTexCoord2f(Short.toUnsignedInt(bytes.getShort(at+12))/32768f,Short.toUnsignedInt(bytes.getShort(at+14))/32768f);GL11.glVertex3f(coordinate(bytes,at,0),coordinate(bytes,at,1),coordinate(bytes,at,2));}}
            finally{GL11.glEnd();GlStateManager.resetColor();GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);}
        }
    }
    private static void compare(String label,byte[] nativePixels,byte[] baked){
        int silhouette=0,union=0,interior=0,bad=0,max=0;
        for(int i=0;i<baked.length;i+=4){boolean a=(nativePixels[i+3]&255)>128,b=(baked[i+3]&255)>128;if(a||b)union++;if(a!=b)silhouette++;if(a&&b){interior++;int difference=0;for(int c=0;c<3;c++)difference=Math.max(difference,Math.abs((nativePixels[i+c]&255)-(baked[i+c]&255)));if(difference>2)bad++;max=Math.max(max,difference);}}
        check(union>30,label+" has visible geometry");check(silhouette<=Math.max(4,union/100),label+" silhouette "+silhouette+"/"+union);
        check(bad<=Math.max(4,interior/100),label+" color differences "+bad+"/"+interior+" max "+max);
        System.out.println(label+": pixels="+union+", silhouette="+silhouette+", color="+bad+", max="+max);cases++;
    }
    @SuppressWarnings("unchecked") private static void runCase(BlockEntityBakerTest.Fixture fixture,Minecraft mc,TextureMap atlas,TextureManager textures,TileEntity tile,IBlockState state,String label,boolean christmas,int pair)throws Exception {
        var chunk=fixture.world.getChunkFromChunkCoords(0,0);BlockPos pos=new BlockPos(8,8,8),other=pair==1?pos.east():pos.south();
        for(BlockPos clear:List.of(pos,pos.east(),pos.south())){chunk.removeTileEntity(clear);fixture.set(clear.getX(),clear.getY(),clear.getZ(),Blocks.air.getDefaultState());}
        fixture.set(8,8,8,state);chunk.addTileEntity(pos,tile);
        TileEntityChest neighbor=null;if(pair!=0){neighbor=new TileEntityChest(((net.minecraft.block.BlockChest)state.getBlock()).chestType);fixture.set(other.getX(),8,other.getZ(),state);chunk.addTileEntity(other,neighbor);}
        fixture.reprepare();mc.theWorld=fixture.world;
        TileEntityRendererDispatcher dispatcher=TileEntityRendererDispatcher.instance;dispatcher.cacheActiveRenderInfo(fixture.world,textures,mc.fontRendererObj,new EntityArmorStand(fixture.world),0);
        TileEntitySpecialRenderer renderer=dispatcher.getSpecialRenderer(tile);check(renderer!=null,"native renderer");
        Boolean oldChristmas=null;Object previousDesign=null;Map<String,Object> designs=null;String designKey=null;ModelBanner bannerModel=null;
        if(renderer instanceof TileEntityChestRenderer){oldChristmas=field(renderer.getClass(),"isChristmas").getBoolean(renderer);field(renderer.getClass(),"isChristmas").setBoolean(renderer,christmas);}
        if(tile instanceof TileEntityBanner banner){
            bannerModel=(ModelBanner)field(renderer.getClass(),"bannerModel").get(renderer);bannerModel.bannerSlate.showModel=false;
            designs=(Map<String,Object>)field(TileEntityBannerRenderer.class,"DESIGNS").get(null);designKey=banner.getPatternResourceLocation();
            var type=Class.forName(TileEntityBannerRenderer.class.getName()+"$TimedBannerTexture");var constructor=type.getDeclaredConstructor();constructor.setAccessible(true);Object design=constructor.newInstance();field(type,"bannerTexture").set(design,new ResourceLocation("probe:banner"));previousDesign=designs.put(designKey,design);
        }
        BakedBlockEntities.prepare(List.of(tile));
        try(var snapshot=BakedBlockEntitySnapshot.capture(mc,tile,renderer.getClass(),state,pos)){
            check(snapshot!=null,"snapshot ready for "+label);
            try(var adjacent=neighbor==null?null:BakedBlockEntitySnapshot.capture(mc,neighbor,TileEntityChestRenderer.class,state,other)){
                Map<BakedBlockEntitySnapshot.Position,BakedBlockEntitySnapshot.Value> neighbors=adjacent==null?Map.of():Map.of(adjacent.value().position(),adjacent.value());
                var result=fixture.bake(snapshot,christmas,neighbors,atlas.argentum$getEntityTextureRegions());
                check(result.baked()==!(tile instanceof TileEntityBanner),"native suppression result "+label);
                reset(true);renderer.renderTileEntityAt(tile,8,8,8,0,-1);byte[] expected=read();reset(false);draw(fixture,atlas);byte[] actual=read();compare(label,expected,actual);check(GL11.glGetError()==0,"geometry GL error "+label);
            }
        }finally{fixture.closeBuffers();if(oldChristmas!=null)field(renderer.getClass(),"isChristmas").setBoolean(renderer,oldChristmas);if(bannerModel!=null)bannerModel.bannerSlate.showModel=true;if(designs!=null){if(previousDesign==null)designs.remove(designKey);else designs.put(designKey,previousDesign);}}
    }
    @SuppressWarnings("unchecked") public static void main(String[] args)throws Exception {
        Bootstrap.register();Minecraft previous=Minecraft.getMinecraft();
        try(var context=new GlfwProbeContext(192,192)){
            var unsafe=(sun.misc.Unsafe)field(sun.misc.Unsafe.class,"theUnsafe").get(null);var mc=(Minecraft)unsafe.allocateInstance(Minecraft.class);field(Minecraft.class,"theMinecraft").set(null,mc);mc.gameSettings=new GameSettings();field(Minecraft.class,"mcThread").set(mc,Thread.currentThread());
            var resources=new BakedAtlasProbe.Resources();field(Minecraft.class,"mcResourceManager").set(mc,resources);var textures=new TextureManager(resources);field(Minecraft.class,"renderEngine").set(mc,textures);
            Map<String,TextureAtlasSprite> names=new HashMap<>();BakedBlockEntities.registerSprites(names,"minecraft:font/ascii");
            for(String name:names.keySet()){ResourceLocation id=new ResourceLocation(name);int width=name.contains("double")?128:64,height=name.contains("sign")?32:64;if(name.contains("font/")){resources.put("textures/font/ascii.png",128,128,-1);}else png(resources,id.getResourceDomain()+":textures/"+id.getResourcePath()+".png",pattern(width,height));}
            resources.images.put(new ResourceLocation("font/glyph_sizes.bin"),new byte[65536]);mc.fontRendererObj=new FontRenderer(mc.gameSettings,new ResourceLocation("textures/font/ascii.png"),textures,false);mc.fontRendererObj.onResourceManagerReload(resources);
            TextureMap atlas=new TextureMap("textures");field(Minecraft.class,"textureMapBlocks").set(mc,atlas);atlas.setMipmapLevels(0);atlas.loadSprites(resources,m->{});
            var skin=new ThreadDownloadImageData(null,null,null,null);skin.setBufferedImage(pattern(64,64));((Map<ResourceLocation,ITextureObject>)field(TextureManager.class,"mapTextureObjects").get(textures)).put(net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkinLegacy(),skin);
            var bannerTexture=new DynamicTexture(64,64);pattern(64,64).getRGB(0,0,64,64,bannerTexture.getTextureData(),0,64);bannerTexture.updateDynamicTexture();textures.loadTexture(new ResourceLocation("probe:banner"),bannerTexture);
            try(var fixture=new BlockEntityBakerTest.Fixture()){
                for(int meta:new int[]{2,3,4,5}){
                    runCase(fixture,mc,atlas,textures,new TileEntityChest(0),Blocks.chest.getStateFromMeta(meta),"chest-"+meta,false,0);
                    runCase(fixture,mc,atlas,textures,new TileEntityChest(1),Blocks.trapped_chest.getStateFromMeta(meta),"trapped-"+meta,false,0);
                    runCase(fixture,mc,atlas,textures,new TileEntityEnderChest(),Blocks.ender_chest.getStateFromMeta(meta),"ender-"+meta,false,0);
                    runCase(fixture,mc,atlas,textures,new TileEntityChest(0),Blocks.chest.getStateFromMeta(meta),"double-east-"+meta,false,1);
                    runCase(fixture,mc,atlas,textures,new TileEntityChest(0),Blocks.chest.getStateFromMeta(meta),"double-south-"+meta,false,2);
                }
                runCase(fixture,mc,atlas,textures,new TileEntityChest(0),Blocks.chest.getStateFromMeta(3),"seasonal",true,0);
                for(int type:new int[]{0,1,2,3,4})for(EnumFacing facing:List.of(EnumFacing.UP,EnumFacing.NORTH,EnumFacing.SOUTH,EnumFacing.WEST,EnumFacing.EAST)){
                    var tile=new TileEntitySkull();tile.setType(type);tile.setSkullRotation(7);runCase(fixture,mc,atlas,textures,tile,Blocks.skull.getDefaultState().withProperty(net.minecraft.block.BlockSkull.FACING,facing),"skull-"+type+"-"+facing,false,0);
                }
                for(boolean standing:new boolean[]{true,false})for(int meta:standing?new int[]{0,4,8,12}:new int[]{2,3,4,5})for(String text:new String[]{"","A","§cA§aB"}){
                    var tile=new TileEntitySign();tile.signText[0]=new ChatComponentText(text);runCase(fixture,mc,atlas,textures,tile,(standing?Blocks.standing_sign:Blocks.wall_sign).getStateFromMeta(meta),"sign-"+standing+"-"+meta+"-"+text,false,0);
                }
                for(boolean standing:new boolean[]{true,false}){var tile=new TileEntityBanner();var nbt=new NBTTagCompound();nbt.setInteger("Base",0);tile.readFromNBT(nbt);runCase(fixture,mc,atlas,textures,tile,(standing?Blocks.standing_banner:Blocks.wall_banner).getStateFromMeta(standing?0:2),"banner-static-"+standing,false,0);}
                System.out.println("Tile geometry GPU: "+cases+" native TESR versus compact-buffer atlas cases passed");
            }finally{
                mc.fontRendererObj.argentum$shutdownTextRenderer();atlas.deleteGlTexture();var objects=(Map<ResourceLocation,ITextureObject>)field(TextureManager.class,"mapTextureObjects").get(textures);for(ITextureObject texture:new HashSet<>(objects.values()))if(texture instanceof AbstractTexture owned)owned.deleteGlTexture();TextureUtil.missingTexture.deleteGlTexture();
            }
        }finally{field(Minecraft.class,"theMinecraft").set(null,previous);}
    }
}
