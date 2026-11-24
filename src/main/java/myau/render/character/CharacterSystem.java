package myau.render.character;

import myau.render.model.PlayerModelScale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.init.Items;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSword;
import net.minecraft.entity.EntityLivingBase;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/** Runtime owner for the local player's generic glTF character. */
public final class CharacterSystem {
    private static boolean enabled;
    private static Path assetDir() { return Path.of(System.getProperty("myau.projectDir","."),"Assets/custom-models/pulchra-prepared"); }
    private static final CharacterConfig CONFIG=new CharacterConfig();
    private static final AtomicLong EVENTS=new AtomicLong();
    private static CharacterAsset asset;
    private static boolean assetAttempted, modelAttempted;
    private static CharacterController controller;
    private static CharacterModel model;
    private static EntityPlayer owner;
    private static long frameId;
    private static long previousNanos;
    private static String status="not loaded";

    private CharacterSystem() { }
    /** Set by the startup flag or the explicit no-world model test entry points. */
    public static void configureStartup(boolean customModels) { enabled=customModels; }
    public static boolean enabled() { return enabled; }
    public static CharacterConfig config() { return CONFIG; }
    public static CharacterModel model() {
        if(!enabled) return null;
        if(model!=null) return model;
        if(modelAttempted) return null;
        modelAttempted=true;
        try {
            CharacterAsset a=asset();
            model=new CharacterModel(a,controller());
            CONFIG.scaleMultiplier(PlayerModelScale.get()/PlayerModelScale.DEFAULT);
            status="ready: "+assetDir();
            return model;
        } catch (Exception failure) {
            status="unavailable: "+failure.getMessage();
            return null;
        }
    }
    private static CharacterAsset asset() throws IOException {
        if(!enabled) throw new IOException("Custom models disabled; start with --custom-models");
        if(asset==null) {
            if(assetAttempted) throw new IOException(status);
            assetAttempted=true;
            asset=CharacterAsset.load(assetDir());
        }
        return asset;
    }
    private static CharacterController controller() throws IOException {
        if(controller==null) controller=new CharacterController(asset(),CONFIG);
        return controller;
    }
    public static Set<String> clipIds() { try { return asset().clips.keySet(); } catch(IOException e) { status="unavailable: "+e.getMessage(); return Set.of(); } }
    public static Set<String> actionClipIds() { return clipIds().stream().filter(CharacterController::isActionClip).collect(java.util.stream.Collectors.toUnmodifiableSet()); }
    public static Set<String> movementClipIds() { return clipIds().stream().filter(id->!CharacterController.isActionClip(id)).collect(java.util.stream.Collectors.toUnmodifiableSet()); }
    public static boolean hasClip(String id) { return clipIds().contains(id); }
    public static void tick(EntityPlayerSP player) {
        if(!enabled) return;
        try {
            Minecraft mc=Minecraft.getMinecraft();
            if(mc==null||player==null||player!=mc.thePlayer||player.worldObj==null||player.worldObj!=mc.theWorld) { reset(); return; }
            if(player.isDead) { reset(); return; }
            CharacterController c=controller();
            if(owner!=player) { c.reset(); owner=player; }
            boolean paused=mc!=null&&mc.isGamePaused();
            boolean breaking=mc!=null&&mc.playerController!=null&&mc.playerController.getIsHittingBlock();
            c.tick(new CharacterController.Snapshot(player.worldObj,player,player.ticksExisted,player.posX,player.posZ,
                    player.rotationYaw,(float)player.motionY,player.onGround&&!player.isRiding(),player.isSprinting(),player.isSneaking(),
                    player.isSwingInProgress&&isSword(player.getHeldItem()),paused,player.isDead,player.inventory.currentItem,player.getHeldItem(),player.isBlocking(),breaking));
        } catch(Exception e) { status="unavailable: "+e.getMessage(); }
    }
    public static void frame(Minecraft mc,float partial) {
        if(!enabled) return;
        if(mc==null||mc.thePlayer==null||mc.theWorld==null) { reset(); return; }
        try {
            CharacterController c=controller();
            long now=System.nanoTime(); float elapsed=previousNanos==0?0:(float)((now-previousNanos)*1e-9);
            previousNanos=now;
            CONFIG.scaleMultiplier(PlayerModelScale.get()/PlayerModelScale.DEFAULT);
            c.frame(++frameId,partial,Math.max(0,elapsed),0,0,mc.isGamePaused());
        } catch(Exception e) { status="unavailable: "+e.getMessage(); }
    }
    public static void onSwing(EntityLivingBase entity) {
        if(!enabled) return;
        if(!(entity instanceof EntityPlayerSP player)||owner!=player||controller==null) return;
        ItemStack held=player.getHeldItem();
        if(controller.isActionActive("place")||controller.isActionActive("throw")||controller.isActionActive("block")||controller.isActionActive("break"))return;
        if(isSword(held)) controller.startSword(EVENTS.incrementAndGet(),player,player.inventory.currentItem,held);
        else controller.trigger("swing",EVENTS.incrementAndGet(),player,player.inventory.currentItem,held,false);
    }
    public static void onPlace(EntityPlayer player,ItemStack stack,int slot) { onPlace(player,stack,slot,false); }
    public static void onPlace(EntityPlayer player,ItemStack stack,int slot,boolean consumedLast) {
        if(!enabled||player==null||controller==null||owner!=player) return;
        controller.trigger("place",EVENTS.incrementAndGet(),player,slot,stack,consumedLast);
    }
    public static boolean isThrowableUse(Item item,int metadata,boolean creative) {
        return item==Items.snowball||item==Items.egg||item==Items.experience_bottle
                ||(item==Items.ender_pearl&&!creative)||(item==Items.potionitem&&ItemPotion.isSplash(metadata));
    }
    private static boolean isSword(ItemStack stack) { return stack!=null&&stack.getItem() instanceof ItemSword; }
    public static void onThrowableUse(EntityPlayer player,ItemStack stack,int slot) {
        if(!enabled||player==null||controller==null||owner!=player||stack==null) return;
        controller.trigger("throw",EVENTS.incrementAndGet(),player,slot,stack,false);
    }
    public static void onThrowableUse(EntityPlayer player,ItemStack stack,int slot,boolean consumedLast) {
        if(!enabled||player==null||controller==null||owner!=player||stack==null) return;
        controller.trigger("throw",EVENTS.incrementAndGet(),player,slot,stack,consumedLast);
    }
    public static void reset() {
        if(controller!=null) controller.reset();
        owner=null; previousNanos=0; frameId++;
        if(model!=null) model.resetPoseState();
    }
    public static void shutdown() {
        if(model!=null) { model.close(); model=null; }
        reset(); controller=null; asset=null; assetAttempted=modelAttempted=false; status="not loaded";
    }
    static CharacterController controllerFor(EntityPlayer player) {
        if(!enabled) return null;
        try { if(owner!=player) { owner=player; controller().reset(); } return controller(); }
        catch(IOException e) { status="unavailable: "+e.getMessage(); return null; }
    }
    public static String currentBaseClip() { if(!enabled) return "disabled"; try { return controller().currentBaseClip(); } catch(IOException e) { return "unavailable"; } }
    public static void baseClip(String clip) {
        if(clip==null||clip.equals("auto")) { CONFIG.baseClip("auto"); if(controller!=null)controller.baseClip("auto"); return; }
        if(!hasClip(clip)) throw new IllegalArgumentException("Unknown character clip: "+clip);
        CONFIG.baseClip(clip); try { controller().baseClip(clip); } catch(IOException e) { throw new IllegalStateException(e); }
    }
    public static String status() {
        if(!enabled) return "disabled; start with --custom-models";
        if(asset==null&&!assetAttempted) try { asset(); controller(); status="asset ready; model not initialized"; }
        catch(Exception failure) { status="unavailable: "+failure.getMessage(); }
        if(model!=null)return "model ready: "+assetDir();
        return status;
    }
    static CharacterController.ActionEvent lastActionEvent(EntityPlayer player) {
        CharacterController c=owner==player?controller:null; return c==null?null:c.lastActionEvent();
    }
}
