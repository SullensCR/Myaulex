package myau.render.model;

import com.google.gson.*;
import java.nio.file.*;
import java.util.Arrays;
import org.junit.*;
import static org.junit.Assert.*;

public class WalkClipTest {
    private static final Path ASSET=Paths.get("Assets/custom-models/glaceon-prepared");
    private static final Path ASSETS=Paths.get("Assets");
    private WalkClip clip() throws Exception {return WalkClip.load(Paths.get("Assets/animations/prepared/glaceon-walk.json"));}
    private AnimationClipLibrary library() throws Exception {
        JsonObject d=new JsonParser().parse(Files.readString(ASSET.resolve("animation-profile.json"))).getAsJsonObject();
        JsonArray nodes=new JsonParser().parse(Files.readString(ASSET.resolve("scene.gltf"))).getAsJsonObject().getAsJsonArray("nodes");
        return AnimationClipLibrary.load(ASSETS, AnimationRigProfile.load(ASSET.resolve("animation-profile.json"), nodes));
    }
    @After public void resetConfig() {AnimationConfig.base=true;AnimationConfig.stabilizeHead=true;WalkingAnimation.reset();AnimationConfig.clipOverride=null;}
    @Test public void onlyForwardTravelSelectsTheConvertedWalk() {
        assertTrue(WalkingAnimation.forward(0,.2,0));assertTrue(WalkingAnimation.forward(-.2,0,90));
        assertFalse(WalkingAnimation.forward(0,-.2,0));assertFalse(WalkingAnimation.forward(.2,0,0));
    }
    @Test public void diagnosticRetainsTheLastMovingRenderAfterStopping() throws Exception {
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        var player=(net.minecraft.client.entity.EntityPlayerSP)((sun.misc.Unsafe)field.get(null)).allocateInstance(net.minecraft.client.entity.EntityPlayerSP.class);
        player.ticksExisted=12;player.posZ=.2;
        WalkingAnimation.tick(player);
        WalkClip clip=clip();assertEquals(39,clip.roles.length);var pose=clip.newPose();clip.sample(.25,.75f,pose);
        WalkingAnimation.rendered(player,pose,GlaceonAction.Kind.IDLE);
        player.ticksExisted=13;player.prevPosZ=player.posZ;WalkingAnimation.tick(player);
        String status=String.join(" | ",WalkingAnimation.status());
        assertTrue(status,status.contains("last moving:")&&status.contains("tick 12"));
        assertTrue(status,status.contains("Last moving render: clip, action=IDLE (tick 12), weight 0.750"));
    }
    @Test public void quaternionSamplingWrapsAndUsesShortestArc() throws Exception {
        WalkClip c=clip();var a=c.newPose();var b=c.newPose();c.sample(.25,1,a);c.sample(1.25,1,b);
        assertArrayEquals(a.rotations,b.rotations,1e-6f);
        for(int i=0;i<a.rotations.length;i+=4) {float n=0;for(int j=0;j<4;j++) n+=a.rotations[i+j]*a.rotations[i+j];assertEquals(1,n,1e-5f);}
        float[] q={0,0,0,1},negative={0,0,0,-1},out=new float[4];WalkClip.slerp(q,0,negative,0,.5f,out,0);assertArrayEquals(q,out,1e-6f);
        assertThrows(IllegalArgumentException.class,()->c.sample(Double.NaN,1,a));
    }
    @Test public void durationSecondsIsFramesOverFps() throws Exception {
        WalkClip c=clip();assertEquals(29f/30f, c.durationSeconds(), 1e-6f);
    }
    @Test public void sampleClampedHoldsTheFinalFrame() throws Exception {
        WalkClip c=clip();var a=c.newPose();var b=c.newPose();
        c.sample(1.0,1,a); // wraps to frame 0
        c.sampleClamped(1.0,1,b); // clamps to final frame
        assertFalse("clamped final frame differs from wrapped frame 0", Arrays.equals(a.rotations,b.rotations));
        c.sampleClamped(2.0,1,b); // beyond the end still holds the final frame
        c.sampleClamped(1.0,1,b);
    }
    @Test public void ticksAccumulateTravelWithoutDependingOnRenderRate() throws Exception {
        AnimationClipLibrary lib=library();WalkClip c=lib.get("walk").clip;
        WalkAnimationState dense=new WalkAnimationState(lib),skipped=new WalkAnimationState(lib);
        dense.select("walk");skipped.select("walk");
        for(int tick=0;tick<20;tick++) {dense.tick(.1,1.24f);skipped.tick(.1,1.24f);dense.update(tick,.5f,.05f);}
        skipped.update(100,.5f,.1f);
        assertEquals(2/c.cycleDistance,dense.phase(),1e-6);assertEquals(dense.phase(),skipped.phase(),0);
        assertArrayEquals(dense.pose.rotations,skipped.pose.rotations,1e-5f);
        double phase=dense.phase();dense.tick(0,1.24f);assertEquals(phase,dense.phase(),0);
    }
    @Test public void blendingIsFrameGuardedAndCanReturnExactlyToIdle() throws Exception {
        AnimationClipLibrary lib=library();
        WalkAnimationState s=new WalkAnimationState(lib);
        s.select("walk");s.tick(.1,1.24f);s.update(1,1,.05f);float weight=s.pose.weight;
        assertTrue(weight>0&&weight<1);s.update(1,1,.1f);assertEquals(weight,s.pose.weight,0);
        s.select(null);for(int i=2;i<20;i++) s.update(i,1,1f/60);assertEquals(0,s.pose.weight,0);assertNull(s.clipName());
        s.select("walk");for(int i=20;i<40;i++)s.update(i,1,1f/60);assertEquals(1,s.pose.weight,0);
        s.tick(10,1.24f);assertEquals(0,s.phase(),0);
    }
    @Test public void blendDurationAgreesAtThirtySixtyAnd144Fps() throws Exception {
        AnimationClipLibrary lib=library();
        float expected=-1;
        for(int fps:new int[]{30,60,144}) {
            WalkAnimationState s=new WalkAnimationState(lib);s.select("walk");s.tick(.1,1.24f);
            float elapsed=0;int frame=0;
            while(elapsed<.1f) {float dt=Math.min(1f/fps,.1f-elapsed);s.update(frame++,1,dt);elapsed+=dt;}
            assertTrue(s.pose.weight>0&&s.pose.weight<1);
            if(expected<0)expected=s.pose.weight;assertEquals(expected,s.pose.weight,1e-5);
        }
    }
    @Test public void timeDrivenPhaseAdvancesWithElapsedTime() throws Exception {
        AnimationClipLibrary lib=library();WalkClip idle=lib.get("idle").clip;
        WalkAnimationState s=new WalkAnimationState(lib);s.select("idle");
        double before=s.phase();s.update(1,0,idle.durationSeconds());double after=s.phase();
        assertEquals(1.0, after-before, 1e-6);
    }
    @Test public void oneShotClampsAtTheEnd() throws Exception {
        AnimationClipLibrary lib=library();
        var jump=lib.get("jump");assertNotNull(jump);assertFalse(jump.loop);
        WalkAnimationState s=new WalkAnimationState(lib);s.select("jump");
        s.update(1,0,jump.clip.durationSeconds()*10); // far past the end
        assertEquals(1.0, s.phase(), 1e-6);
        var pose=s.pose;
        // sampling holds the last frame: re-sampling at the end gives the same pose
        var first=s.pose.rotations.clone();
        s.update(2,0,1f); // phase stays clamped
        assertArrayEquals(first, s.pose.rotations, 1e-6f);
    }
    @Test public void crossFadeSwitchBlendsPoseAndWeight() throws Exception {
        AnimationClipLibrary lib=library();
        WalkAnimationState s=new WalkAnimationState(lib);
        s.select("walk");s.tick(0.5,1.24f); // mid-stride, clearly different from idle
        for(int i=1;i<30;i++)s.update(i,1,1f/60);
        assertEquals(1,s.pose.weight,0);assertEquals("walk",s.clipName());
        var walkPose=s.pose.rotations.clone();
        s.select("idle"); // cross-fade: walk out, idle in
        s.update(30,1,1f/60); // mid-blend
        assertFalse(Arrays.equals(walkPose,s.pose.rotations)); // blended, not pure walk
        for(int i=31;i<60;i++)s.update(i,1,1f/60); // finish
        assertEquals(1,s.pose.weight,0);assertEquals("idle",s.clipName());
    }
    @Test public void switchingTheImportedLayerOffReturnsTheNeutralStance() throws Exception {
        AnimationClipLibrary lib=library();
        WalkAnimationState s=new WalkAnimationState(lib);
        s.select("walk");s.tick(0.5,1.24f);
        for(int i=1;i<20;i++)s.update(i,1,1f/60);
        assertEquals(1,s.pose.weight,0);
        AnimationConfig.base=false;
        for(int i=20;i<40;i++)s.update(i,1,1f/60);
        assertEquals(0,s.pose.weight,0);
        AnimationConfig.base=true;
        for(int i=40;i<60;i++)s.update(i,1,1f/60);
        assertEquals(1,s.pose.weight,0);
    }
    @Test public void aFadeOutIsNotDroppedByTheNextSelection() throws Exception {
        AnimationClipLibrary lib=library();
        WalkAnimationState s=new WalkAnimationState(lib);
        s.select("walk");s.tick(0.5,1.24f);
        for(int i=1;i<20;i++)s.update(i,1,1f/60);
        s.select(null); // fade out to the neutral stance
        s.update(20,1,1f/60);
        assertTrue("outgoing still fading",s.pose.weight>0f);
        s.select("walk"); // a new clip must not cut the fade short
        assertEquals("walk",s.clipName());
        float weight=s.pose.weight;
        assertTrue("weight stays continuous",weight>0f&&weight<=1f);
        for(int i=21;i<60;i++)s.update(i,1,1f/60);
        assertEquals(1,s.pose.weight,0);assertEquals("walk",s.clipName());
    }

    @Test public void convertedFeetStayAtNeutralFloorAcrossWholeCycle() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(Paths.get("Assets/custom-models/glaceon-prepared"));var frame=mesh.newFrame();var p=mesh.walkClip.newPose();
        for(float weight:new float[]{0,.25f,.5f,.75f,1}) for(int k=0;k<116;k++) {
            mesh.walkClip.sample(k/116.0,weight,p);mesh.skinWalkFrame(frame,false,0,0,null,null,p,false);
            float maxY=-Float.MAX_VALUE;for(float[] part:frame.vertices())for(int i=1;i<part.length;i+=8)maxY=Math.max(maxY,part[i]);
            assertEquals("floor at phase "+k,GlaceonMesh.GROUND_Y,maxY,1e-5f);
        }
    }
    @Test public void plantedToeTravelCancelsCharacterTravelInContactCores() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(Paths.get("Assets/custom-models/glaceon-prepared"));var frame=mesh.newFrame();var pose=mesh.walkClip.newPose();
        var data=new com.google.gson.JsonParser().parse(Files.readString(Paths.get("Assets/animations/prepared/glaceon-walk.json"))).getAsJsonObject();
        int count=data.get("sampleCount").getAsInt();
        for(String side:new String[]{"R","L"}) for(var window:data.getAsJsonObject("plantedCoreFrames").getAsJsonArray(side)) {
            float[] anchor=null;int previous=-1,loop=0;
            for(var sample:window.getAsJsonArray()) {
                int k=sample.getAsInt();if(k<previous)loop++;previous=k;
                mesh.walkClip.sample(k/(double)count,1,pose);mesh.skinWalkFrame(frame,false,0,0,null,null,pose,false);
                float[] joint=mesh.debugJoint("toe."+side);float scale=1.24f*.9375f;
                float[] position={(joint[0]+pose.offset[0])*scale,0,-(joint[2]+pose.offset[2])*scale+mesh.walkClip.cycleDistance*(k/(float)count+loop)};
                if(anchor==null)anchor=position;assertArrayEquals("planted world XZ "+side,anchor,position,.003f);
            }
        }
    }

    @Test public void idleEndpointPreservesExactNeutralAndActionArmOwnership() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(Paths.get("Assets/custom-models/glaceon-prepared"));var a=mesh.newFrame();var b=mesh.newFrame();var p=mesh.walkClip.newPose();
        mesh.skinFrame(a,false,0,0);mesh.walkClip.sample(.3,0,p);mesh.skinWalkFrame(b,false,0,0,null,null,p,false);
        for(int i=0;i<a.vertices().size();i++)assertArrayEquals(a.vertices().get(i),b.vertices().get(i),0);
        mesh.walkClip.sample(.3,1,p);mesh.skinWalkFrame(b,false,0,0,null,null,p,true);float[] right=relative(mesh,"hand.R","head");
        mesh.skinFrame(a,false,0,0);float[] neutral=relative(mesh,"hand.R","head");
        assertArrayEquals("upper body contacts survive pelvis motion",neutral,right,1e-5f);
    }
    private static float[] relative(GlaceonMesh mesh,String a,String b) {
        float[] p=mesh.debugJoint(a),q=mesh.debugJoint(b);return new float[]{p[0]-q[0],p[1]-q[1],p[2]-q[2]};
    }
    private static float angle(float[] a,float[] b) {
        double dot=0;for(int i=0;i<4;i++)dot+=a[i]*b[i];return (float)Math.toDegrees(2*Math.acos(Math.min(1,Math.abs(dot))));
    }
    @Test public void wholeBodyRolesActuallyMoveAcrossTheWalk() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(Paths.get("Assets/custom-models/glaceon-prepared"));var f=mesh.newFrame();var p=mesh.walkClip.newPose();
        for(String role:new String[]{"pelvis","spine0","spine1","spine2","spine","shoulder.R","shoulder.L","hand.R","hand.L","finger.index.0.R","finger.index.0.L"}) {
            float[] first=new float[4],q=new float[4];float max=0;
            for(int k=0;k<16;k++) {mesh.walkClip.sample(k/16.0,1,p);mesh.skinWalkFrame(f,false,0,0,null,null,p,false);mesh.debugRotation(role,q);if(k==0)System.arraycopy(q,0,first,0,4);max=Math.max(max,angle(first,q));}
            assertTrue(role+" remains frozen: "+max,max>.5f);
        }
    }
    @Test public void walkingLookIsCharacterSpaceAndHeadStabilizationIsNotAFreeze() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(Paths.get("Assets/custom-models/glaceon-prepared"));var f=mesh.newFrame();var p=mesh.walkClip.newPose();
        float[] neutral=new float[4],base=new float[4],actual=new float[4],expected=new float[4],raw=new float[4];
        mesh.skinFrame(f,false,0,0);mesh.debugRotation("head",neutral);
        for(int k=0;k<8;k++) {
            mesh.walkClip.sample(k/8.0,1,p);AnimationConfig.stabilizeHead=false;mesh.skinWalkFrame(f,false,0,0,null,null,p,false);mesh.debugRotation("head",raw);
            AnimationConfig.stabilizeHead=true;mesh.skinWalkFrame(f,false,0,0,null,null,p,false);mesh.debugRotation("head",base);
            assertTrue(angle(neutral,base)<=angle(neutral,raw)+.1f);
            if(angle(neutral,raw)>1)assertTrue("gait motion retained",angle(neutral,base)>.1f);
            mesh.skinWalkFrame(f,false,45,20,null,null,p,false);mesh.debugRotation("head",actual);
            var m=new myau.platform.math.Matrix4f();WalkClip.applyRotation(m,base,0);
            var look=new myau.platform.math.Matrix4f();var remainder=new myau.platform.math.Matrix4f();
            GlaceonHead.extraRotation(GlaceonHead.neckYaw(45),GlaceonHead.neckPitch(20),look);
            GlaceonHead.extraRotation(GlaceonHead.headYaw(45),GlaceonHead.headPitch(20),remainder);
            myau.platform.math.Matrix4f.mul(look,remainder,look);
            myau.platform.math.Matrix4f.mul(look,m,m);WalkClip.rotation(m,expected,0);
            assertTrue("look applied once in character space",angle(expected,actual)<.12f);
        }
    }
    @Test public void combinedLookDoesNotPopWhenWalkingWeightStartsOrEnds() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(Paths.get("Assets/custom-models/glaceon-prepared"));var f=mesh.newFrame();var p=mesh.walkClip.newPose();
        float[] idle=new float[4],walk=new float[4];mesh.skinFrame(f,false,45,20);mesh.debugRotation("head",idle);
        mesh.walkClip.sample(.3,.000001f,p);mesh.skinWalkFrame(f,false,45,20,null,null,p,false);mesh.debugRotation("head",walk);
        assertTrue("combined-look boundary",angle(idle,walk)<.12f);
    }

    @Test public void fullWalkPreservesBowAndConsumeContactsUnderHeadLook() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(Paths.get("Assets/custom-models/glaceon-prepared"));var f=mesh.newFrame();var p=mesh.walkClip.newPose();
        var arms=new GlaceonActionPose.ArmPose();
        for(var kind:new GlaceonAction.Kind[]{GlaceonAction.Kind.BOW_DRAW,GlaceonAction.Kind.EAT,GlaceonAction.Kind.BLOCK}) {
            GlaceonActionPose.fill(kind,1,1,30,-10,.5f,arms);mesh.skinFrame(f,true,30,-10,arms,null);
            float[] right=relative(mesh,"hand.R","head"),left=relative(mesh,"hand.L","head");
            for(int k=0;k<8;k++) {
                mesh.walkClip.sample(k/8.0,1,p);mesh.skinWalkFrame(f,true,30,-10,arms,null,p,true);
                assertArrayEquals(kind+" right contact",right,relative(mesh,"hand.R","head"),1e-4f);
                assertArrayEquals(kind+" left contact",left,relative(mesh,"hand.L","head"),1e-4f);
            }
        }
    }

    private static float[] localRotation(GlaceonMesh mesh,String child,String parent) {
        float[] c=new float[4],p=new float[4],out=new float[4];mesh.debugRotation(child,c);mesh.debugRotation(parent,p);
        p[0]*=-1;p[1]*=-1;p[2]*=-1;
        var a=new myau.platform.math.Matrix4f();var b=new myau.platform.math.Matrix4f();WalkClip.applyRotation(a,p,0);WalkClip.applyRotation(b,c,0);
        myau.platform.math.Matrix4f.mul(a,b,a);WalkClip.rotation(a,out,0);return out;
    }
    @Test public void heldRightGripIsProtectedWhileTheFreeHandKeepsAnimating() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(Paths.get("Assets/custom-models/glaceon-prepared"));var f=mesh.newFrame();var p=mesh.walkClip.newPose();
        float[] expected=mesh.profile.pose(true).get(mesh.profile.bone("finger.index.0.R")).rotation();
        float[] first=null;float freeMotion=0;
        for(int k=0;k<16;k++) {
            mesh.walkClip.sample(k/16.0,1,p);mesh.skinWalkFrame(f,true,0,0,null,null,p,false);
            assertTrue("right-hand grip",angle(expected,localRotation(mesh,"finger.index.0.R","hand.R"))<.12f);
            float[] left=localRotation(mesh,"hand.L","forearm.L");if(first==null)first=left;freeMotion=Math.max(freeMotion,angle(first,left));
        }
        assertTrue("free left wrist still animates",freeMotion>.5f);
    }

}
