package myau.render.model;

import java.util.IdentityHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;

/** Local character temporal state; rendering only reads the last published pose. */
public final class WalkingAnimation {
    private static final IdentityHashMap<EntityPlayerSP,WalkAnimationState> states=new IdentityHashMap<>();
    private static Object world;
    private static long lastNanos,frame;
    private static String tickReason="no player update", movingReason="no moving update";
    private static GlaceonAction.Kind renderAction, movingRenderAction;
    private static boolean renderClip, movingRenderClip;
    private static int movingTick=-1, renderTick=-1, movingRenderTick=-1;
    private static float movingWeight;
    private static boolean moving;
    private static long renderCalls, localCalls, selectedCalls, loadedCalls;
    private static int lastModelId;
    private static Class<?> lastRendererClass;
    private WalkingAnimation() { }
    public static void playerRendererCalled(Class<?> renderer,boolean local) {renderCalls++;if(local){localCalls++;lastRendererClass=renderer;}}
    public static void playerRendererSelected(GlaceonModel model) {selectedCalls++;if(model!=null){loadedCalls++;lastModelId=System.identityHashCode(model);}}
    private static String modelDiagnostics() {return "calls="+renderCalls+", local="+localCalls+", selected="+selectedCalls+", loaded="+loadedCalls+", modelId="+lastModelId;}
    public static void reset() {states.clear();world=null;lastNanos=0;tickReason="no player update";movingReason="no moving update";renderAction=movingRenderAction=null;movingTick=renderTick=movingRenderTick=-1;movingWeight=0;moving=false;}
    public static void tick(EntityPlayerSP player) {
        Minecraft mc=Minecraft.getMinecraft();
        GlaceonModel model=GlaceonModel.localModelLoaded();
        double dx=player.posX-player.prevPosX,dz=player.posZ-player.prevPosZ,distance=Math.hypot(dx,dz);
        moving=distance>AnimationConfig.STOP_DISTANCE;
        if(mc==null||player!=mc.thePlayer||player.worldObj!=mc.theWorld||model==null) {
            recordTick(player, mc==null?"no client":player!=mc.thePlayer?"not local player":player.worldObj!=mc.theWorld?"world mismatch":"model not loaded");return;
        }
        AnimationClipLibrary library=model.clips();
        if(library==null||library.isEmpty()) {
            // No clips: keep the procedural locomotion path; the pose stays null.
            recordTick(player,"clip unavailable");return;
        }
        if(world!=player.worldObj||!states.containsKey(player)) {reset();world=player.worldObj;states.put(player,new WalkAnimationState(library));}
        WalkAnimationState state=states.get(player);
        if(player.isDead) {recordTick(player,"dead");states.remove(player);return;}
        boolean airborne=!player.onGround, riding=player.isRiding(), inFluid=player.isInWater()||player.isInLava();
        ClipSelector.Direction dir=ClipSelector.direction(dx,dz,player.rotationYaw);
        String requested=AnimationConfig.clipOverride;
        if(requested!=null&&requested.equalsIgnoreCase("auto")) requested=null;
        if(requested==null) requested=ClipSelector.select(library,moving,player.isSprinting(),player.isSneaking(),
                airborne,riding,inFluid,dir);
        state.select(requested);
        state.tick(distance,model.characterScale());
        recordTick(player, distance>AnimationConfig.RELOCATION_DISTANCE?"relocation":requested==null?"neutral":moving?"moving":"stationary");
    }
    private static void recordTick(EntityPlayerSP player,String reason) {
        tickReason=reason;
        if(moving) {movingReason=reason;movingTick=player.ticksExisted;}
    }
    static void rendered(EntityPlayerSP player, WalkClip.Pose pose, GlaceonAction.Kind action) {
        renderTick=player.ticksExisted;
        renderClip=pose!=null&&pose.weight>0;renderAction=action;
        if(moving) {movingWeight=pose==null?0:pose.weight;movingRenderClip=renderClip;movingRenderAction=action;movingRenderTick=renderTick;}
    }
    public static String[] status() {
        Minecraft mc=Minecraft.getMinecraft();GlaceonModel model=GlaceonModel.localModelLoaded();
        WalkClip clip=model==null?null:model.walkClip();
        EntityPlayerSP player=mc==null?null:mc.thePlayer;WalkClip.Pose pose=player==null?null:pose(player);
        AnimationClipLibrary library=model==null?null:model.clips();
        WalkAnimationState state=player==null||library==null?null:states.get(player);
        org.apache.logging.log4j.Logger log=org.apache.logging.log4j.LogManager.getLogger();
        log.info("Walk diagnostics: loader {}, folder={}, renderer {}", GlaceonModel.loadDiagnostics(), GlaceonModel.attemptedFolder(), modelDiagnostics());
        logClass(log, WalkingAnimation.class);logClass(log, GlaceonModel.class);
        logClass(log, net.minecraft.client.renderer.entity.RenderPlayer.class);
        Class<?> actual=lastRendererClass;
        if(actual!=null) logClass(log,actual);
        var manager=mc==null?null:mc.getRenderManager();
        var current=manager==null||player==null?null:manager.getEntityRenderObject(player);
        if(current!=null) logClass(log,current.getClass());
        String selected;
        if(state==null) selected="none";
        else {
            String name=state.clipName();
            if(name==null) selected="none";
            else {
                var c=library==null?null:library.get(name);
                selected=name+(c==null?"" : " ("+c.category+")");
            }
        }
        return new String[]{"Model load: "+GlaceonModel.loadDiagnostics(),
            "Player renderer: "+modelDiagnostics(),
            "Current player renderer: "+(current==null?"unavailable":current.getClass().getName()),
            "Walk clip roles: "+(clip==null?"unavailable":clip.roles.length)+", published weight: "+(pose==null?"none":String.format(java.util.Locale.ROOT,"%.3f",pose.weight)),
            "Selected clip: "+selected,
            "Walk update: "+tickReason+"; last moving: "+movingReason+" (tick "+movingTick+")",
            "Last world render: "+renderStatus(renderTick,renderClip,renderAction),
            "Last moving render: "+renderStatus(movingRenderTick,movingRenderClip,movingRenderAction)+", weight "+String.format(java.util.Locale.ROOT,"%.3f",movingWeight)};
    }
    private static void logClass(org.apache.logging.log4j.Logger log,Class<?> type) {
        java.security.CodeSource source=type.getProtectionDomain().getCodeSource();
        log.info("Walk diagnostics class {} loader={} source={}",type.getName(),type.getClassLoader(),source==null?"unknown":source.getLocation());
    }
    private static String renderStatus(int tick,boolean selected,GlaceonAction.Kind action) {
        return tick<0?"none":(selected?"clip":"procedural")+", action="+action+" (tick "+tick+")";
    }
    public static boolean forward(double dx,double dz,float yawDegrees) {
        double distance=Math.hypot(dx,dz),yaw=Math.toRadians(yawDegrees);
        return -dx*Math.sin(yaw)+dz*Math.cos(yaw)>=distance*AnimationConfig.FORWARD_ALIGNMENT;
    }
    public static void frame(Minecraft mc,float partial) {
        long now=System.nanoTime();float elapsed=lastNanos==0?0:(float)((now-lastNanos)*1e-9);lastNanos=now;
        frame(mc,partial,elapsed,++frame);
    }
    public static void frame(Minecraft mc,float partial,float elapsed,long frameId) {
        if(mc==null||mc.thePlayer==null||mc.theWorld==null) {reset();return;}
        if(world!=null&&world!=mc.theWorld) {reset();return;}
        WalkAnimationState state=states.get(mc.thePlayer);
        if(state==null) return;
        if(mc.thePlayer.isDead) {states.remove(mc.thePlayer);return;}
        if(mc.isGamePaused()) return;
        state.update(frameId,partial,elapsed);
    }
    public static WalkClip.Pose pose(EntityPlayerSP player) {WalkAnimationState s=states.get(player);return s==null?null:s.pose;}
    /** The clip the local player is currently playing, or null for the neutral stance. */
    public static String selectedClip() {
        Minecraft mc=Minecraft.getMinecraft();EntityPlayerSP player=mc==null?null:mc.thePlayer;
        if(player==null) return null;
        WalkAnimationState s=states.get(player);return s==null?null:s.clipName();
    }
}
