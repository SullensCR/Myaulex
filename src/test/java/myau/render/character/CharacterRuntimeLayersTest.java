package myau.render.character;

import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

/** CPU-only checks for authored action ownership, transition time and held-item grip. */
public class CharacterRuntimeLayersTest {
    private static CharacterAsset asset;
    private static final Object WORLD=new Object(),OWNER=new Object();

    @BeforeClass public static void load() throws Exception {
        Bootstrap.register();asset=CharacterAsset.load(Path.of("Assets/custom-models/pulchra-prepared"));
    }
    private CharacterConfig config() {
        CharacterConfig c=new CharacterConfig();c.additiveEnabled(false);c.springsEnabled(false);return c;
    }
    private CharacterController controller(CharacterConfig config) { return new CharacterController(asset,config); }
    private CharacterController.Snapshot snapshot(int tick,double z,boolean grounded,boolean sneaking,Object held) {
        return new CharacterController.Snapshot(WORLD,OWNER,tick,0,z,0,grounded?0:-.08f,grounded,false,sneaking,
                false,false,false,0,held,false,false);
    }
    @Test public void stationaryActionUsesItsAuthoredLowerBodyChannels() {
        int thigh=asset.roles.get("leftThigh");
        assertTrue("place must include coordinated lower-body channels",
                asset.clips.get("place").channels().stream().anyMatch(c->c.node()==thigh));
        var layered=controller(config());var base=controller(config());
        for(int i=0;i<2;i++){layered.tick(snapshot(i,0,true,false,null));base.tick(snapshot(i,0,true,false,null));}
        layered.trigger("place",1);layered.frame(1,1,.12f,0,0);base.frame(1,1,.12f,0,0);
        assertFalse("stationary placement should move the thigh",Arrays.equals(base.currentPose().rotation[thigh],layered.currentPose().rotation[thigh]));
    }

    @Test public void locomotionKeepsTheAuthoredWalkLegsDuringActions() {
        int thigh=asset.roles.get("leftThigh");
        assertTrue(asset.clips.get("place").channels().stream().anyMatch(c->c.node()==thigh));
        var layered=controller(config());var base=controller(config());layered.baseClip("walk");base.baseClip("walk");
        for(int i=0;i<3;i++) {double z=i*.08;layered.tick(snapshot(i,z,true,false,null));base.tick(snapshot(i,z,true,false,null));}
        layered.trigger("place",1);layered.frame(1,1,.08f,0,0);base.frame(1,1,.08f,0,0);
        assertArrayEquals("walking leg is owned by locomotion",base.currentPose().rotation[thigh],layered.currentPose().rotation[thigh],1e-6f);
    }

    @Test public void nonloopLandingStartsAtItsFirstKeyAndAdvancesFromTransitionTime() {
        var c=controller(config());c.tick(snapshot(0,0,false,false,null));c.frame(1,1,.1f,0,0);
        c.tick(snapshot(1,0,true,false,null));assertEquals("land",c.currentBaseClip());
        c.frame(2,0,0,0,0);assertEquals(0,c.currentBasePhase(0),1e-6);
        c.frame(3,0,.05f,0,0);
        assertEquals(.05/asset.clips.get("land").duration(),c.currentBasePhase(0),.02);
    }

    @Test public void previewHonorsBaseToggleAndGenericGripWithoutSelectingSwordIdle() {
        var cfg=config();var c=controller(cfg);
        c.setPreview(0,"idle",null,0,0,0,true);
        assertEquals("generic held items must not replace the selected base", "idle",c.currentBaseClip());
        for(var e:asset.gripPose.entrySet())assertArrayEquals(e.getValue(),c.currentPose().rotation[e.getKey()],1e-5f);
        cfg.baseEnabled(false);
        c.setPreview(.1,"walk",null,0,0,0,false);
        for(int i=0;i<asset.nodes.length;i++)assertArrayEquals(asset.nodes[i].rotation(),c.currentPose().rotation[i],1e-5f);
    }

    @Test public void swordIdleIsSelectedForLiveSwordButNotOtherItems() {
        var c=controller(config());ItemStack sword=new ItemStack(Items.diamond_sword);
        c.tick(snapshot(0,0,true,false,sword));assertEquals("swordIdle",c.currentBaseClip());
        c.tick(snapshot(1,0,true,false,new ItemStack(Items.apple)));assertEquals("idle",c.currentBaseClip());
    }

    @Test public void previewSecondarySpringsRespondToTheResolvedPoseHistory() {
        var enabled=config();enabled.springsEnabled(true);
        var springing=controller(enabled);var reference=controller(config());
        for(int i=0;i<=36;i++) {
            double time=i/60d;
            springing.setPreview(time,"walk",null,0,0,0,false);
            reference.setPreview(time,"walk",null,0,0,0,false);
        }
        boolean changed=false;
        for(int[][] group:asset.secondaryChains.values())for(int[] chain:group)for(int node:chain)
            changed|=!Arrays.equals(springing.currentPose().rotation[node],reference.currentPose().rotation[node]);
        assertTrue("secondary pose must respond to sampled parent motion",changed);
    }
    @Test public void crouchingBackwardsUsesAReversedDistanceDrivenWalk() {
        var c=controller(config());
        c.tick(snapshot(0,0,true,true,null));
        c.tick(snapshot(1,-.04,true,true,null));c.frame(1,1,.1f,0,0);
        assertEquals("crouchWalk",c.currentBaseClip());
        int thigh=asset.roles.get("leftThigh");float[] before=c.currentPose().rotation[thigh].clone();
        c.tick(snapshot(2,-.08,true,true,null));c.frame(2,1,.1f,0,0);
        assertFalse("backward crouch must not slide in idle",Arrays.equals(before,c.currentPose().rotation[thigh]));
    }
}
