import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import myau.platform.Display;
import myau.platform.GlfwProbeContext;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import org.lwjgl.BufferUtils;
import myau.render.character.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.*;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.init.*;
import net.minecraft.item.ItemStack;
import net.minecraft.network.*;
import net.minecraft.stats.StatFileWriter;
import net.minecraft.util.Session;
import net.minecraft.world.*;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;

/** Exercises the actual player renderer in a synthetic world, without a game loop. */
public final class CharacterProductionProbe {
    public static void main(String[] args) throws Exception {
        CharacterSystem.configureStartup(true);
        Path out = Path.of(args[0]); Files.createDirectories(out);
        try (var context = new GlfwProbeContext(800, 800)) {
          try {
            Bootstrap.register();
            var dir = out.resolve("data").toFile(); dir.mkdirs();
            Minecraft mc = new Minecraft(new GameConfiguration(new GameConfiguration.UserInformation(
                    new Session("CharacterProbe", "00000000-0000-0000-0000-000000000001", "0", "legacy"),
                    new PropertyMap(), new PropertyMap(), java.net.Proxy.NO_PROXY),
                    new GameConfiguration.DisplayInformation(800, 800, false, false),
                    new GameConfiguration.FolderInformation(dir, dir, dir, null),
                    new GameConfiguration.GameInformation(false, "character-probe"),
                    new GameConfiguration.ServerInformation(null, 0)));
            mc.gameSettings = new net.minecraft.client.settings.GameSettings();
            var metadata = new IMetadataSerializer();
            metadata.registerMetadataSectionType(new AnimationMetadataSectionSerializer(), AnimationMetadataSection.class);
            metadata.registerMetadataSectionType(new TextureMetadataSectionSerializer(), TextureMetadataSection.class);
            var resources = new SimpleReloadableResourceManager(metadata);
            resources.reloadResourcePack(new DefaultResourcePack(Map.of()));
            if(args.length>1)resources.reloadResourcePack(new FileResourcePack(Path.of(args[1]).toFile()));
            set(mc, "mcResourceManager", resources);
            var textures = new TextureManager(resources); set(mc, "renderEngine", textures);
            var atlas = new TextureMap("textures"); textures.loadTexture(TextureMap.locationBlocksTexture, atlas);
            var models = new ModelManager(atlas); models.onResourceManagerReload(resources);
            var items = new RenderItem(textures, models); items.getItemModelMesher().rebuildCache(); set(mc, "renderItem", items);
            var manager = new RenderManager(textures, items); set(mc, "renderManager", manager);
            set(mc, "itemRenderer", new ItemRenderer(mc));
            var handler = new NetHandlerPlayClient(mc, null, new NetworkManager(EnumPacketDirection.CLIENTBOUND),
                    new GameProfile(UUID.randomUUID(), "CharacterProbe"));
            var world = new WorldClient(handler, new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                    0, EnumDifficulty.NORMAL, mc.mcProfiler);
            var player = new EntityPlayerSP(mc, world, handler, new StatFileWriter());
            mc.thePlayer = player; mc.theWorld = world; player.setPosition(0, 0, 0); player.onGround = true;
            manager.cacheActiveRenderInfo(world, null, player, null, mc.gameSettings, 1);
            var renderer = new RenderPlayer(manager); var vanilla = renderer.getMainModel();
            require(field(CharacterSystem.class, "model").get(null) == null, "first render must perform GPU model loading");
            var idle = render(renderer, player, 0);
            var loaded = CharacterSystem.model(); require(loaded != null, "first player render loads Pulchra: "+CharacterSystem.status());
            require(renderer.getMainModel() == vanilla, "ordinary model restored after draw");
            ImageIO.write(idle, "png", out.resolve("idle-front.png").toFile());
            player.inventory.armorInventory[3] = new ItemStack(Items.diamond_helmet);
            var armored = render(renderer, player, 0);
            require(Arrays.equals(pixels(idle), pixels(armored)), "armor layers remain hidden on the character");
            player.inventory.armorInventory[3] = null;
            CharacterSystem.tick(player);
            CharacterController controller = (CharacterController) field(CharacterSystem.class, "controller").get(null);
            require(controller != null, "world inputs use the loaded character controller");
            for (int tick = 1; tick <= 20; tick++) {
                player.prevPosZ = player.posZ; player.posZ += .1; player.ticksExisted++;
                CharacterSystem.tick(player); controller.frame(10000 + tick, 1, .05f, 0, 0);
            }
            float[][] published = copy(controller.currentPose().rotation);
            var walk = render(renderer, player, 0);
            ImageIO.write(walk, "png", out.resolve("walk-front.png").toFile());
            ImageIO.write(render(renderer, player, 90), "png", out.resolve("walk-side.png").toFile());
            requireGrounded(loaded);
            require(!Arrays.equals(pixels(idle), pixels(walk)), "published walking pose reaches actual player rendering");
            require(Arrays.deepEquals(published, controller.currentPose().rotation), "repeated draw passes do not advance animation");
            player.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
            player.ticksExisted++; CharacterSystem.tick(player);
            controller.frame(11000, 1, .05f, 0, 0);
            ImageIO.write(render(renderer, player, 0), "png", out.resolve("sword-held.png").toFile());
            for(int angle:new int[]{0,90,270})ImageIO.write(render(renderer,player,angle,true),"png",out.resolve("sword-grip-"+angle+".png").toFile());
            player.isSwingInProgress = false; player.swingItem(); player.ticksExisted++; CharacterSystem.tick(player);
            controller.frame(11001, 1, .2f, 0, 0);
            ImageIO.write(render(renderer, player, 0), "png", out.resolve("sword-action.png").toFile());
            ImageIO.write(render(renderer, player, 90), "png", out.resolve("sword-action-side.png").toFile());
            require(GL11.glGetError() == 0, "production GL state remains valid");
            verifyGrip(loaded,new ItemStack(Items.diamond_sword),items.getItemModelForEntity(new ItemStack(Items.diamond_sword),player));
            var customCamera=new net.minecraft.client.renderer.block.model.ItemCameraTransforms(items.getItemModelMesher().getItemModel(new ItemStack(Items.diamond_sword)).getItemCameraTransforms());
            var packTransform=new net.minecraft.client.renderer.block.model.ItemTransformVec3f(new myau.platform.math.Vector3f(30,65,-20),new myau.platform.math.Vector3f(.3f,-.4f,.2f),new myau.platform.math.Vector3f(-.7f,1.2f,.9f));
            var overrides=new net.minecraft.client.renderer.block.model.ItemCameraTransforms(packTransform,customCamera.firstPerson,customCamera.head,customCamera.gui,customCamera.ground,customCamera.fixed);
            verifyGrip(loaded,new ItemStack(Items.diamond_sword),new CameraModel(items.getItemModelMesher().getItemModel(new ItemStack(Items.diamond_sword)),overrides));
            verifyGrip(loaded,new ItemStack(Blocks.stone),items.getItemModelMesher().getItemModel(new ItemStack(Blocks.stone)));
            float originalScale=myau.render.model.PlayerModelScale.get();
            try {
                myau.render.model.PlayerModelScale.set(1.8f);render(renderer,player,0);
                verifyGrip(loaded,new ItemStack(Items.diamond_sword),items.getItemModelForEntity(new ItemStack(Items.diamond_sword),player));
            } finally {myau.render.model.PlayerModelScale.set(originalScale);render(renderer,player,0);}
            var bow=new ItemStack(Items.bow);player.setItemInUse(bow,bow.getMaxItemUseDuration()-15);
            try {
                require(items.getItemModelForEntity(bow,player)==models.getModel(new net.minecraft.client.resources.model.ModelResourceLocation("bow_pulling_1","inventory")),"grip and drawing resolve the same active bow model");
                require(items.getItemModelForEntity(bow,null)==items.getItemModelMesher().getItemModel(bow),"preview without entity resolves the base item model");
            } finally {player.clearItemInUse();}
            verifyClientArrays(loaded);
            CharacterSystem.reset();
            require(controller.lastActionEvent() == null, "session reset releases action state");
            CharacterSystem.shutdown(); require(GL11.glGetError() == 0, "GPU cleanup remains valid");
            System.out.println("Character production probe passed: lazy load, native items, hidden armor, shared walking pose, read-only draws and reset");
          } finally { CharacterSystem.shutdown(); }
        }
    }
    static BufferedImage render(RenderPlayer renderer,EntityPlayerSP player,float angle) throws Exception { return render(renderer,player,angle,false); }
    static BufferedImage render(RenderPlayer renderer,EntityPlayerSP player,float angle,boolean close) throws Exception {
        GL11.glViewport(0,0,800,800);
        GL11.glClearColor(.13f,.15f,.18f,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);GlStateManager.loadIdentity();GL11.glOrtho(close?-.65:-1.5,close?.65:1.5,close?.5:-.2,close?1.8:2.8,-10,10);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();
        GlStateManager.rotate(8,1,0,0);GlStateManager.rotate(angle,0,1,0);
        GlStateManager.enableDepth();GlStateManager.enableTexture2D();GlStateManager.disableLighting();GlStateManager.color(1,1,1,1);
        
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
        Field scopeField=RenderManager.class.getDeclaredField("worldStaticRenderDepth");
        scopeField.setAccessible(true);
        @SuppressWarnings("unchecked") ThreadLocal<Integer> scope=(ThreadLocal<Integer>)scopeField.get(null);
        int oldDepth=scope.get();
        try {
            scope.set(oldDepth+1);
            renderer.doRender(player,0,0,0,0,1);
        } finally {
            scope.set(oldDepth);
        }
        require(GL11.glGetInteger(GL11.GL_SHADE_MODEL)==GL11.GL_SMOOTH,"restore incoming shading mode");
        var bytes=BufferUtils.createByteBuffer(800*800*4);GL11.glReadPixels(0,0,800,800,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,bytes);
        var image=new BufferedImage(800,800,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<800;y++)for(int x=0;x<800;x++) {
            int i=((800-1-y)*800+x)*4;
            image.setRGB(x,y,((bytes.get(i+3)&255)<<24)|((bytes.get(i)&255)<<16)|((bytes.get(i+1)&255)<<8)|(bytes.get(i+2)&255));
        }
        int visible=0;
        int background=image.getRGB(0,0);
        for(int y=0;y<800;y++)for(int x=0;x<800;x++)if(image.getRGB(x,y)!=background)visible++;
        require(visible>30_000,"model silhouette is missing or too small: "+visible+" pixels");
        return image;
    }
    static void verifyGrip(CharacterModel model,ItemStack stack,net.minecraft.client.resources.model.IBakedModel baked) throws Exception {
        var apply=CharacterModel.class.getDeclaredMethod("applySocket",ItemStack.class,net.minecraft.client.resources.model.IBakedModel.class);apply.setAccessible(true);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.loadIdentity();apply.invoke(model,stack,baked);
            var socket=(myau.platform.math.Matrix4f)field(CharacterModel.class,"socketMatrix").get(model);
            GlStateManager.scale(2,2,2);baked.getItemCameraTransforms().applyTransform(net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType.THIRD_PERSON);
            GlStateManager.scale(.5,.5,.5);GlStateManager.translate(-.5,-.5,-.5);
            var matrix=BufferUtils.createFloatBuffer(16);GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX,matrix);
            float nativeScale=Math.abs(baked.getItemCameraTransforms().thirdPerson.scale.x);
            require(Math.abs(Math.sqrt(matrix.get(0)*matrix.get(0)+matrix.get(1)*matrix.get(1)+matrix.get(2)*matrix.get(2))-nativeScale)<1e-5,"native item size is independent of character scale");
            float p=stack.getItem() instanceof net.minecraft.item.ItemSword?.2f:.5f;
            float x=matrix.get(0)*p+matrix.get(4)*p+matrix.get(8)*.5f+matrix.get(12);
            float y=matrix.get(1)*p+matrix.get(5)*p+matrix.get(9)*.5f+matrix.get(13);
            float z=matrix.get(2)*p+matrix.get(6)*p+matrix.get(10)*.5f+matrix.get(14);
            require(Math.abs(x-socket.m30)<1e-5&&Math.abs(y-socket.m31)<1e-5&&Math.abs(z-socket.m32)<1e-5,"native item grip meets palm including resource-pack transform");
        } finally {GlStateManager.popMatrix();}
    }
    record CameraModel(net.minecraft.client.resources.model.IBakedModel delegate,net.minecraft.client.renderer.block.model.ItemCameraTransforms camera) implements net.minecraft.client.resources.model.IBakedModel {
        public java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> getFaceQuads(net.minecraft.util.EnumFacing facing){return delegate.getFaceQuads(facing);}
        public java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> getGeneralQuads(){return delegate.getGeneralQuads();}
        public boolean isAmbientOcclusion(){return delegate.isAmbientOcclusion();}
        public boolean isGui3d(){return delegate.isGui3d();}
        public boolean isBuiltInRenderer(){return delegate.isBuiltInRenderer();}
        public net.minecraft.client.renderer.texture.TextureAtlasSprite getParticleTexture(){return delegate.getParticleTexture();}
        public net.minecraft.client.renderer.block.model.ItemCameraTransforms getItemCameraTransforms(){return camera;}
    }
    static void requireGrounded(CharacterModel model) throws Exception {
        float[][] vertices=(float[][])field(CharacterModel.class,"vertices").get(model);
        boolean[][] sole=(boolean[][])field(CharacterModel.class,"soleVertices").get(model);
        float bottom=-Float.MAX_VALUE;
        for(int p=0;p<sole.length;p++)for(int v=0;v<sole[p].length;v++)if(sole[p][v])bottom=Math.max(bottom,vertices[p][v*8+1]);
        require(Math.abs(bottom-1.5078125f)<1e-4f,"weighted foot sole remains at grounded render plane");
    }
    static void verifyClientArrays(CharacterModel custom) {
        int arrayBefore=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int elementBefore=GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
        int textureBefore=GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        int array=OpenGlHelper.glGenBuffers(),element=OpenGlHelper.glGenBuffers();
        try {
            OpenGlHelper.glBindBuffer(GL15.GL_ARRAY_BUFFER,array);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER,1_048_576L,GL15.GL_STATIC_DRAW);
            OpenGlHelper.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,element);
            GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER,262_144L,GL15.GL_STATIC_DRAW);
            GL11.glVertexPointer(3,GL11.GL_FLOAT,32,16L);
            GL11.glNormalPointer(GL11.GL_FLOAT,32,32L);
            GL11.glColorPointer(4,GL11.GL_FLOAT,32,48L);
            GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
            GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
            GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
            for(int unit=0;unit<2;unit++) {
                GL13.glClientActiveTexture(GL13.GL_TEXTURE0+unit);
                GL11.glTexCoordPointer(2,GL11.GL_FLOAT,32,64L+16L*unit);
                GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            }
            GlStateManager.color(.25f,.5f,.75f,.9f);
            custom.render(null,0,0,0,0,0,.0625f);
            var color=BufferUtils.createFloatBuffer(4);GL11.glGetFloatv(GL11.GL_CURRENT_COLOR,color);
            require(Math.abs(color.get(0)-.25f)<1e-6f&&Math.abs(color.get(3)-.9f)<1e-6f,"restore incoming current color");
            require(GL11.glGetError()==0,"batched model accepts nonzero incoming vertex/index buffers");
            require(GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)==array,"restore array buffer");
            require(GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING)==element,"restore element buffer");
            require(GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE)==GL13.GL_TEXTURE1,"restore client texture unit");
            require(GL11.glGetPointer(GL11.GL_VERTEX_ARRAY_POINTER)==16L,"restore vertex pointer");
            require(GL11.glGetPointer(GL11.GL_NORMAL_ARRAY_POINTER)==32L,"restore normal pointer");
            require(GL11.glGetPointer(GL11.GL_COLOR_ARRAY_POINTER)==48L && GL11.glIsEnabled(GL11.GL_COLOR_ARRAY),"restore color array");
            for(int unit=0;unit<2;unit++) {
                GL13.glClientActiveTexture(GL13.GL_TEXTURE0+unit);
                require(GL11.glIsEnabled(GL11.GL_TEXTURE_COORD_ARRAY),"restore texture coordinate enable "+unit);
                require(GL11.glGetPointer(GL11.GL_TEXTURE_COORD_ARRAY_POINTER)==64L+16L*unit,"restore texture pointer "+unit);
            }
        } finally {
            GL11.glPopClientAttrib();
            GL13.glClientActiveTexture(textureBefore);
            OpenGlHelper.glBindBuffer(GL15.GL_ARRAY_BUFFER,arrayBefore);
            OpenGlHelper.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,elementBefore);
            OpenGlHelper.glDeleteBuffers(array);OpenGlHelper.glDeleteBuffers(element);
            GlStateManager.color(1,1,1,1);
        }
    }
    private static java.lang.reflect.Field field(Class<?> type, String name) throws Exception {
        var field = type.getDeclaredField(name); field.setAccessible(true); return field;
    }
    private static void set(Object target, String name, Object value) throws Exception { field(target.getClass(), name).set(target, value); }
    private static float[][] copy(float[][] values) { return Arrays.stream(values).map(float[]::clone).toArray(float[][]::new); }
    private static int[] pixels(java.awt.image.BufferedImage image) { return image.getRGB(0, 0, 800, 800, null, 0, 800); }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
