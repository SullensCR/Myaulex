package myau.render.character;

import myau.platform.math.Matrix4f;
import java.nio.file.Path;
import java.util.*;
import org.junit.*;
import static org.junit.Assert.*;

public class CharacterDeformationTest {
    private static CharacterAsset asset;
    @BeforeClass public static void load() throws Exception { asset=CharacterAsset.load(Path.of("Assets/custom-models/pulchra-prepared")); }
    private CharacterController controller() {
        var config=new CharacterConfig();config.additiveEnabled(false);config.springsEnabled(false);
        return new CharacterController(asset,config);
    }
    @Test public void upperAndLowerTorsoStayAttachedAcrossClips() {
        var c=controller();c.reset();
        int pelvis=asset.roles.get("pelvis"),spine=asset.roles.get("spine"),root=asset.roles.get("bodyRoot");
        assertEquals(root,asset.nodes[pelvis].parent());assertEquals(root,asset.nodes[spine].parent());
        double restGap=distance(world(c.currentPose())[pelvis],world(c.currentPose())[spine]);
        for(String clip:asset.clips.keySet())for(int frame=0;frame<=4;frame++) {
            c.setPreview(asset.clips.get(clip).duration()*frame/4,clip,null,0,0,0,false);
            var w=world(c.currentPose());
            assertEquals(clip+" torso attachment",restGap,distance(w[pelvis],w[spine]),1e-5);
            for(int i:new int[]{pelvis,spine})assertArrayEquals(clip+" branch offset",asset.nodes[i].translation(),c.currentPose().translation[i],1e-5f);
        }
    }
    @Test public void fallingOutOfACrouchDoesNotPullTheTorsoApartDuringCrossfade() {
        var c=controller();c.reset();int pelvis=asset.roles.get("pelvis"),spine=asset.roles.get("spine");
        double restGap=distance(world(c.currentPose())[pelvis],world(c.currentPose())[spine]);
        Object owner=new Object(),session=new Object();
        c.tick(new CharacterController.Snapshot(session,owner,0,0,0,0,0,true,false,true,false,false,false,0,null,false,false));
        c.frame(1,1,.1f,0,0);
        c.tick(new CharacterController.Snapshot(session,owner,1,0,0,0,-.1f,false,false,true,false,false,false,0,null,false,false));
        for(int frame=2;frame<10;frame++) {
            c.frame(frame,1,.025f,0,0);var w=world(c.currentPose());
            assertEquals("crouch-to-fall blend "+frame,restGap,distance(w[pelvis],w[spine]),1e-5);
        }
    }

    @Test public void animatedClawsKeepTheirOriginalSurfaceProportions() {
        var c=controller();c.reset();var rest=world(c.currentPose());
        Set<Integer> fingers=new HashSet<>();asset.roles.forEach((role,node)->{if(role.startsWith("finger."))fingers.add(node);});
        for(String clip:new String[]{"idle","crouchIdle","fall","swordIdle","swing"})for(boolean holding:new boolean[]{false,true}) {
            c.setPreview(asset.clips.get(clip).duration()*.25,clip,null,0,0,0,holding);var posed=world(c.currentPose());
            List<Double> ratios=new ArrayList<>();
            for(var primitive:asset.primitives) {
                var skin=asset.skins[primitive.skin()];int[] indices=primitive.indices();
                float[] bind=skin(primitive,rest),now=skin(primitive,posed);boolean[] selected=new boolean[bind.length/3];
                for(int v=0;v<selected.length;v++) {float sum=0;for(int k=0;k<4;k++)if(fingers.contains(skin.joints()[(int)primitive.joints()[v*4+k]]))sum+=primitive.weights()[v*4+k];selected[v]=sum>.5f;}
                for(int t=0;t<indices.length;t+=3)for(int k=0;k<3;k++) {
                    int a=indices[t+k],b=indices[t+(k+1)%3];if(!selected[a]||!selected[b])continue;
                    double original=edge(bind,a,b);if(original<=asset.bodyHeight*.0005)continue;
                    ratios.add(edge(now,a,b)/original);
                }
            }
            Collections.sort(ratios);assertFalse(ratios.isEmpty());
            assertTrue(clip+" holding="+holding+" claw surface p95 stretch="+ratios.get((int)(ratios.size()*.95)),ratios.get((int)(ratios.size()*.95))<1.6);
        }
    }
    @Test public void bindHandReachMatchesTheOriginalFbxGeometry() {
        var c=controller();c.reset();var w=world(c.currentPose());
        for(String side:new String[]{"left","right"}) {
            Set<Integer> fingers=new HashSet<>();String suffix=side.equals("left")?".L":".R";
            asset.roles.forEach((role,node)->{if(role.startsWith("finger.")&&role.endsWith(suffix))fingers.add(node);});
            Matrix4f wrist=w[asset.roles.get(side+"Hand")];double radius=0;
            for(var primitive:asset.primitives) {
                float[] points=skin(primitive,w);var joints=asset.skins[primitive.skin()].joints();
                for(int v=0;v<points.length/3;v++) {
                    float selected=0;for(int k=0;k<4;k++)if(fingers.contains(joints[(int)primitive.joints()[v*4+k]]))selected+=primitive.weights()[v*4+k];
                    if(selected>.5f)radius=Math.max(radius,Math.sqrt(Math.pow(points[v*3]-wrist.m30,2)+Math.pow(points[v*3+1]-wrist.m31,2)+Math.pow(points[v*3+2]-wrist.m32,2)));
                }
            }
            assertEquals(side+" wrist-to-claw reach from original FBX",.01663957,radius,2e-6);
        }
    }

    private static double edge(float[] points,int a,int b) {double x=points[a*3]-points[b*3],y=points[a*3+1]-points[b*3+1],z=points[a*3+2]-points[b*3+2];return Math.sqrt(x*x+y*y+z*z);}
    private static double distance(Matrix4f a,Matrix4f b) {return Math.sqrt(Math.pow(a.m30-b.m30,2)+Math.pow(a.m31-b.m31,2)+Math.pow(a.m32-b.m32,2));}
    private static float[] skin(CharacterAsset.Primitive primitive,Matrix4f[] world) {
        var skin=asset.skins[primitive.skin()];Matrix4f m=new Matrix4f();float[] out=new float[primitive.positions().length];
        for(int v=0;v<out.length/3;v++)for(int k=0;k<4;k++) {
            float weight=primitive.weights()[v*4+k];if(weight==0)continue;int j=(int)primitive.joints()[v*4+k];Matrix4f.mul(world[skin.joints()[j]],skin.inverse()[j],m);
            float x=primitive.positions()[v*3],y=primitive.positions()[v*3+1],z=primitive.positions()[v*3+2];
            out[v*3]+=(m.m00*x+m.m10*y+m.m20*z+m.m30)*weight;out[v*3+1]+=(m.m01*x+m.m11*y+m.m21*z+m.m31)*weight;out[v*3+2]+=(m.m02*x+m.m12*y+m.m22*z+m.m32)*weight;
        }return out;
    }
    private static Matrix4f[] world(CharacterController.Pose p) {
        Matrix4f[] world=new Matrix4f[asset.nodes.length];
        for(int i:asset.nodeOrder) {
            float[] t=p.translation[i],q=p.rotation[i],s=p.scale[i];float x=q[0],y=q[1],z=q[2],w=q[3];Matrix4f m=new Matrix4f();
            m.m00=(1-2*(y*y+z*z))*s[0];m.m01=2*(x*y+z*w)*s[0];m.m02=2*(x*z-y*w)*s[0];
            m.m10=2*(x*y-z*w)*s[1];m.m11=(1-2*(x*x+z*z))*s[1];m.m12=2*(y*z+x*w)*s[1];
            m.m20=2*(x*z+y*w)*s[2];m.m21=2*(y*z-x*w)*s[2];m.m22=(1-2*(x*x+y*y))*s[2];m.m30=t[0];m.m31=t[1];m.m32=t[2];
            int parent=asset.nodes[i].parent();world[i]=parent<0?m:Matrix4f.mul(world[parent],m,new Matrix4f());
        }return world;
    }
}
