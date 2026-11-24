import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import myau.platform.GlfwProbeContext;
import myau.render.model.GlaceonModel;
import myau.render.model.GlaceonMesh;
import myau.render.model.PlayerModelScale;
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
import net.minecraft.client.settings.GameSettings;
import net.minecraft.init.*;
import net.minecraft.item.*;
import net.minecraft.network.*;
import net.minecraft.stats.StatFileWriter;
import net.minecraft.util.*;
import net.minecraft.world.*;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;

/** Exercises the production RenderPlayer and held-item path without launching the game. */
public final class CustomModelProbe {
    static final int W=800, H=800;
    static boolean lit;
    static int incomingShade=GL11.GL_FLAT;
    public static void main(String[] args) throws Exception {
        Path out=Path.of(args[0]); Files.createDirectories(out);
        try(var context=new GlfwProbeContext(W,H)) {
            Bootstrap.register();
            var dir=out.resolve("data").toFile(); dir.mkdirs();
            Minecraft mc=new Minecraft(new GameConfiguration(new GameConfiguration.UserInformation(
                    new Session("ModelProbe","00000000-0000-0000-0000-000000000001","0","legacy"),new PropertyMap(),new PropertyMap(),java.net.Proxy.NO_PROXY),
                    new GameConfiguration.DisplayInformation(W,H,false,false),new GameConfiguration.FolderInformation(dir,dir,dir,null),
                    new GameConfiguration.GameInformation(false,"model-probe"),new GameConfiguration.ServerInformation(null,0)));
            mc.gameSettings=new GameSettings();
            if(args.length>1 && args[1].equals("--expect-rejected")) {
                require(GlaceonModel.localModel()==null,"malformed export must fall back before GPU upload");
                GlaceonModel.shutdown();
                require(GL11.glGetError()==0,"fallback GL state");
                System.out.println("Custom model fallback passed: malformed supplied export rejected before GPU upload");
                return;
            }
            var metadata=new IMetadataSerializer();
            metadata.registerMetadataSectionType(new AnimationMetadataSectionSerializer(),AnimationMetadataSection.class);
            metadata.registerMetadataSectionType(new TextureMetadataSectionSerializer(),TextureMetadataSection.class);
            var resources=new SimpleReloadableResourceManager(metadata);
            resources.reloadResourcePack(new DefaultResourcePack(Map.of()));
            set(mc,"mcResourceManager",resources);
            var textures=new TextureManager(resources); set(mc,"renderEngine",textures);
            var atlas=new TextureMap("textures"); textures.loadTexture(TextureMap.locationBlocksTexture,atlas);
            var models=new ModelManager(atlas); models.onResourceManagerReload(resources);
            var items=new RenderItem(textures,models); items.getItemModelMesher().rebuildCache();
            set(mc,"renderItem",items);
            var manager=new RenderManager(textures,items); set(mc,"renderManager",manager);
            set(mc,"itemRenderer",new ItemRenderer(mc));
            var handler=new NetHandlerPlayClient(mc,null,new NetworkManager(EnumPacketDirection.CLIENTBOUND),new GameProfile(UUID.randomUUID(),"ModelProbe"));
            var world=new WorldClient(handler,new WorldSettings(1,WorldSettings.GameType.SURVIVAL,false,false,WorldType.DEFAULT),0,EnumDifficulty.NORMAL,mc.mcProfiler);
            var player=new EntityPlayerSP(mc,world,handler,new StatFileWriter());
            mc.thePlayer=player; mc.theWorld=world; player.setPosition(0,0,0); player.onGround=true;
            manager.cacheActiveRenderInfo(world,null,player,null,mc.gameSettings,1);
            var renderer=new RenderPlayer(manager);
            var normal=renderer.getMainModel();
            require(GlaceonModel.replaces(player,player),"local model selected");
            require(!GlaceonModel.replaces(player,null),"other players excluded");
            require(GlaceonModel.localModelLoaded()==null,"model initially unloaded");
            BufferedImage first=render(renderer,player,0);
            var custom=GlaceonModel.localModelLoaded(); require(custom!=null,"renderer loaded model");
            require(custom.walkClip()!=null && custom.walkClip().roles.length==39,"renderer loaded walk clip");
            require(Arrays.stream(myau.render.model.WalkingAnimation.status()).anyMatch(s->s.contains("selected=1, loaded=1")),"renderer selection recorded");
            for(Item item:new Item[]{null,Items.diamond_sword,Item.getItemFromBlock(Blocks.stone),Items.apple,Items.bow}) {
                player.inventory.mainInventory[0]=item==null?null:new ItemStack(item);
                String name=item==null?"empty":Item.itemRegistry.getNameForObject(item).getResourcePath();
                BufferedImage before=item==null?first:render(renderer,player,0);
                require(custom.isHolding()==(item!=null),"production pose follows current item: "+name);
                ImageIO.write(before,"png",out.resolve(name+"-front.png").toFile());
                player.inventory.armorInventory=new ItemStack[]{new ItemStack(Items.diamond_boots),new ItemStack(Items.diamond_leggings),new ItemStack(Items.diamond_chestplate),new ItemStack(Items.diamond_helmet)};
                BufferedImage armored=render(renderer,player,0);
                require(Arrays.equals(before.getRGB(0,0,W,H,null,0,W),armored.getRGB(0,0,W,H,null,0,W)),"equipped armor hidden: "+name);
                player.inventory.armorInventory=new ItemStack[4];
                ImageIO.write(render(renderer,player,55),"png",out.resolve(name+"-side.png").toFile());
                require(renderer.getMainModel()==normal,"model restored after drawing");
                require(GL11.glGetError()==0,"GL error after "+name);
            }
            player.inventory.mainInventory[0]=null;
            BufferedImage bodyBefore=render(renderer,player,0);
            require(!custom.isHolding(),"clearing item returns to neutral pose");
            player.inventory.mainInventory[0]=new ItemStack(Items.diamond_sword);
            BufferedImage swordBefore=render(renderer,player,0);
            Path pack=out.resolve("test-pack"), replacement=pack.resolve("assets/minecraft/textures/items/diamond_sword.png");
            Files.createDirectories(replacement.getParent());
            BufferedImage sword=ImageIO.read(CustomModelProbe.class.getResourceAsStream("/assets/minecraft/textures/items/diamond_sword.png"));
            for(int y=0;y<sword.getHeight();y++)for(int x=0;x<sword.getWidth();x++)
                sword.setRGB(x,y,(sword.getRGB(x,y)&0xff000000)|0xff00ff);
            ImageIO.write(sword,"png",replacement.toFile());
            resources.reloadResourcePack(new FolderResourcePack(pack.toFile()));
            models.onResourceManagerReload(resources);items.getItemModelMesher().rebuildCache();
            BufferedImage swordAfter=render(renderer,player,0);
            require(!Arrays.equals(swordBefore.getRGB(0,0,W,H,null,0,W),swordAfter.getRGB(0,0,W,H,null,0,W)),"loaded resource-pack item texture is used");
            player.inventory.mainInventory[0]=null;
            BufferedImage bodyAfter=render(renderer,player,0);
            require(Arrays.equals(bodyBefore.getRGB(0,0,W,H,null,0,W),bodyAfter.getRGB(0,0,W,H,null,0,W)),"resource reload preserves custom character textures");
            // Milestone B: production head path via entity head angles through RenderPlayer.
            setHead(player,0,0);
            BufferedImage headNeutral=render(renderer,player,0);
            setHead(player,60,0);
            BufferedImage headLeft=render(renderer,player,0);
            ImageIO.write(headLeft,"png",out.resolve("head-left.png").toFile());
            require(!Arrays.equals(headNeutral.getRGB(0,0,W,H,null,0,W),headLeft.getRGB(0,0,W,H,null,0,W)),"head look changes production pixels");
            setHead(player,-60,0);
            BufferedImage headRight=render(renderer,player,0);
            ImageIO.write(headRight,"png",out.resolve("head-right.png").toFile());
            require(!Arrays.equals(headLeft.getRGB(0,0,W,H,null,0,W),headRight.getRGB(0,0,W,H,null,0,W)),"left/right head looks differ");
            setHead(player,0,-30);
            BufferedImage headUp=render(renderer,player,0);
            ImageIO.write(headUp,"png",out.resolve("head-up.png").toFile());
            require(!Arrays.equals(headNeutral.getRGB(0,0,W,H,null,0,W),headUp.getRGB(0,0,W,H,null,0,W)),"head pitch changes production pixels");
            setHead(player,0,0);
            BufferedImage headBack=render(renderer,player,0);
            require(Arrays.equals(headNeutral.getRGB(0,0,W,H,null,0,W),headBack.getRGB(0,0,W,H,null,0,W)),"head returns to neutral without stale pose");
            setHead(player,60,0);
            player.inventory.mainInventory[0]=new ItemStack(Items.diamond_sword);
            BufferedImage headHeld=render(renderer,player,0);
            ImageIO.write(headHeld,"png",out.resolve("head-held.png").toFile());
            require(custom.isHolding(),"held head look keeps grip selection");
            player.inventory.mainInventory[0]=null;
            setHead(player,0,0);
            BufferedImage headCleared=render(renderer,player,0);
            require(!custom.isHolding(),"clearing item under head pose returns to neutral arms");
            require(Arrays.equals(headNeutral.getRGB(0,0,W,H,null,0,W),headCleared.getRGB(0,0,W,H,null,0,W)),"cleared head pose returns to neutral");
            // Milestone C: production action layer through RenderPlayer.
            setHead(player,0,0);
            player.clearItemInUse();
            player.inventory.mainInventory[0]=null;
            BufferedImage actionNeutral=render(renderer,player,0);
            player.prevRenderYawOffset=180; player.renderYawOffset=180;
            BufferedImage backwardFacing=render(renderer,player,0);
            require(Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),backwardFacing.getRGB(0,0,W,H,null,0,W)),"custom facing ignores vanilla travel-facing yaw");
            player.prevRenderYawOffset=0; player.renderYawOffset=0;
            player.ticksExisted++; player.prevPosX=player.posX; player.prevPosZ=player.posZ-.215;
            player.limbSwing=1.5f; player.limbSwingAmount=1f; player.prevLimbSwingAmount=1f;
            BufferedImage locomotionWalk=render(renderer,player,0);
            ImageIO.write(locomotionWalk,"png",out.resolve("locomotion-walk.png").toFile());
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),locomotionWalk.getRGB(0,0,W,H,null,0,W)),"world walk changes pixels");
            player.setSprinting(true); player.ticksExisted++; player.prevPosZ=player.posZ-.28;
            BufferedImage locomotionSprint=render(renderer,player,0);
            ImageIO.write(locomotionSprint,"png",out.resolve("locomotion-sprint.png").toFile());
            require(!Arrays.equals(locomotionWalk.getRGB(0,0,W,H,null,0,W),locomotionSprint.getRGB(0,0,W,H,null,0,W)),"world sprint differs from walk");
            player.setSprinting(false);
            player.ticksExisted++; player.prevPosZ=player.posZ+.215;
            ImageIO.write(render(renderer,player,0),"png",out.resolve("locomotion-backward.png").toFile());
            ImageIO.write(render(renderer,player,90),"png",out.resolve("locomotion-backward-side.png").toFile());
            player.ticksExisted++; player.prevPosZ=player.posZ;
            player.limbSwing=0; player.limbSwingAmount=0; player.prevLimbSwingAmount=0;
            player.movementInput = new net.minecraft.util.MovementInput(); player.movementInput.sneak=true;
            BufferedImage locomotionSneak=render(renderer,player,0);
            ImageIO.write(locomotionSneak,"png",out.resolve("locomotion-sneak.png").toFile());
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),locomotionSneak.getRGB(0,0,W,H,null,0,W)),"stationary world sneak changes pixels");
            player.movementInput.sneak=false;
            player.onGround=false; player.motionY=.3;
            BufferedImage locomotionJump=render(renderer,player,0);
            ImageIO.write(locomotionJump,"png",out.resolve("locomotion-jump.png").toFile());
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),locomotionJump.getRGB(0,0,W,H,null,0,W)),"stationary world jump changes pixels");
            player.onGround=true; player.ticksExisted+=1;
            render(renderer,player,0); player.ticksExisted+=5;
            BufferedImage locomotionStop=render(renderer,player,0);
            require(Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),locomotionStop.getRGB(0,0,W,H,null,0,W)),"world landing returns to neutral");

            player.ticksExisted++;player.prevPosX=player.posX;player.prevPosZ=player.posZ-.215;
            myau.render.model.WalkingAnimation.tick(player);
            myau.render.model.WalkingAnimation.frame(mc,1,.15f,10001);
            myau.render.model.WalkingAnimation.frame(mc,1,.03f,10002);
            var walkPublished=myau.render.model.WalkingAnimation.pose(player);
            require(walkPublished!=null&&walkPublished.weight==1,"world tick and frame publish imported walk");
            float[] publishedBefore=walkPublished.rotations.clone();
            ImageIO.write(render(renderer,player,0),"png",out.resolve("mixamo-walk-front.png").toFile());
            ImageIO.write(render(renderer,player,90),"png",out.resolve("mixamo-walk-side.png").toFile());
            require(Arrays.equals(publishedBefore,walkPublished.rotations)&&walkPublished.weight==1,"draw passes do not advance walking state");
            player.ticksExisted++;player.prevPosZ=player.posZ;
            myau.render.model.WalkingAnimation.tick(player);
            myau.render.model.WalkingAnimation.frame(mc,1,.15f,10003);
            myau.render.model.WalkingAnimation.frame(mc,1,.03f,10004);
            require(walkPublished.weight==1&&"idle".equals(myau.render.model.WalkingAnimation.selectedClip()),"world stop blends to the idle clip");
            myau.render.model.WalkingAnimation.reset();
            require(myau.render.model.WalkingAnimation.pose(player)==null,"walking state releases entity on reset");
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.IDLE,"production idle before actions");
            ImageIO.write(actionNeutral,"png",out.resolve("action-neutral.png").toFile());
            // Sustained item use (actual EntityPlayer use progress).
            ItemStack swordStack=new ItemStack(Items.diamond_sword);
            player.inventory.mainInventory[0]=swordStack;
            player.setItemInUse(swordStack,swordStack.getMaxItemUseDuration());
            setUseCount(player,swordStack.getMaxItemUseDuration()-10);
            BufferedImage blockFrame=render(renderer,player,0);
            ImageIO.write(blockFrame,"png",out.resolve("action-block.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BLOCK,"sword block held");
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),blockFrame.getRGB(0,0,W,H,null,0,W)),"block changes production pixels");
            require(GL11.glGetError()==0,"GL error after block");
            player.clearItemInUse();
            ItemStack appleStack=new ItemStack(Items.apple);
            player.inventory.mainInventory[0]=appleStack;
            player.setItemInUse(appleStack,appleStack.getMaxItemUseDuration());
            setUseCount(player,16);
            BufferedImage eatFrame=render(renderer,player,0);
            ImageIO.write(eatFrame,"png",out.resolve("action-eat.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.EAT,"eat progress");
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),eatFrame.getRGB(0,0,W,H,null,0,W)),"eat changes production pixels");
            player.clearItemInUse();
            ItemStack potionStack=new ItemStack(Items.potionitem);
            player.inventory.mainInventory[0]=potionStack;
            player.setItemInUse(potionStack,potionStack.getMaxItemUseDuration());
            setUseCount(player,16);
            BufferedImage drinkFrame=render(renderer,player,0);
            ImageIO.write(drinkFrame,"png",out.resolve("action-drink.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.DRINK,"drink progress");
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),drinkFrame.getRGB(0,0,W,H,null,0,W)),"drink changes production pixels");
            require(!Arrays.equals(eatFrame.getRGB(0,0,W,H,null,0,W),drinkFrame.getRGB(0,0,W,H,null,0,W)),"eat and drink poses differ");
            // Eat hand follows the mouth under head look (front + side).
            player.clearItemInUse();
            ItemStack appleLookStack=new ItemStack(Items.apple);
            player.inventory.mainInventory[0]=appleLookStack;
            player.setItemInUse(appleLookStack,appleLookStack.getMaxItemUseDuration());
            setUseCount(player,16);
            setHead(player,0,30);
            BufferedImage eatLook=render(renderer,player,0);
            ImageIO.write(eatLook,"png",out.resolve("action-eat-look.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.EAT,"eat under head look");
            require(!Arrays.equals(eatFrame.getRGB(0,0,W,H,null,0,W),eatLook.getRGB(0,0,W,H,null,0,W)),"eat hand follows head look");
            setHead(player,0,0);
            player.clearItemInUse();
            ItemStack bowStack=new ItemStack(Items.bow);
            player.inventory.mainInventory[0]=bowStack;
            player.setItemInUse(bowStack,bowStack.getMaxItemUseDuration());
            setUseCount(player,bowStack.getMaxItemUseDuration()-2);
            BufferedImage bowEarly=render(renderer,player,0);
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BOW_DRAW,"bow early draw");
            setUseCount(player,bowStack.getMaxItemUseDuration()-20);
            BufferedImage bowFull=render(renderer,player,0);
            ImageIO.write(bowFull,"png",out.resolve("action-bow-full.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BOW_DRAW,"bow full draw");
            require(!Arrays.equals(bowEarly.getRGB(0,0,W,H,null,0,W),bowFull.getRGB(0,0,W,H,null,0,W)),"native bow pull stages differ with draw");
            require(GL11.glGetError()==0,"GL error after bow draw");
            // Bow aim follows production head look (front + side).
            setHead(player,60,20);
            BufferedImage bowLook=render(renderer,player,0);
            ImageIO.write(bowLook,"png",out.resolve("action-bow-look.png").toFile());
            BufferedImage bowLookSide=render(renderer,player,55);
            ImageIO.write(bowLookSide,"png",out.resolve("action-bow-look-side.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BOW_DRAW,"bow draw under head look");
            require(!Arrays.equals(bowFull.getRGB(0,0,W,H,null,0,W),bowLook.getRGB(0,0,W,H,null,0,W)),"bow aim changes with head look");
            setHead(player,0,0);
            player.clearItemInUse();
            myau.render.model.GlaceonModel.onBowStopped(player);
            player.ticksExisted+=1;
            BufferedImage releaseFrame=render(renderer,player,0);
            ImageIO.write(releaseFrame,"png",out.resolve("action-bow-release.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BOW_RELEASE,"bow release recoil");
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),releaseFrame.getRGB(0,0,W,H,null,0,W)),"release changes production pixels");
            // Draw -> release continuity: a partial-draw release starts
            // from that draw pose (not a fixed full-draw pose) and
            // follows through toward neutral.
            ItemStack partialBow=new ItemStack(Items.bow);
            player.inventory.mainInventory[0]=partialBow;
            player.setItemInUse(partialBow,partialBow.getMaxItemUseDuration());
            setUseCount(player,partialBow.getMaxItemUseDuration()-8);
            BufferedImage partialDraw=render(renderer,player,0);
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BOW_DRAW,"partial draw before release");
            player.clearItemInUse();
            myau.render.model.GlaceonModel.onBowStopped(player,partialBow,0,0.4f);
            BufferedImage releaseStart=render(renderer,player,0);
            ImageIO.write(releaseStart,"png",out.resolve("action-bow-release-start.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BOW_RELEASE,"partial-draw release starts");
            player.ticksExisted+=2;
            BufferedImage releaseMid=render(renderer,player,0);
            ImageIO.write(releaseMid,"png",out.resolve("action-bow-release-mid.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BOW_RELEASE,"partial-draw release mid");
            require(!Arrays.equals(releaseStart.getRGB(0,0,W,H,null,0,W),releaseMid.getRGB(0,0,W,H,null,0,W)),"release follows through from its start");
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),releaseStart.getRGB(0,0,W,H,null,0,W)),"release start differs from neutral");
            player.ticksExisted+=myau.render.model.GlaceonAction.BOW_RELEASE_TICKS;
            BufferedImage releaseDone=render(renderer,player,0);
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.IDLE,"release expires without sticking");
            player.inventory.mainInventory[0]=null;
            // Swing (actual swingItem/updateArmSwingProgress path).
            player.inventory.mainInventory[0]=new ItemStack(Items.diamond_sword);
            player.swingItem();
            setSwingProgress(player,3,0.5f);
            BufferedImage swingFrame=render(renderer,player,0);
            ImageIO.write(swingFrame,"png",out.resolve("action-swing.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.SWING,"mid-swing kind");
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),swingFrame.getRGB(0,0,W,H,null,0,W)),"swing changes production pixels");
            // Block breaking (controller isHittingBlock + swing phase).
            var breakController=new net.minecraft.client.multiplayer.PlayerControllerMP(mc,handler);
            set(mc,"playerController",breakController);
            setField(net.minecraft.client.multiplayer.PlayerControllerMP.class,breakController,"isHittingBlock",true);
            setField(net.minecraft.client.multiplayer.PlayerControllerMP.class,breakController,"curBlockDamageMP",0.5f);
            player.inventory.mainInventory[0]=new ItemStack(Items.diamond_pickaxe);
            player.swingItem();
            setSwingProgress(player,3,0.5f);
            BufferedImage breakFrame=render(renderer,player,0);
            ImageIO.write(breakFrame,"png",out.resolve("action-break.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.BREAK,"breaking kind");
            require(!Arrays.equals(swingFrame.getRGB(0,0,W,H,null,0,W),breakFrame.getRGB(0,0,W,H,null,0,W)),"break pose differs from swing");
            set(mc,"playerController",null);
            player.isSwingInProgress=false;player.swingProgress=0f;player.prevSwingProgress=0f;
            // Placement transient (hook + swing phase).
            player.inventory.mainInventory[0]=new ItemStack(Item.getItemFromBlock(Blocks.stone));
            myau.render.model.GlaceonModel.onPlace(player);
            player.swingItem();
            setSwingProgress(player,3,0.55f);
            BufferedImage placeFrame=render(renderer,player,0);
            ImageIO.write(placeFrame,"png",out.resolve("action-place.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.PLACE,"place kind");
            require(!Arrays.equals(swingFrame.getRGB(0,0,W,H,null,0,W),placeFrame.getRGB(0,0,W,H,null,0,W)),"place pose differs from swing");
            player.isSwingInProgress=false;player.swingProgress=0f;player.prevSwingProgress=0f;
            // Throwable transient (hook; vanilla has no use state for it).
            player.inventory.mainInventory[0]=new ItemStack(Items.snowball);
            myau.render.model.GlaceonModel.onThrowableUse(player);
            player.ticksExisted+=3;
            BufferedImage throwFrame=render(renderer,player,0);
            ImageIO.write(throwFrame,"png",out.resolve("action-throw.png").toFile());
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.THROW,"throw kind");
            require(!Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),throwFrame.getRGB(0,0,W,H,null,0,W)),"throw changes production pixels");
            require(GL11.glGetError()==0,"GL error after throw");
            player.ticksExisted+=myau.render.model.GlaceonAction.THROW_TICKS;
            BufferedImage throwDone=render(renderer,player,0);
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.IDLE,"throw expires without sticking");
            // Item switch truncates a transient.
            player.inventory.mainInventory[0]=new ItemStack(Items.snowball);
            myau.render.model.GlaceonModel.onThrowableUse(player);
            player.inventory.mainInventory[0]=new ItemStack(Items.diamond_sword);
            BufferedImage switched=render(renderer,player,0);
            require(custom.getLastActionKind()!=myau.render.model.GlaceonAction.Kind.THROW,"item switch cancels throw");
            // Every action family renders through production without GL errors (explicit sweep).
            verifyActionSweep(renderer,player);
            // Held->empty returns to A neutral/grip.
            player.clearItemInUse();
            player.inventory.mainInventory[0]=null;
            custom.clearTransients();
            setHead(player,0,0);
            BufferedImage actionCleared=render(renderer,player,0);
            require(!custom.isHolding(),"held->empty returns to neutral after actions");
            require(custom.getLastActionKind()==myau.render.model.GlaceonAction.Kind.IDLE,"cleared actions return to idle");
            require(Arrays.equals(actionNeutral.getRGB(0,0,W,H,null,0,W),actionCleared.getRGB(0,0,W,H,null,0,W)),"actions return to neutral after clear");
            lit=true;
            BufferedImage flatInput=render(renderer,player,0);
            ImageIO.write(flatInput,"png",out.resolve("lit-flat-input.png").toFile());
            incomingShade=GL11.GL_SMOOTH;
            BufferedImage smoothInput=render(renderer,player,0);
            ImageIO.write(smoothInput,"png",out.resolve("lit-smooth-input.png").toFile());
            require(Arrays.equals(flatInput.getRGB(0,0,W,H,null,0,W),smoothInput.getRGB(0,0,W,H,null,0,W)),"custom lighting must not inherit Minecraft's flat shading");
            verifyScale(custom);
            verifyClientArrays(custom);
            custom.renderPreviewItem(new ItemStack(Items.diamond_sword),items);
            require(custom.isHolding(),"preview item selects grip");
            custom.renderPreviewItem(null,items);
            require(!custom.isHolding(),"preview empty item selects neutral");
            custom.close();
            int sentinel=GLAllocation.generateDisplayLists(16);
            try {
                for(int i=0;i<16;i++){GL11.glNewList(sentinel+i,GL11.GL_COMPILE);GL11.glEndList();}
                custom.close();
                for(int i=0;i<16;i++)require(GL11.glIsList(sentinel+i),"repeated close must preserve reused GL resources");
            } finally {GLAllocation.deleteDisplayLists(sentinel,16);}
            GlaceonModel.shutdown(); require(GL11.glGetError()==0,"GL cleanup");
            require(GlaceonModel.localModel()!=null,"model can be recreated after cleanup");
            GlaceonModel.shutdown();
            System.out.println("Custom model probe passed: actual items, hidden armor, restored model, cleanup/recreation; "+GL11.glGetString(GL11.GL_RENDERER));
        }
    }
    static void verifyScale(GlaceonModel custom)throws Exception {
        float original=PlayerModelScale.get();
        var mesh=GlaceonMesh.load(Path.of(System.getProperty("myau.projectDir","."),"Assets/custom-models/glaceon-prepared"));
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.pushMatrix();
        try {
            PlayerModelScale.set(1);
            float[] base=pawMatrix(custom);
            PlayerModelScale.set(1.6f);
            float[] scaled=pawMatrix(custom);
            for(int i=0;i<12;i++)require(Math.abs(base[i]-scaled[i])<.00001,"scale must not resize/rotate held items");
            require(Math.abs(scaled[12]-base[12]-mesh.paw.m30*.6f)<.00001,"paw X follows larger body");
            require(Math.abs(scaled[13]-base[13]-(mesh.paw.m31-GlaceonMesh.GROUND_Y)*.6f)<.00001,"paw Y scales around feet");
            require(Math.abs(scaled[14]-base[14]-mesh.paw.m32*.6f)<.00001,"paw Z follows larger body");
        } finally {PlayerModelScale.set(original);GlStateManager.popMatrix();}
    }
    static void verifyClientArrays(GlaceonModel custom) {
        int arrayBefore=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int elementBefore=GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
        int textureBefore=GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        int array=OpenGlHelper.glGenBuffers(),element=OpenGlHelper.glGenBuffers();
        try {
            OpenGlHelper.glBindBuffer(GL15.GL_ARRAY_BUFFER,array);
            OpenGlHelper.glBufferData(GL15.GL_ARRAY_BUFFER,1_048_576L,GL15.GL_STATIC_DRAW);
            OpenGlHelper.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,element);
            OpenGlHelper.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER,262_144L,GL15.GL_STATIC_DRAW);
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
            custom.render(null,0,0,0,0,0,.0625f);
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
        }
    }
    static float[] pawMatrix(GlaceonModel custom) {
        GlStateManager.loadIdentity();custom.applyPawTransform();
        var buffer=BufferUtils.createFloatBuffer(16);GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX,buffer);
        float[] values=new float[16];buffer.get(values);return values;
    }
    static BufferedImage render(RenderPlayer renderer,EntityPlayerSP player,float angle) throws Exception {
        GL11.glViewport(0,0,W,H);
        GL11.glClearColor(.13f,.15f,.18f,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);GlStateManager.loadIdentity();GL11.glOrtho(-1.5,1.5,-.2,2.8,-10,10);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();
        GlStateManager.rotate(8,1,0,0);GlStateManager.rotate(angle,0,1,0);
        GlStateManager.enableDepth();GlStateManager.enableTexture2D();GlStateManager.disableLighting();GlStateManager.color(1,1,1,1);
        if(lit)RenderHelper.enableStandardItemLighting();
        GlStateManager.shadeModel(incomingShade);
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
        require(GL11.glGetInteger(GL11.GL_SHADE_MODEL)==incomingShade,"restore incoming shading mode");
        var bytes=BufferUtils.createByteBuffer(W*H*4);GL11.glReadPixels(0,0,W,H,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,bytes);
        var image=new BufferedImage(W,H,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<H;y++)for(int x=0;x<W;x++) {
            int i=((H-1-y)*W+x)*4;
            image.setRGB(x,y,((bytes.get(i+3)&255)<<24)|((bytes.get(i)&255)<<16)|((bytes.get(i+1)&255)<<8)|(bytes.get(i+2)&255));
        }
        int visible=0;
        int background=image.getRGB(0,0);
        for(int y=0;y<H;y++)for(int x=0;x<W;x++)if(image.getRGB(x,y)!=background)visible++;
        require(visible>30_000,"model silhouette is missing or too small: "+visible+" pixels");
        return image;
    }
    static void setHead(EntityPlayerSP player,float yaw,float pitch){
        player.prevRotationYawHead=yaw;player.rotationYawHead=yaw;
        player.prevRenderYawOffset=0;player.renderYawOffset=0;
        player.prevRotationPitch=pitch;player.rotationPitch=pitch;
    }
    static void set(Object o,String name,Object value)throws Exception {Field f=Minecraft.class.getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
    static void setUseCount(EntityPlayerSP player,int remaining)throws Exception {
        Field f=net.minecraft.entity.player.EntityPlayer.class.getDeclaredField("itemInUseCount");
        f.setAccessible(true);f.setInt(player,remaining);
    }
    static void setSwingProgress(EntityPlayerSP player,int intProgress,float progress)throws Exception {
        Field intField=net.minecraft.entity.EntityLivingBase.class.getDeclaredField("swingProgressInt");
        intField.setAccessible(true);intField.setInt(player,intProgress);
        player.isSwingInProgress=true;player.prevSwingProgress=progress;player.swingProgress=progress;
    }
    static void setField(Class<?> type,Object o,String name,Object value)throws Exception {
        Field f=type.getDeclaredField(name);f.setAccessible(true);
        if(value instanceof Boolean) f.setBoolean(o,(Boolean)value);
        else if(value instanceof Float) f.setFloat(o,(Float)value);
        else f.set(o,value);
    }
    static void verifyActionSweep(RenderPlayer renderer,EntityPlayerSP player) {
        // Every production action family skins through real GL with a
        // normalized paw basis (native item size) and no GL error.
        GlaceonModel custom=GlaceonModel.localModel();
        for(myau.render.model.GlaceonAction.Kind kind:myau.render.model.GlaceonAction.Kind.values()) {
            custom.setHolding(true);
            custom.setPreviewPose(kind,0.5f,0f);
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();
            custom.render(null,0,0,0,0,0,0.0625f);
            float[] paw=pawMatrix(custom);
            double basis=Math.sqrt((double)paw[0]*paw[0]+paw[1]*paw[1]+paw[2]*paw[2]);
            require(Math.abs(basis-1)<0.01,"normalized paw basis for "+kind+": "+basis);
            require(GL11.glGetError()==0,"GL error during action sweep "+kind);
        }
        custom.clearPreviewPose();
        custom.setHolding(player.getHeldItem()!=null);
    }
    static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
