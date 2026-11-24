package myau.render.clickgui;

import java.util.HashMap;
import java.util.Map;
import myau.config.EntityTargets;
import myau.render.ui.UiRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

/** Face UVs follow the vanilla model boxes; pixels come from the active texture manager. */
public final class EntityPickerTextures {
    public record Face(ResourceLocation texture,int x,int y,int width,int height,int sheetWidth,int sheetHeight) {
        public float u0() {return x/(float)sheetWidth;}
        public float v0() {return y/(float)sheetHeight;}
        public float u1() {return (x+width)/(float)sheetWidth;}
        public float v1() {return (y+height)/(float)sheetHeight;}
    }
    private static final Map<String,Face> FACES=Map.ofEntries(
            Map.entry("Player",new Face(new ResourceLocation("textures/entity/steve.png"),8,8,8,8,64,64)),
            Map.entry("Zombie",new Face(new ResourceLocation("textures/entity/zombie/zombie.png"),8,8,8,8,64,64)),
            Map.entry("Skeleton",new Face(new ResourceLocation("textures/entity/skeleton/skeleton.png"),8,8,8,8,64,32)),
            Map.entry("Creeper",new Face(new ResourceLocation("textures/entity/creeper/creeper.png"),8,8,8,8,64,32)),
            Map.entry("Spider",new Face(new ResourceLocation("textures/entity/spider/spider.png"),8,8,8,8,64,32)),
            Map.entry("CaveSpider",new Face(new ResourceLocation("textures/entity/spider/cave_spider.png"),8,8,8,8,64,32)),
            Map.entry("Enderman",new Face(new ResourceLocation("textures/entity/enderman/enderman.png"),8,8,8,8,64,32)),
            Map.entry("Witch",new Face(new ResourceLocation("textures/entity/witch.png"),8,8,8,10,64,128)),
            Map.entry("Slime",new Face(new ResourceLocation("textures/entity/slime/slime.png"),8,8,8,8,64,32)),
            Map.entry("MagmaCube",new Face(new ResourceLocation("textures/entity/slime/magmacube.png"),8,8,8,8,64,32)),
            Map.entry("Blaze",new Face(new ResourceLocation("textures/entity/blaze.png"),8,8,8,8,64,32)),
            Map.entry("Ghast",new Face(new ResourceLocation("textures/entity/ghast/ghast.png"),16,16,16,16,64,32)),
            Map.entry("PigZombie",new Face(new ResourceLocation("textures/entity/zombie_pigman.png"),8,8,8,8,64,64)),
            Map.entry("Silverfish",new Face(new ResourceLocation("textures/entity/silverfish.png"),2,2,3,2,64,32)),
            Map.entry("Guardian",new Face(new ResourceLocation("textures/entity/guardian.png"),16,16,12,12,64,64)),
            Map.entry("IronGolem",new Face(new ResourceLocation("textures/entity/iron_golem.png"),8,8,8,10,128,128)),
            Map.entry("SnowMan",new Face(new ResourceLocation("textures/entity/snowman.png"),8,8,8,8,64,64)),
            Map.entry("Villager",new Face(new ResourceLocation("textures/entity/villager/villager.png"),8,8,8,10,64,64)),
            Map.entry("Wolf",new Face(new ResourceLocation("textures/entity/wolf/wolf.png"),4,4,6,6,64,32)),
            Map.entry("Ocelot",new Face(new ResourceLocation("textures/entity/cat/ocelot.png"),5,5,5,4,64,32)),
            Map.entry("Horse",new Face(new ResourceLocation("textures/entity/horse/horse_white.png"),7,7,5,5,128,128)),
            Map.entry("Cow",new Face(new ResourceLocation("textures/entity/cow/cow.png"),6,6,8,8,64,32)),
            Map.entry("MushroomCow",new Face(new ResourceLocation("textures/entity/cow/mooshroom.png"),6,6,8,8,64,32)),
            Map.entry("Pig",new Face(new ResourceLocation("textures/entity/pig/pig.png"),8,8,8,8,64,32)),
            Map.entry("Sheep",new Face(new ResourceLocation("textures/entity/sheep/sheep.png"),8,8,6,6,64,32)),
            Map.entry("Chicken",new Face(new ResourceLocation("textures/entity/chicken.png"),3,3,4,6,64,32)),
            Map.entry("Rabbit",new Face(new ResourceLocation("textures/entity/rabbit/brown.png"),37,5,5,4,64,32)),
            Map.entry("Bat",new Face(new ResourceLocation("textures/entity/bat.png"),6,6,6,6,64,64)),
            Map.entry("Squid",new Face(new ResourceLocation("textures/entity/squid.png"),12,12,12,16,64,32)),
            Map.entry("WitherBoss",new Face(new ResourceLocation("textures/entity/wither/wither.png"),8,8,8,8,64,64)),
            Map.entry("EnderDragon",new Face(new ResourceLocation("textures/entity/enderdragon/dragon.png"),128,46,16,16,256,256)),
            Map.entry("Giant",new Face(new ResourceLocation("textures/entity/zombie/zombie.png"),8,8,8,8,64,64)));
    private final Map<String,Entity> live=new HashMap<>();
    private net.minecraft.world.World world;
    private long tick=Long.MIN_VALUE;
    public static Face face(String type) {return FACES.get(type);}
    public void clear() {live.clear();world=null;tick=Long.MIN_VALUE;}
    public void refresh(Minecraft mc) {
        if(mc.theWorld!=world) {clear();world=mc.theWorld;}
        if(world!=null&&world.getTotalWorldTime()!=tick) {
            tick=world.getTotalWorldTime();live.clear();
            for(Entity entity:world.loadedEntityList) live.putIfAbsent(EntityTargets.typeOf(entity),entity);
        }
        if(mc.thePlayer!=null) live.put("Player",mc.thePlayer);
    }
    public void draw(UiRenderer ui,String type,float x,float y,float width,float height) {
        Minecraft mc=Minecraft.getMinecraft();Face face=face(type);if(face==null) return;
        int id=loadedTexture(mc,face.texture(),live.get(type));
        float scale=Math.min(width/face.width(),height/face.height());
        float w=face.width()*scale,h=face.height()*scale;
        ui.texture(id,x+(width-w)/2,y+(height-h)/2,w,h,face.u0(),face.v0(),face.u1(),face.v1());
    }
    private static int loadedTexture(Minecraft mc,ResourceLocation resource,Entity entity) {
        // Texture uploads may touch Minecraft's binding cache inside a batched UI frame.
        int cachedUnit=GlStateManager.getActiveTextureUnit(),actualUnit=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int cachedBinding=GlStateManager.getBoundTexture(GL13.GL_TEXTURE0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);int actualBinding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
            if(entity!=null) {
                Render<Entity> renderer=mc.getRenderManager().getEntityRenderObject(entity);
                if(renderer!=null) {ResourceLocation variant=renderer.textureForPreview(entity);if(variant!=null) resource=variant;}
            }
            ITextureObject loaded=mc.getTextureManager().getTexture(resource);
            if(loaded!=null) return loaded.getGlTextureId();
            mc.getTextureManager().bindTexture(resource);
            return mc.getTextureManager().getTexture(resource).getGlTextureId();
        } finally {
            GlStateManager.bindTexture(cachedBinding);GlStateManager.setActiveTexture(cachedUnit);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);GL11.glBindTexture(GL11.GL_TEXTURE_2D,actualBinding);GL13.glActiveTexture(actualUnit);
        }
    }
}
