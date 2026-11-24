package myau.network.server;

import java.util.List;
import myau.render.serverlist.ServerCardMotion;
import myau.render.ui.UiMotion;
import org.junit.Test;
import static org.junit.Assert.*;

public class ServerCardMotionTest {
    @Test public void widthAndSaturationEaseQuicklyWhileTheTextSwapsAtZeroOpacity() {
        for(int fps:new int[]{30,60,144}) {
            var motion=new ServerCardMotion();var old=List.of("Pinging…","server.example");var next=List.of("New MOTD","Second line");
            motion.update(old,250,false,UiMotion.Mode.FULL,0);
            var start=motion.update(next,450,true,UiMotion.Mode.FULL,0);assertEquals(old,start.lines());assertEquals(1,start.opacity(),0);
            var middle=motion.update(next,450,true,UiMotion.Mode.FULL,35_000_000);assertEquals(.5,middle.opacity(),.001);assertTrue(middle.width()>250&&middle.width()<450);
            for(long now=35_000_000;now<70_000_000;now+=1_000_000_000/fps)motion.update(next,450,true,UiMotion.Mode.FULL,now);
            middle=motion.update(next,450,true,UiMotion.Mode.FULL,70_000_000);assertEquals(next,middle.lines());assertEquals(0,middle.opacity(),0);assertEquals(350,middle.width(),.001);
            assertEquals(.5,motion.update(next,450,true,UiMotion.Mode.FULL,80_000_000).saturation(),.001);
            assertEquals(.5,motion.update(next,450,true,UiMotion.Mode.FULL,120_000_000).opacity(),.001);
            var end=motion.update(next,450,true,UiMotion.Mode.FULL,170_000_000);assertEquals(450,end.width(),0);assertEquals(1,end.saturation(),0);assertEquals(1,end.opacity(),0);
        }
    }
    @Test public void updatesDuringFadeOutUseTheLatestTextAndReversalsRemainContinuous() {
        var motion=new ServerCardMotion();var original=List.of("Original");var replacement=List.of("Replacement");var latest=List.of("Latest");
        motion.update(original,300,true,UiMotion.Mode.FULL,0);motion.update(replacement,500,false,UiMotion.Mode.FULL,0);
        var before=motion.update(replacement,500,false,UiMotion.Mode.FULL,35_000_000);
        var reversed=motion.update(latest,250,true,UiMotion.Mode.FULL,35_000_000);
        assertEquals(before.width(),reversed.width(),0);assertEquals(before.saturation(),reversed.saturation(),0);assertEquals(before.opacity(),reversed.opacity(),0);
        assertEquals(latest,motion.update(latest,250,true,UiMotion.Mode.FULL,70_000_000).lines());
        motion.update(original,300,true,UiMotion.Mode.FULL,80_000_000);
        var restored=motion.update(latest,300,true,UiMotion.Mode.FULL,90_000_000);assertEquals(latest,restored.lines());
        assertEquals(1,motion.update(latest,300,true,UiMotion.Mode.FULL,190_000_000).opacity(),0);
    }
    @Test public void motionPolicyChangesKeepSelectionAndFinalValuesTruthful() {
        var motion=new ServerCardMotion();motion.update(List.of("Old"),250,false,UiMotion.Mode.FULL,0);
        var reduced=motion.update(List.of("New"),500,true,UiMotion.Mode.REDUCED,0);assertEquals(500,reduced.width(),0);assertEquals(0,reduced.saturation(),0);
        var off=motion.update(List.of("Newest"),300,false,UiMotion.Mode.OFF,20_000_000);assertEquals(List.of("Newest"),off.lines());assertEquals(300,off.width(),0);assertEquals(0,off.saturation(),0);assertEquals(1,off.opacity(),0);
    }
}
