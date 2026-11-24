package myau.render.boot;

import static org.junit.Assert.*;
import org.junit.Test;

public class BootSceneTest {
    @Test public void progressPreservesUnknownAndClampsCompletedValues() {
        assertTrue(Float.isNaN(BootScene.progressFraction(-1)));
        assertEquals(0,BootScene.progressFraction(0),0);
        assertEquals(.57f,BootScene.progressFraction(57),.0001f);
        assertEquals(1,BootScene.progressFraction(120),0);
    }
    @Test public void referenceAndNarrowLayoutsKeepTheCompositionAndFooterVisible() {
        for(int[] size:new int[][]{{690,394},{1920,1080},{3840,2160},{200,600},{320,180}}) {
            BootScene.Layout box=BootScene.layout(size[0],size[1]);
            assertTrue(box.centerX()-75>=0);
            assertTrue(box.catY()>0);
            assertTrue(box.barY()>box.catY()+150);
            assertTrue(box.footerBaseline()>box.spinnerY()+25);
            assertEquals(size[1],box.height()*box.scale(),.001f);
        }
        assertThrows(IllegalArgumentException.class,()->BootScene.layout(0,394));
    }
    @Test public void rotationMovesClockwiseAndWrapsWithoutDrift() {
        assertEquals(0,BootScene.spinnerAngle(0),0);
        assertEquals(Math.PI/2,BootScene.spinnerAngle(275_000_000L),.0001);
        assertEquals(0,BootScene.spinnerAngle(1_100_000_000L),0);
    }
}
