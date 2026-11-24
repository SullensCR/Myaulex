package myau.render.character;

import java.nio.file.Path;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.junit.*;
import static org.junit.Assert.*;

public class CharacterPipelineTest {
    private static CharacterAsset asset;
    private final Object world = new Object(), owner = new Object();

    @BeforeClass public static void loadAssets() throws Exception {
        Bootstrap.register();
        asset = CharacterAsset.load(Path.of("Assets/custom-models/pulchra-prepared"));
    }
    private CharacterConfig config() {
        var config = new CharacterConfig(); config.additiveEnabled(false); config.springsEnabled(false); return config;
    }
    private CharacterController controller(CharacterConfig config) {
        var controller = new CharacterController(asset, config); controller.baseClip("walk"); return controller;
    }
    private CharacterController.Snapshot tick(int tick, double z, boolean attacking, Object held) {
        return new CharacterController.Snapshot(world, owner, tick, 0, z, 0, 0, true,
                false, false, attacking, false, false, 0, held, false, false);
    }
    private static float[][] copy(float[][] values) { return java.util.Arrays.stream(values).map(float[]::clone).toArray(float[][]::new); }
    private static void same(float[][] expected, float[][] actual, float tolerance) {
        assertEquals(expected.length, actual.length);
        for (int i=0;i<expected.length;i++) assertArrayEquals("node "+i, expected[i], actual[i], tolerance);
    }
    private void warm(CharacterController controller) {
        controller.tick(tick(0, 0, false, null));
        for(int k=1;k<=5;k++) { controller.tick(tick(k, .04*k, false, null)); controller.frame(k,1,.05f,0,0); }
    }

    @Test public void walkingContainsAndPublishesTorsoArmsWristsAndLegs() {
        var controller=controller(config());warm(controller);
        float[][] before=copy(controller.currentPose().rotation);
        controller.tick(tick(6,.2+asset.clips.get("walk").stride()*.25,false,null));
        controller.frame(6,1,.05f,0,0);
        for(String role:new String[]{"spine","spine1","leftUpperArm","rightUpperArm","leftForearm","rightForearm","leftHand","rightHand","leftThigh","rightThigh"}) {
            int node=asset.roles.get(role);
            assertTrue("authored walk channel for "+role,asset.clips.get("walk").channels().stream().anyMatch(c->c.node()==node&&c.path().equals("rotation")));
            float difference=0;for(int k=0;k<4;k++)difference+=Math.abs(before[node][k]-controller.currentPose().rotation[node][k]);
            assertTrue("published walk moves "+role,difference>1e-5f);
        }
    }

    @Test public void travelledWorldStrideCompletesExactlyOneCycle() {
        var controller=controller(config()); warm(controller);
        float[][] before=copy(controller.currentPose().rotation);
        double stride=asset.clips.get("walk").stride(); assertTrue(stride>0);
        controller.tick(tick(6,.2+stride,false,null)); controller.frame(6,1,.05f,0,0);
        same(before,controller.currentPose().rotation,2e-4f);
    }
    @Test public void changingSizeChangesStrideDistanceNotAnimationSpeedByTime() {
        var normal=controller(config()); var largeConfig=config();largeConfig.scaleMultiplier(2);
        var large=controller(largeConfig);
        normal.tick(tick(0,0,false,null));large.tick(tick(0,0,false,null));
        double stride=asset.clips.get("walk").stride();
        for(int k=1;k<=6;k++) {
            normal.tick(tick(k,stride*k/12,false,null));large.tick(tick(k,stride*k/6,false,null));
            normal.frame(k,1,.05f,0,0);large.frame(k,1,.05f,0,0);
        }
        same(normal.currentPose().rotation,large.currentPose().rotation,2e-4f);
    }
    @Test public void partialTickInterpolatesTravelAndDrawQueriesAreReadOnly() {
        var controller=controller(config());warm(controller);
        controller.tick(tick(6,.2+asset.clips.get("walk").stride()*.25,false,null));
        controller.frame(6,0,0,0,0);float[][] start=copy(controller.currentPose().rotation);
        controller.frame(7,1,0,0,0);float[][] end=copy(controller.currentPose().rotation);
        assertFalse(java.util.Arrays.deepEquals(start,end));
        controller.renderPose(40,-20);controller.renderPose(-40,20);
        same(end,controller.currentPose().rotation,0);
    }
    @Test public void duplicateFrameNeverAdvancesThePublishedPose() {
        var controller=controller(config());warm(controller);
        float[][] before=copy(controller.currentPose().rotation);
        controller.frame(5,1,1,0,0);same(before,controller.currentPose().rotation,0);
    }
    @Test public void rapidSwordEventsKeepTheSameActionClock() {
        var controller=controller(config());ItemStack sword=new ItemStack(Items.diamond_sword);
        controller.tick(tick(0,0,true,sword));controller.startSword(100,owner,0,sword);
        controller.frame(1,1,.2f,0,0);float[][] before=copy(controller.currentPose().rotation);
        controller.startSword(101,owner,0,sword);controller.frame(2,1,0,0,0);
        same(before,controller.currentPose().rotation,1e-5f);
    }
    @Test public void swordActionClockDoesNotSlowDownAfterAFrameStall() {
        var dense=controller(config());var stalled=controller(config());ItemStack sword=new ItemStack(Items.diamond_sword);
        dense.tick(tick(0,0,true,sword));stalled.tick(tick(0,0,true,sword));
        dense.startSword(100,owner,0,sword);stalled.startSword(100,owner,0,sword);
        for(int k=1;k<=6;k++)dense.frame(k,1,.05f,0,0);
        stalled.frame(1,1,.3f,0,0);
        same(dense.currentPose().rotation,stalled.currentPose().rotation,2e-4f);
    }
    @Test public void pureLookYawTurnsHorizontallyRatherThanRollingTheRig() {
        var controller=controller(config());warm(controller);int head=asset.roles.get("head");
        float[] before=worldRotation(controller.renderPose(0,0),head);
        float[] after=worldRotation(controller.renderPose(45,0),head);
        assertEquals(upY(before),upY(after),2e-4f);
        assertFalse(java.util.Arrays.equals(before,after));
    }
    @Test public void resetRemovesPendingActionsAndRestoresFiniteUnitRotations() {
        var controller=controller(config());warm(controller);controller.trigger("throw",100);
        controller.reset();assertNull(controller.activeActionId());assertNull(controller.lastActionEvent());
        for(float[] q:controller.currentPose().rotation) {
            double norm=0;for(float v:q){assertTrue(Float.isFinite(v));norm+=v*v;}
            assertEquals(1,norm,1e-4);
        }
    }
    private static float upY(float[] q) { return 1-2*(q[0]*q[0]+q[2]*q[2]); }
    private static float[] worldRotation(CharacterController.Pose pose,int node) {
        float[] local=pose.rotation[node];int parent=asset.nodes[node].parent();
        if(parent<0)return local.clone();float[] p=worldRotation(pose,parent);
        return new float[]{p[3]*local[0]+p[0]*local[3]+p[1]*local[2]-p[2]*local[1],
                p[3]*local[1]-p[0]*local[2]+p[1]*local[3]+p[2]*local[0],
                p[3]*local[2]+p[0]*local[1]-p[1]*local[0]+p[2]*local[3],
                p[3]*local[3]-p[0]*local[0]-p[1]*local[1]-p[2]*local[2]};
    }
}
