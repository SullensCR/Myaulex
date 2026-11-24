import com.mojang.authlib.properties.PropertyMap;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import myau.platform.GlfwProbeContext;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.*;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.attributes.*;
import net.minecraft.entity.passive.EntityHorse;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.potion.Potion;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.*;
import net.minecraft.world.World;
import net.minecraft.world.storage.WorldInfo;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

/** Differential production player-stat HUD fixtures in a hidden GL window, without starting the game. */
public final class TargetedRenderingProbe {
    private static final int W=768,H=512;
    private static final ResourceLocation ICONS=new ResourceLocation("textures/gui/icons.png");
    private static final Method STATS=method(GuiIngame.class,"renderPlayerStats",ScaledResolution.class);
    private static final int[][] HUD={{20,20,0,20,0,0},{3,20,1,0,1,0},{19,20,20,9,2,0},
        {40,40,17,20,3,1},{17,20,8,3,4,0},{99,100,20,20,0,1},{7,20,10,6,5,0},{13,20,12,12,0,0}};

    public static void main(String[] args)throws Exception {
        if(args.length==3&&args[0].equals("--compare")){compare(Path.of(args[1]),Path.of(args[2]));return;}
        Path output=Path.of(args[0]);Files.createDirectories(output);
        try(GlfwProbeContext context=new GlfwProbeContext(W,H)) {
            context.makeCurrent();Bootstrap.register();
            File data=output.resolve("data").toFile();data.mkdirs();
            ProbeMinecraft mc=new ProbeMinecraft(new GameConfiguration(new GameConfiguration.UserInformation(
                new Session("RenderProbe","00000000-0000-0000-0000-000000000001","0","legacy"),new PropertyMap(),new PropertyMap(),java.net.Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(W,H,false,false),new GameConfiguration.FolderInformation(data,data,data,null),
                new GameConfiguration.GameInformation(false,"render-probe"),new GameConfiguration.ServerInformation(null,0)));
            mc.gameSettings=new GameSettings();mc.displayWidth=W;mc.displayHeight=H;
            SimpleReloadableResourceManager resources=new SimpleReloadableResourceManager(new IMetadataSerializer());
            resources.reloadResourcePack(new DefaultResourcePack(Map.of()));set(mc,Minecraft.class,"mcResourceManager",resources);
            TextureManager textures=new TextureManager(resources);set(mc,Minecraft.class,"renderEngine",textures);
            WorldClient world=(WorldClient)unsafe().allocateInstance(WorldClient.class);
            WorldInfo info=new WorldInfo(new NBTTagCompound());set(world,World.class,"worldInfo",info);
            FakePlayer player=(FakePlayer)unsafe().allocateInstance(FakePlayer.class);
            player.worldObj=world;player.food=new FoodStats();player.attributes=new ServersideAttributeMap();
            player.attributes.registerAttribute(SharedMonsterAttributes.maxHealth);
            DataWatcher watcher=new DataWatcher(player);watcher.addObject(6,20F);watcher.addObject(1,(short)300);
            set(player,Entity.class,"dataWatcher",watcher);mc.thePlayer=player;mc.theWorld=world;
            set(mc,Minecraft.class,"renderViewEntity",player);
            GuiIngame gui=new GuiIngame(mc);
            for(int scale:new int[]{1,2}) {
                for(int i=0;i<HUD.length;i++) {
                    state(scale);configure(mc,gui,player,info,HUD[i]);textures.bindTexture(ICONS);
                    STATS.invoke(gui,new ScaledResolution(mc));capture(output.resolve("hud-"+i+"-scale"+scale+".png"));check("HUD "+i);
                }
            }
            Files.writeString(output.resolve("context.txt"),GL11.glGetString(GL11.GL_RENDERER)+"\n"+GL11.glGetString(GL11.GL_VERSION)+"\n"+myau.platform.Display.backendName()+"\n");
            if(args.length>2&&args[1].equals("paired")) paired(Path.of(args[2]),mc,gui,player,info,textures,output);
            System.out.println("Targeted rendering fixtures passed: "+output);
        }
    }

    private static void paired(Path baseline,Minecraft mc,GuiIngame gui,FakePlayer player,
                               WorldInfo info,TextureManager textures,Path output)throws Exception {
        try(var loader=new java.net.URLClassLoader(new java.net.URL[]{baseline.toUri().toURL()},TargetedRenderingProbe.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
                if(name.equals("net.minecraft.client.gui.Gui")||name.equals("net.minecraft.client.gui.GuiIngame")) {
                    synchronized(getClassLoadingLock(name)){Class<?> found=findLoadedClass(name);if(found==null)found=findClass(name);if(resolve)resolveClass(found);return found;}
                }
                return super.loadClass(name,resolve);
            }
        }) {
            Class<?> oldGuiClass=loader.loadClass("net.minecraft.client.gui.GuiIngame");Object oldGui=unsafe().allocateInstance(oldGuiClass);
            set(oldGui,oldGuiClass,"mc",mc);set(oldGui,oldGuiClass,"rand",new Random());
            state(1);configure(mc,gui,player,info,HUD[0]);
            for(String name:new String[]{"updateCounter","playerHealth","lastPlayerHealth","lastSystemTime","healthUpdateCounter"}) {
                Field field=GuiIngame.class.getDeclaredField(name);field.setAccessible(true);set(oldGui,oldGuiClass,name,field.get(gui));
            }
            textures.bindTexture(ICONS);ScaledResolution resolution=new ScaledResolution(mc);
            var oldStats=java.lang.invoke.MethodHandles.lookup().unreflect(method(oldGuiClass,"renderPlayerStats",ScaledResolution.class)).bindTo(oldGui);
            var newStats=java.lang.invoke.MethodHandles.lookup().unreflect(STATS).bindTo(gui);
            double[][] iconTimes=pairedTimes(hudDraw(oldStats,resolution),hudDraw(newStats,resolution));
            String json="{\"statsUs\":"+Arrays.deepToString(iconTimes)+"}\n";
            Files.writeString(output.resolve("paired-timings.json"),json);System.out.print(json);
        }
    }

    private static Runnable hudDraw(java.lang.invoke.MethodHandle draw,ScaledResolution resolution) {
        return ()->{try{draw.invokeExact(resolution);}catch(Throwable failure){throw new RuntimeException(failure);}};
    }

    private static double[][] pairedTimes(Runnable baseline,Runnable candidate) {
        long warm=System.nanoTime()+2_000_000_000L;
        while(System.nanoTime()<warm){for(int i=0;i<64;i++){baseline.run();candidate.run();}GL11.glFinish();}
        double[][] times=new double[7][2];
        for(int round=0;round<times.length;round++) {
            for(int cycle=0;cycle<12;cycle++) {
                times[round][0]+=block(baseline);times[round][1]+=block(candidate);
                times[round][1]+=block(candidate);times[round][0]+=block(baseline);
            }
            times[round][0]/=12*2*64*1000.0;times[round][1]/=12*2*64*1000.0;
        }
        return times;
    }

    private static long block(Runnable draw){long start=System.nanoTime();for(int i=0;i<64;i++)draw.run();GL11.glFinish();return System.nanoTime()-start;}

    private static void configure(Minecraft mc,GuiIngame gui,FakePlayer player,WorldInfo world,int[] values)throws Exception {
        player.getDataWatcher().updateObject(6,(float)values[0]);player.attributes.getAttributeInstance(SharedMonsterAttributes.maxHealth).setBaseValue(values[1]);
        player.armor=values[2];player.food.setFoodLevel(values[3]);player.food.setFoodSaturationLevel(0);player.effect=values[4];
        player.absorption=values[5]!=0?7:0;player.water=values[4]==4;world.setHardcore(values[5]!=0);
        player.ridingEntity=null;
        if(values[4]==5) {
            EntityHorse horse=(EntityHorse)unsafe().allocateInstance(EntityHorse.class);
            DataWatcher watcher=new DataWatcher(horse);watcher.addObject(6,19F);set(horse,Entity.class,"dataWatcher",watcher);
            BaseAttributeMap attributes=new ServersideAttributeMap();attributes.registerAttribute(SharedMonsterAttributes.maxHealth).setBaseValue(30);
            set(horse,EntityLivingBase.class,"attributeMap",attributes);player.ridingEntity=horse;
        }
        set(gui,GuiIngame.class,"updateCounter",24);set(gui,GuiIngame.class,"playerHealth",values[0]);
        set(gui,GuiIngame.class,"lastPlayerHealth",20);set(gui,GuiIngame.class,"lastSystemTime",Minecraft.getSystemTime());
        set(gui,GuiIngame.class,"healthUpdateCounter",34L);mc.gameSettings.guiScale=currentScale;
    }

    private static int currentScale=1;
    private static void state(int scale) {
        currentScale=scale;GL11.glViewport(0,0,W,H);GL11.glClearColor(.04F,.08F,.12F,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);GlStateManager.loadIdentity();GlStateManager.ortho(0,W/(double)scale,H/(double)scale,0,-100,100);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.enableTexture2D();GlStateManager.disableLighting();GlStateManager.disableFog();GlStateManager.disableDepth();GlStateManager.disableCull();
        GlStateManager.enableAlpha();GlStateManager.alphaFunc(GL11.GL_GREATER,.1F);GlStateManager.enableBlend();GlStateManager.tryBlendFuncSeparate(770,771,1,0);GlStateManager.color(1,1,1,1);
    }

    private static void capture(Path path)throws Exception {
        ByteBuffer pixels=BufferUtils.createByteBuffer(W*H*4);GL11.glReadPixels(0,0,W,H,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        BufferedImage image=new BufferedImage(W,H,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){int at=((H-1-y)*W+x)*4;image.setRGB(x,y,((pixels.get(at+3)&255)<<24)|((pixels.get(at)&255)<<16)|((pixels.get(at+1)&255)<<8)|(pixels.get(at+2)&255));}
        ImageIO.write(image,"png",path.toFile());check("capture");
    }

    private static void compare(Path baseline,Path candidate)throws Exception {
        int count=0;
        try(var files=Files.list(baseline)) {
            for(Path source:files.filter(p->p.toString().endsWith(".png")).sorted().toList()) {
                BufferedImage a=ImageIO.read(source.toFile()),b=ImageIO.read(candidate.resolve(source.getFileName()).toFile());
                if(a.getWidth()!=b.getWidth()||a.getHeight()!=b.getHeight())throw new AssertionError("Changed fixture size");
                for(int y=0;y<a.getHeight();y++)for(int x=0;x<a.getWidth();x++)
                    if(a.getRGB(x,y)!=b.getRGB(x,y))throw new AssertionError(source.getFileName()+": changed pixel at "+x+","+y);
                count++;
            }
        }
        if(count!=16)throw new AssertionError("Missing fixtures: "+count);
        System.out.println(count+" player-stat fixture pairs pixel-identical");
    }

    private static void check(String stage){int error=GL11.glGetError();if(error!=0)throw new AssertionError(stage+": GL error "+Integer.toHexString(error));}
    private static void set(Object target,Class<?> owner,String name,Object value)throws Exception {Field field=owner.getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static Method method(Class<?> owner,String name,Class<?>... args){try{Method m=owner.getDeclaredMethod(name,args);m.setAccessible(true);return m;}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    private static sun.misc.Unsafe unsafe()throws Exception{Field f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);return(sun.misc.Unsafe)f.get(null);}

    public static class ProbeMinecraft extends Minecraft {
        ProbeMinecraft(GameConfiguration configuration){super(configuration);}
        @Override public boolean isUnicode(){return false;}
    }
    public static class FakePlayer extends EntityPlayerSP {
        FoodStats food;BaseAttributeMap attributes;int armor,effect;float absorption;boolean water;
        private FakePlayer(){super(null,null,null,null);}
        @Override public FoodStats getFoodStats(){return food;}
        @Override public IAttributeInstance getEntityAttribute(IAttribute attribute){return attributes.getAttributeInstance(attribute);}
        @Override public int getTotalArmorValue(){return armor;}
        @Override public float getAbsorptionAmount(){return absorption;}
        @Override public boolean isInsideOfMaterial(Material material){return water&&material==Material.water;}
        @Override public boolean isPotionActive(Potion potion){return effect==1&&potion==Potion.poison||effect==2&&potion==Potion.wither||effect==3&&potion==Potion.regeneration||effect==4&&potion==Potion.hunger;}
    }
}
