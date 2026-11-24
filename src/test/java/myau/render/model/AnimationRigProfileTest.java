package myau.render.model;

import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import static org.junit.Assert.*;

public class AnimationRigProfileTest {
    private static final Path ASSET=Paths.get("Assets/custom-models/glaceon-prepared");
    @Test public void profileMatchesExistingStanceAndGrip() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(ASSET);
        assertNotNull(mesh.profile); assertEquals(1.24f,mesh.profile.scale,0);
        for(boolean held:new boolean[]{false,true}) {
            var expected=GlaceonPose.map(held?GlaceonPose.Kind.GRIP:GlaceonPose.Kind.NEUTRAL);
            assertEquals(expected.keySet(),mesh.profile.pose(held).keySet());
            for(String bone:expected.keySet()) {
                assertArrayEquals(expected.get(bone).translation(),mesh.profile.pose(held).get(bone).translation(),1e-7f);
                assertArrayEquals(expected.get(bone).rotation(),mesh.profile.pose(held).get(bone).rotation(),1e-7f);
            }
        }
    }
    @Test public void hingeFlexionKeepsPivotsLengthsAndOtherSide() throws Exception {
        GlaceonMesh mesh=GlaceonMesh.load(ASSET); var frame=mesh.newFrame();
        assertThrows(IllegalArgumentException.class,()->mesh.skinDebugFrame(frame,"knee.L",180));
        for(String hinge:new String[]{"elbow.R","elbow.L","knee.R","knee.L"}) {
            boolean knee=hinge.startsWith("knee"); String side=hinge.substring(hinge.length()-1),opposite=side.equals("R")?"L":"R";
            String joint=(knee?"shin.":"forearm.")+side, tip=(knee?"foot.":"hand.")+side;
            mesh.skinDebugFrame(frame,null,0);
            float[] pivot=mesh.debugJoint(joint),end=mesh.debugJoint(tip),other=mesh.debugJoint((knee?"foot.":"hand.")+opposite);
            float length=distance(pivot,end);
            for(float angle:new float[]{0,10,-10,35}) {
                mesh.skinDebugFrame(frame,hinge,angle); float[] result=mesh.debugJoint(tip);
                assertArrayEquals(hinge+" pivot",pivot,mesh.debugJoint(joint),1e-5f);
                assertArrayEquals(hinge+" opposite limb",other,mesh.debugJoint((knee?"foot.":"hand.")+opposite),1e-5f);
                assertEquals(hinge+" segment length",length,distance(pivot,result),1e-5f);
                assertEquals(hinge+" no side twist",end[0],result[0],1e-5f);
                for(float value:result) assertTrue(Float.isFinite(value));
                if(angle>0) assertTrue(hinge+" flexion direction",knee?result[2]>end[2]:result[2]<end[2]);
                if(angle<0) assertTrue(hinge+" negative control",knee?result[2]<end[2]:result[2]>end[2]);
            }
            mesh.skinDebugFrame(frame,hinge,0); assertArrayEquals(end,mesh.debugJoint(tip),1e-6f);
        }
    }
    @Test public void malformedProfilesFailBeforeSkinning() throws Exception {
        JsonObject d=new JsonParser().parse(Files.readString(ASSET.resolve("animation-profile.json"))).getAsJsonObject();
        JsonArray nodes=new JsonParser().parse(Files.readString(ASSET.resolve("scene.gltf"))).getAsJsonObject().getAsJsonArray("nodes");
        Path temp=Files.createTempFile("rig-invalid-",".json");
        try {
            d.getAsJsonObject("roles").addProperty("head","missing");
            Files.write(temp,d.toString().getBytes(StandardCharsets.UTF_8));
            assertThrows(java.io.IOException.class,()->AnimationRigProfile.load(temp,nodes));
            d.getAsJsonObject("roles").addProperty("head","bip_head");
            d.getAsJsonObject("hinges").getAsJsonObject("elbow.R").add("axis",new JsonParser().parse("[0,0,0]"));
            Files.write(temp,d.toString().getBytes(StandardCharsets.UTF_8));
            assertThrows(java.io.IOException.class,()->AnimationRigProfile.load(temp,nodes));
        } finally { Files.deleteIfExists(temp); }
    }
    private static float distance(float[] a,float[] b) { double x=a[0]-b[0],y=a[1]-b[1],z=a[2]-b[2]; return (float)Math.sqrt(x*x+y*y+z*z); }
}
