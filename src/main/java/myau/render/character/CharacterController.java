package myau.render.character;

import myau.render.model.WalkClip;

import java.util.Map;

/** CPU-only, per-player animation state. Sampling and skinning never require a GL context. */
public final class CharacterController {
    public record ActionEvent(String kind, long eventId, Object owner, int slot, Object stack, boolean consumedLast) { }
    public record Snapshot(Object world, Object entity, long tick, double x, double z, float yaw,
                           float velocityY, boolean grounded, boolean sprinting, boolean sneaking,
                           boolean attacking, boolean paused, boolean dead, int slot, Object heldStack,
                           boolean blocking,boolean breaking) {
        public Snapshot {
            if (world == null || entity == null || !Double.isFinite(x) || !Double.isFinite(z)
                    || !Float.isFinite(yaw) || !Float.isFinite(velocityY)) throw new IllegalArgumentException("Invalid character snapshot");
        }
    }

    /** Reusable pose arrays are owned by this controller and read-only to callers. */
    public static final class Pose {
        public final float[][] translation, rotation, scale;
        private Pose(int count) { translation = new float[count][3]; rotation = new float[count][4]; scale = new float[count][3]; }
    }

    private final CharacterAsset asset;
    private final CharacterConfig config;
    private final Pose pose, base, outgoingBase, action, renderPose;
    private final float[][] springRotation;
    private final float[][] worldRotation;
    private final float[][] previousSpringWorldRotation;
    private final double[] springVelocity;
    private final boolean[] actionMask;
    private final int[] gripNodes;
    private final float[][] gripRotations;
    private final int[][][] springChains;
    private final float[] qa = new float[4], qb = new float[4];
    private final float[] qx = new float[4], qy = new float[4], qspring = new float[4];
    private final float[] qdelta=new float[4],qinv=new float[4],qtemp=new float[4],qtemp2=new float[4];
    private Snapshot previous, current;
    private long lastFrame = Long.MIN_VALUE;
    private long lastTick = Long.MIN_VALUE;
    private double distancePhase, actionSeconds, clock;
    private String activeAction, requestedClip;
    private String baseClip,outgoingBaseClip;
    private String baseTransitionClip;
    private double baseTransitionUntil,baseTransitionStart;
    private double previousDistancePhase, crouchDistancePhase, previousCrouchDistancePhase;
    private float baseWeight=1f,outgoingBaseWeight,baseStageWeight=1f;
    private long actionEvent = Long.MIN_VALUE;
    private ActionEvent lastActionEvent;
    private float springTarget;
    private double previousPreviewTime=Double.NaN;
    private boolean previewHolding;
    private boolean relocatedThisTick;
    private String previewClip="idle";
    private boolean previousSpringWorldValid;

    public CharacterController(CharacterAsset asset, CharacterConfig config) {
        this.asset = asset; this.config = config;
        int n = asset.nodes.length;
        pose = new Pose(n); base = new Pose(n); outgoingBase=new Pose(n); action = new Pose(n); renderPose = new Pose(n);
        springRotation = new float[n][4]; springVelocity = new double[n];
        worldRotation=new float[n][4];previousSpringWorldRotation=new float[n][4];
        actionMask = new boolean[n];
        for(Map.Entry<String,Integer> role:asset.roles.entrySet())if(isUpperBodyRole(role.getKey())) {
            int root=role.getValue();
            for(int node=0;node<n;node++)for(int p=node;p>=0;p=asset.nodes[p].parent())if(p==root){actionMask[node]=true;break;}
        }
        gripNodes=new int[asset.gripPose.size()];gripRotations=new float[gripNodes.length][4];int gripIndex=0;
        for(Map.Entry<Integer,float[]> e:asset.gripPose.entrySet()){gripNodes[gripIndex]=e.getKey();System.arraycopy(e.getValue(),0,gripRotations[gripIndex],0,4);gripIndex++;}
        springChains=asset.secondaryChains.values().toArray(new int[0][][]);
        requestedClip = "auto";
        resetPose(pose); resetPose(base); resetPose(action); sample("idle",pose,0);
    }

    /** Captures world inputs once per entity tick; duplicate tick calls are harmless. */
    public void tick(Snapshot snapshot) {
        if (snapshot == null) { reset(); return; }
        if (snapshot.world() != (current == null ? null : current.world())
                || snapshot.entity() != (current == null ? null : current.entity())
                || snapshot.dead() || (current != null && snapshot.tick() < current.tick())) reset();
        if(snapshot.dead()) return;
        if (snapshot.tick() == lastTick) return;
        relocatedThisTick=false;
        previous = current;
        current = snapshot;
        lastTick = snapshot.tick();
        previousDistancePhase=distancePhase;
        previousCrouchDistancePhase=crouchDistancePhase;
        if (previous != null && previous.world() == snapshot.world() && previous.entity() == snapshot.entity()) {
            double dx = snapshot.x() - previous.x(), dz = snapshot.z() - previous.z();
            double distance = Math.hypot(dx, dz);
            if (distance <= config.relocationDistance()) distancePhase += distance;
            else {distancePhase = previousDistancePhase = 0;relocatedThisTick=true;}
            double yaw=Math.toRadians(snapshot.yaw());
            double along=-dx*Math.sin(yaw)+dz*Math.cos(yaw), across=dx*Math.cos(yaw)+dz*Math.sin(yaw);
            if(relocatedThisTick)crouchDistancePhase=previousCrouchDistancePhase=0;
            else crouchDistancePhase+=distance*(snapshot.sneaking()&&along<0&&Math.abs(along)>=Math.abs(across)?-1:1);
            springTarget=relocatedThisTick?0:(float)Math.max(-1,Math.min(1,(-dx*Math.sin(yaw)+dz*Math.cos(yaw))*20));
            if(previous.sneaking()!=snapshot.sneaking())startBaseTransition(snapshot.sneaking()?"crouchDown":"crouchUp");
            if(!previous.grounded()&&snapshot.grounded())startBaseTransition("land");
        }
        if(lastActionEvent!=null) {
            boolean ownerAndSlot=lastActionEvent.owner()==snapshot.entity()&&lastActionEvent.slot()==snapshot.slot();
            boolean sameStack=lastActionEvent.stack()==snapshot.heldStack();
            boolean consumedLast=lastActionEvent.consumedLast()&&snapshot.heldStack()==null;
            if(!ownerAndSlot||(!sameStack&&!consumedLast))activeAction=null;
        }
        boolean transientAction=isActionActive("place")||isActionActive("throw");
        if(snapshot.blocking()&&!transientAction&&!isActionActive("block"))trigger("block",snapshot.tick(),snapshot.entity(),snapshot.slot(),snapshot.heldStack(),false);
        else if(!snapshot.blocking()&&isActionActive("block"))activeAction=null;
        if(snapshot.breaking()&&!snapshot.blocking()&&!transientAction&&!isActionActive("break"))trigger("break",snapshot.tick(),snapshot.entity(),snapshot.slot(),snapshot.heldStack(),false);
        else if(!snapshot.breaking()&&isActionActive("break"))activeAction=null;
        if (snapshot.attacking() && (previous == null || !previous.attacking())) startSword(snapshot.tick(),snapshot.entity(),snapshot.slot(),snapshot.heldStack());
    }

    /** Explicit event hook for a cosmetic action; event ids prevent duplicate delivery. */
    public void trigger(String actionClip, long eventId) {
        trigger(actionClip,eventId,null,-1,null,false);
    }
    public void trigger(String actionClip,long eventId,Object owner,int slot,Object stack,boolean consumedLast) {
        if (actionClip == null || !asset.clips.containsKey(actionClip) || eventId == actionEvent) return;
        activeAction = actionClip; actionEvent = eventId; actionSeconds = 0;
        lastActionEvent=new ActionEvent(actionClip,eventId,owner,slot,stack,consumedLast);
    }
    public void startSword(long eventId,Object owner,int slot,Object stack) {
        if("sword".equals(activeAction)||"place".equals(activeAction)||"throw".equals(activeAction)||"block".equals(activeAction)||"break".equals(activeAction))return;
        trigger("sword",eventId,owner,slot,stack,false);
    }
    public boolean isActionActive(String id) { return id!=null&&id.equals(activeAction); }
    public String activeActionId() { return activeAction; }

    public Pose frame(long frameId, float partial, float elapsedSeconds, float worldLookYaw, float worldLookPitch) {
        return frame(frameId,partial,elapsedSeconds,worldLookYaw,worldLookPitch,false);
    }
    public Pose frame(long frameId,float partial,float elapsedSeconds,float worldLookYaw,float worldLookPitch,boolean paused) {
        if (frameId == lastFrame) return pose;
        if (!Float.isFinite(partial) || !Float.isFinite(elapsedSeconds) || elapsedSeconds < 0
                || !Float.isFinite(worldLookYaw) || !Float.isFinite(worldLookPitch)) throw new IllegalArgumentException("Invalid character frame");
        lastFrame = frameId;
        if(paused||(current!=null&&current.paused()))elapsedSeconds=0;
        float frameDt=0;
        if (!paused&&current != null && !current.paused() && !current.dead()) {
            float dt = elapsedSeconds;
            frameDt=dt;
            clock += elapsedSeconds;
            actionSeconds += elapsedSeconds;
            if (activeAction == null && current.attacking() && asset.clips.containsKey("sword")) activeAction = "sword";
        }
        if("sword".equals(activeAction)&&current!=null&&!current.attacking()&&actionSeconds>=config.actionCycleSeconds())activeAction=null;
        if(activeAction!=null&&!activeAction.equals("sword")&&!activeAction.equals("block")&&!activeAction.equals("break")) {
            CharacterAsset.Clip clip=asset.clips.get(activeAction);
            if(clip==null||actionSeconds>=clip.duration()+config.blendSeconds()) activeAction=null;
        }
        resetPose(base);
        String baseName = chooseBase();
        if(!baseName.equals(baseClip)) {
            if(baseClip!=null) { outgoingBaseClip=baseClip;outgoingBaseWeight=baseWeight; }
            else outgoingBaseClip=null;
            baseClip=baseName;baseWeight=baseClip==null?1:0;
        }
        baseWeight=stepWeight(baseWeight,1,elapsedSeconds);
        outgoingBaseWeight=stepWeight(outgoingBaseWeight,0,elapsedSeconds);
        baseStageWeight=stepWeight(baseStageWeight,config.baseEnabled()?1:0,elapsedSeconds);
        if(outgoingBaseWeight<=0)outgoingBaseClip=null;
        sample(baseClip,base,phaseFor(baseClip,partial));
        if(outgoingBaseClip!=null) {
            resetPose(outgoingBase);sample(outgoingBaseClip,outgoingBase,phaseFor(outgoingBaseClip,partial));
            blendBase(outgoingBase,base,ease(baseWeight),pose);
        } else copy(base,pose);
        if(baseStageWeight<1) { resetPose(outgoingBase); blendBase(outgoingBase,pose,ease(baseStageWeight),pose); }
        if (config.actionsEnabled() && activeAction != null) {
            resetPose(action);
            double phase = activeAction.equals("sword") ? actionSeconds / config.actionCycleSeconds()
                    : actionSeconds / Math.max(.001, asset.clips.get(activeAction).duration());
            sample(activeAction, action, phase, activeAction.equals("sword")||activeAction.equals("block")||activeAction.equals("break"));
            float weight=actionWeight(activeAction,phase);
            blendAction(pose, action, activeAction,weight,actionUpperOnly(baseClip));
        }
        if(current!=null&&current.heldStack()!=null&&!"throw".equals(activeAction))applyGrip(pose);
        if (config.additiveEnabled()) addLife(pose, clock);
        if(config.springsEnabled())updateSprings(frameDt,pose);else resetSpringState();
        if (config.springsEnabled()) applySprings(pose);
        return pose;
    }

    public Pose currentPose() { return pose; }
    public boolean groundedPose() {
        if(current==null)return !previewClip.equals("jump")&&!previewClip.equals("fall");
        String clip=currentBaseClip();return current.grounded()&&!clip.equals("jump")&&!clip.equals("fall");
    }
    public ActionEvent lastActionEvent() { return lastActionEvent; }
    public boolean hasClip(String id) { return asset.clips.containsKey(id); }
    public java.util.Set<String> clipIds() { return asset.clips.keySet(); }
    public java.util.Set<String> actionClipIds() { return asset.clips.keySet().stream().filter(CharacterController::isActionClip).collect(java.util.stream.Collectors.toUnmodifiableSet()); }
    public java.util.Set<String> movementClipIds() { return asset.clips.keySet().stream().filter(id -> !isActionClip(id)).collect(java.util.stream.Collectors.toUnmodifiableSet()); }
    public static boolean isActionClip(String id) { return id.equals("sword")||id.equals("swing")||id.equals("block")||id.equals("throw")||id.equals("place")||id.equals("break"); }
    /** Per-pass look overlay; copying this pose never advances clocks or springs. */
    public Pose renderPose(float yaw, float pitch) {
        copy(pose, renderPose);
        applyLook(renderPose, clamp(yaw,-config.maxLookYaw(),config.maxLookYaw()), clamp(pitch,-config.maxLookPitch(),config.maxLookPitch()));
        return renderPose;
    }
    public String currentBaseClip() { return chooseBase(); }
    double currentBasePhase(float partial) {String name=chooseBase();return phaseFor(name,partial);}
    public void baseClip(String clip) { requestedClip = clip == null ? "auto" : clip; }

    public void setPreview(double time, String movementClip, String actionClip, float actionProgress,
                           float yaw, float pitch, boolean holding) {
        if (!Double.isFinite(time) || !Float.isFinite(actionProgress)) throw new IllegalArgumentException("Invalid preview time");
        if(Double.isFinite(previousPreviewTime)&&time<previousPreviewTime)resetPreviewSprings();
        boolean firstPreview=!Double.isFinite(previousPreviewTime);
        if(firstPreview)clock=time;
        float previewDt=firstPreview?0:(float)Math.max(0,time-previousPreviewTime);
        String move = movementClip == null || movementClip.equals("auto") ? "idle" : movementClip;
        previewClip=move;
        previewHolding=holding;
        resetPose(pose);
        CharacterAsset.Clip movement=asset.clips.get(move);
        if(movement==null) throw new IllegalArgumentException("Unknown movement clip: "+move);
        sample(move, pose, time/Math.max(.001f,movement.duration()));
        if(!config.baseEnabled())resetPose(pose);
        if (actionClip != null && config.actionsEnabled() && asset.clips.containsKey(actionClip)) {
            resetPose(action); sample(actionClip, action, clamp(actionProgress, 0, 1));
            blendAction(pose, action, actionClip,previewActionWeight(actionClip,actionProgress),actionUpperOnly(move));
        }
        if(holding&&!"throw".equals(actionClip))applyGrip(pose);
        if(config.additiveEnabled()) addLife(pose,time);
        // Production and preview both drive secondary motion from the resolved primary pose.
        if(config.springsEnabled())updateSprings(previewDt,pose);else resetSpringState();
        if(config.springsEnabled())applySprings(pose);
        previousPreviewTime=time;
        clock = time;
    }

    public void reset() {
        previous = current = null; lastFrame = Long.MIN_VALUE; lastTick = Long.MIN_VALUE;
        distancePhase = previousDistancePhase = crouchDistancePhase = previousCrouchDistancePhase = actionSeconds = clock = 0; activeAction = null; actionEvent = Long.MIN_VALUE; lastActionEvent=null;previewHolding=false;
        springTarget=0;previousPreviewTime=Double.NaN;baseClip=outgoingBaseClip=null;baseWeight=1;outgoingBaseWeight=0;
        baseTransitionClip=null;baseTransitionUntil=baseTransitionStart=0;relocatedThisTick=false;baseStageWeight=1;
        previewClip="idle";
        resetSpringState();
        resetPose(pose);
    }

    private String chooseBase() {
        if(baseTransitionClip!=null) {
            if(clock<baseTransitionUntil)return baseTransitionClip;
            baseTransitionClip=null;
        }
        String chosen = requestedClip.equals("auto") ? null : requestedClip;
        if (chosen == null && current != null) {
            boolean walking=moving();
            if (!current.grounded()) chosen = current.velocityY() > 0 ? "jump" : "fall";
            else if (current.sneaking()) chosen = walking ? directional("crouchWalk", "crouchLeft", "crouchRight", "crouchWalk") : "crouchIdle";
            else if (walking) chosen = current.sprinting()
                    ? directional("run", "runLeft", "runRight", "runBackward")
                    : directional("walk", "strafeLeft", "strafeRight", "backward");
            else if(current.heldStack() instanceof net.minecraft.item.ItemStack stack
                    && stack.getItem() instanceof net.minecraft.item.ItemSword && asset.clips.containsKey("swordIdle")) chosen="swordIdle";
            else chosen = "idle";
        }
        if (chosen == null) chosen = "idle";
        return asset.clips.containsKey(chosen) ? chosen : "idle";
    }

    private boolean moving() { return !relocatedThisTick&&current != null && previous != null && Math.hypot(current.x()-previous.x(), current.z()-previous.z()) > config.stopDistance(); }
    private void startBaseTransition(String name) {
        CharacterAsset.Clip clip=asset.clips.get(name);
        if(clip!=null&&!clip.loop()){baseTransitionClip=name;baseTransitionStart=clock;baseTransitionUntil=clock+clip.duration();}
    }
    private String directional(String forward,String left,String right,String backward) {
        if(previous==null||current==null)return forward;
        double dx=current.x()-previous.x(), dz=current.z()-previous.z(), yaw=Math.toRadians(current.yaw());
        double along=-dx*Math.sin(yaw)+dz*Math.cos(yaw), across=dx*Math.cos(yaw)+dz*Math.sin(yaw);
        String name=Math.abs(along)>=Math.abs(across)?(along<0?backward:forward):(across<0?left:right);
        return asset.clips.containsKey(name)?name:forward;
    }
    private double phaseFor(String name, float partial) {
        CharacterAsset.Clip clip = asset.clips.get(name);
        if (clip == null) return 0;
        if(name.equals(baseTransitionClip)&&!clip.loop())return clamp((float)((clock-baseTransitionStart)/Math.max(.001f,clip.duration())),0,1);
        if(name.equals("crouchWalk"))return (previousCrouchDistancePhase+(crouchDistancePhase-previousCrouchDistancePhase)*clamp(partial,0,1))
                /Math.max(.001f,clip.stride()*config.scaleMultiplier());
        if (clip.drive().equals("distance")) return (previousDistancePhase+(distancePhase-previousDistancePhase)*clamp(partial,0,1))
                / Math.max(.001f,clip.stride()*config.scaleMultiplier());
        return clock / Math.max(.001f, clip.duration());
    }

    private void sample(String name, Pose dest, double phase) {
        sample(name,dest,phase,false);
    }
    private void sample(String name, Pose dest, double phase, boolean forceLoop) {
        CharacterAsset.Clip clip = asset.clips.get(name);
        if (clip == null) return;
        boolean loop=clip.loop()||forceLoop;
        double t = loop ? phase - Math.floor(phase) : Math.max(0, Math.min(1, phase));
        for (CharacterAsset.Channel c : clip.channels()) {
            float[] values = dest.translation[c.node()];
            if (c.path().equals("rotation")) values = dest.rotation[c.node()];
            else if (c.path().equals("scale")) values = dest.scale[c.node()];
            sampleChannel(c, t * clip.duration(), values);
        }
    }

    private void sampleChannel(CharacterAsset.Channel c, double time, float[] out) {
        float[] ts = c.times(), vs = c.values();
        int lo=0,hi=ts.length-1;
        while(lo<hi){int mid=(lo+hi)>>>1;if(time<ts[mid+1])hi=mid;else lo=mid+1;}
        int a=lo,b=Math.min(a+1,ts.length-1);float f=a==b||c.step()?0:clamp((float)((time-ts[a])/(ts[b]-ts[a])),0,1);
        if (c.path().equals("rotation")) {
            System.arraycopy(vs, a*4, qa, 0, 4); System.arraycopy(vs, b*4, qb, 0, 4);
            WalkClip.slerp(qa,0,qb,0,f,out,0);
        } else for (int i=0;i<3;i++) out[i] = vs[a*3+i] + (vs[b*3+i]-vs[a*3+i])*f;
    }

    private float actionWeight(String name,double phase) {
        if(!config.actionsEnabled())return 0;
        if(name.equals("sword")) {
            double cycle=phase-Math.floor(phase);
            return (float)Math.max(0,Math.min(1,Math.min(cycle/config.actionEntryFraction(),(1-cycle)/config.actionRecoveryFraction())));
        }
        CharacterAsset.Clip clip=asset.clips.get(name);
        if(clip!=null&&!clip.loop()&&actionSeconds>clip.duration())return (float)Math.max(0,1-(actionSeconds-clip.duration())/config.blendSeconds());
        return 1;
    }
    private float previewActionWeight(String name,float progress) {
        if(!config.actionsEnabled())return 0;
        if(name.equals("sword"))return (float)Math.max(0,Math.min(1,Math.min(progress/config.actionEntryFraction(),(1-progress)/config.actionRecoveryFraction())));
        CharacterAsset.Clip clip=asset.clips.get(name);
        float recoveryStart=1-config.actionRecoveryFraction();
        return clip!=null&&!clip.loop()&&progress>recoveryStart
                ?clamp((1-progress)/config.actionRecoveryFraction(),0,1):1;
    }
    private void blendAction(Pose target, Pose layer, String name,float weight,boolean upperOnly) {
        CharacterAsset.Clip clip=asset.clips.get(name);
        for(int i=0;i<clip.channels().size();i++) {
            CharacterAsset.Channel c=clip.channels().get(i);int node=c.node();if(upperOnly&&!actionMask[node])continue;
            if(c.path().equals("rotation"))WalkClip.slerp(target.rotation[node],0,layer.rotation[node],0,weight,target.rotation[node],0);
            else for(int k=0;k<3;k++) {
                float[] a=c.path().equals("translation")?target.translation[node]:target.scale[node];
                float[] b=c.path().equals("translation")?layer.translation[node]:layer.scale[node];
                a[k]+=(b[k]-a[k])*weight;
            }
        }
    }
    private boolean actionUpperOnly(String movement) {
        return current!=null&&(!current.grounded()||moving())||isAirClip(movement)||isLocomotionClip(movement);
    }
    private static boolean isAirClip(String name) {return name.equals("jump")||name.equals("fall");}
    private static boolean isLocomotionClip(String name) {
        return name.equals("walk")||name.equals("run")||name.equals("backward")||name.equals("runBackward")
                ||name.startsWith("strafe")||name.startsWith("runLeft")||name.startsWith("runRight")
                ||name.equals("crouchWalk")||name.equals("crouchLeft")||name.equals("crouchRight");
    }
    private void applyGrip(Pose p) {
        for(int i=0;i<gripNodes.length;i++)System.arraycopy(gripRotations[i],0,p.rotation[gripNodes[i]],0,4);
    }
    private void blendBase(Pose from,Pose to,float weight,Pose out) {
        float t=ease(clamp(weight,0,1));
        for(int i=0;i<asset.nodes.length;i++) {
            WalkClip.slerp(from.rotation[i],0,to.rotation[i],0,t,out.rotation[i],0);
            for(int k=0;k<3;k++){out.translation[i][k]=from.translation[i][k]+(to.translation[i][k]-from.translation[i][k])*t;out.scale[i][k]=from.scale[i][k]+(to.scale[i][k]-from.scale[i][k])*t;}
        }
    }

    private static boolean isUpperBodyRole(String r) {
        return r.startsWith("spine")||r.equals("neck")||r.equals("head")||r.toLowerCase(java.util.Locale.ROOT).contains("shoulder")
                ||r.contains("UpperArm")||r.contains("upperArm")||r.contains("Forearm")||r.contains("forearm")
                ||r.contains("Hand")||r.contains("hand")||r.startsWith("finger.");
    }

    private void applyLook(Pose p,float yaw,float pitch) {
        Integer neck=asset.roles.get("neck"), head=asset.roles.get("head");
        computeWorldRotations(p);
        if(neck!=null) applyLookJoint(p,neck,yaw*config.neckYawWeight(),pitch*config.neckPitchWeight());
        computeWorldRotations(p);
        if(head!=null) applyLookJoint(p,head,yaw*config.headYawWeight(),pitch*config.headPitchWeight());
    }
    private void computeWorldRotations(Pose p) {
        for(int i:asset.nodeOrder) {
            int parent=asset.nodes[i].parent();
            if(parent<0)System.arraycopy(p.rotation[i],0,worldRotation[i],0,4);
            else multiply(worldRotation[parent],p.rotation[i],worldRotation[i]);
            normalize(worldRotation[i]);
        }
    }
    private void applyLookJoint(Pose p,int node,float yaw,float pitch) {
        float hy=(float)Math.toRadians(yaw)*.5f,hx=(float)Math.toRadians(pitch)*.5f;
        qy[0]=0; qy[1]=(float)Math.sin(hy); qy[2]=0; qy[3]=(float)Math.cos(hy);
        qx[0]=(float)Math.sin(hx); qx[1]=0; qx[2]=0; qx[3]=(float)Math.cos(hx);
        multiply(qy,qx,qdelta);
        int parent=asset.nodes[node].parent();
        if(parent>=0) {
            float[] basis=worldRotation[parent];qinv[0]=-basis[0];qinv[1]=-basis[1];qinv[2]=-basis[2];qinv[3]=basis[3];
            multiply(qinv,qdelta,qtemp);multiply(qtemp,basis,qtemp2);
            multiply(qtemp2,p.rotation[node],p.rotation[node]);normalize(p.rotation[node]);
        } else {multiply(p.rotation[node],qdelta,p.rotation[node]);normalize(p.rotation[node]);}
    }

    private void addLife(Pose p,double time) {
        Integer spine=asset.roles.get("spine2"); if(spine==null) spine=asset.roles.get("spine1");
        if(spine!=null) applyLocalPitch(p.rotation[spine],(float)Math.sin(time*config.breathFrequency())*config.breathAmplitude());
    }
    private void applyLocalPitch(float[] q,float pitch) {
        float h=(float)Math.toRadians(pitch)*.5f;qx[0]=(float)Math.sin(h);qx[1]=qx[2]=0;qx[3]=(float)Math.cos(h);multiply(q,qx,q);normalize(q);
    }

    private void updateSprings(float dt,Pose primaryPose) {
        computeWorldRotations(primaryPose);
        if(!previousSpringWorldValid) {
            captureSpringWorld();
            return;
        }
        if (dt <= 0) {
            captureSpringWorld();
            return;
        }
        if(dt>config.maxSpringCatchupSeconds()) {
            for(int i=0;i<springVelocity.length;i++){
                springVelocity[i]=0;
                springRotation[i][0]*=config.springStallDecay();
                springRotation[i][1]*=config.springStallDecay();
                springRotation[i][2]*=config.springStallDecay();
            }
            captureSpringWorld();
            return;
        }
        int steps=Math.max(1,(int)Math.ceil(dt/config.maxSpringStepSeconds())); float step=dt/steps;
        for(int s=0;s<steps;s++) for(int[][] chains:springChains) for(int[] chain:chains) for(int depth=0;depth<chain.length;depth++) {
            int node=chain[depth],parent=asset.nodes[node].parent();
            float parentMotion=parent<0?0:parentAngularMotion(parent,dt);
            float depthScale=1+depth*config.springPerDepth();
            float goal=clamp((springTarget*config.springMovementGain()+parentMotion*config.springParentMotionGain())*depthScale,
                    -config.springGoalLimit(),config.springGoalLimit());
            double acceleration=(goal-springRotation[node][0])*config.springStiffness()-springVelocity[node]*config.springDamping();
            springVelocity[node]+=acceleration*step;
            springRotation[node][0]=clamp((float)(springRotation[node][0]+springVelocity[node]*step),
                    -config.springAngleLimit(),config.springAngleLimit());
        }
        captureSpringWorld();
    }
    private float parentAngularMotion(int parent,float dt) {
        float[] now=worldRotation[parent],before=previousSpringWorldRotation[parent];
        float dot=now[0]*before[0]+now[1]*before[1]+now[2]*before[2]+now[3]*before[3];
        float sign=dot<0?-1:1;
        qinv[0]=-before[0]*sign;qinv[1]=-before[1]*sign;qinv[2]=-before[2]*sign;qinv[3]=before[3]*sign;
        multiply(qinv,now,qtemp);normalize(qtemp);
        float angle=2*(float)Math.atan2(qtemp[0],qtemp[3]);
        return clamp(angle/Math.max(.001f,dt)/8f,-1,1);
    }
    private void captureSpringWorld() {
        for(int i=0;i<worldRotation.length;i++)System.arraycopy(worldRotation[i],0,previousSpringWorldRotation[i],0,4);
        previousSpringWorldValid=true;
    }
    private void applySprings(Pose p) {
        float strength=config.springStrength();
        for(int[][] chains:springChains) for(int[] chain:chains) for(int depth=0;depth<chain.length;depth++) {
            int node=chain[depth]; float a=springRotation[node][0]*strength;
            qspring[0]=(float)Math.sin(a*.5f); qspring[1]=qspring[2]=0; qspring[3]=(float)Math.cos(a*.5f);
            multiply(p.rotation[node],qspring,p.rotation[node]); normalize(p.rotation[node]);
        }
    }
    private void resetPreviewSprings() {
        resetSpringState();
        previousPreviewTime=Double.NaN;springTarget=0;clock=0;
    }
    private void resetSpringState() {
        for(int i=0;i<springVelocity.length;i++) {
            springVelocity[i]=0;
            springRotation[i][0]=springRotation[i][1]=springRotation[i][2]=0;
            springRotation[i][3]=1;
        }
        previousSpringWorldValid=false;
    }
    private void resetPose(Pose p) {
        for(int i=0;i<asset.nodes.length;i++) {CharacterAsset.Node n=asset.nodes[i]; System.arraycopy(n.translation(),0,p.translation[i],0,3);System.arraycopy(n.rotation(),0,p.rotation[i],0,4);System.arraycopy(n.scale(),0,p.scale[i],0,3);}
    }
    private static void copy(Pose a,Pose b) {for(int i=0;i<a.translation.length;i++){System.arraycopy(a.translation[i],0,b.translation[i],0,3);System.arraycopy(a.rotation[i],0,b.rotation[i],0,4);System.arraycopy(a.scale[i],0,b.scale[i],0,3);}}
    private static void multiply(float[] a,float[] b,float[] out) {float x=a[0],y=a[1],z=a[2],w=a[3],u=b[0],v=b[1],s=b[2],t=b[3];out[0]=w*u+x*t+y*s-z*v;out[1]=w*v-x*s+y*t+z*u;out[2]=w*s+x*v-y*u+z*t;out[3]=w*t-x*u-y*v-z*s;}
    private static void normalize(float[] q) {float n=(float)Math.sqrt(q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3]);if(n>1e-8f) for(int i=0;i<4;i++)q[i]/=n;}
    private static float clamp(float value,float min,float max) {return Math.max(min,Math.min(max,value));}
    private static float ease(float w) { return w*w*(3-2*w); }
    private float stepWeight(float value,float target,float elapsed) {
        if(elapsed<=0)return value;
        return target>value?Math.min(target,value+elapsed/config.blendSeconds()):Math.max(target,value-elapsed/config.blendSeconds());
    }
}
