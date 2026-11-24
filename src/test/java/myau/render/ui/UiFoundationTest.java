package myau.render.ui;

import static org.junit.Assert.*;
import java.awt.image.BufferedImage;
import org.junit.Test;

public class UiFoundationTest {
    @Test public void roundedClipHitBoundsKeepTheCornersEmptyAtEveryScale() {
        for (float scale : new float[]{.75f,1,1.25f,2}) {
            UiRect r=new UiRect(10*scale,20*scale,48*scale,48*scale);
            assertFalse(r.containsRounded(11*scale,21*scale,24*scale));
            assertTrue(r.containsRounded(34*scale,20*scale,24*scale));
            assertTrue(r.containsRounded(34*scale,44*scale,24*scale));
            assertFalse(r.containsRounded(58*scale,44*scale,24*scale));
        }
        assertFalse(new UiRect(0,0,0,10).containsRounded(0,5,4));
    }
    @Test public void continuousCornersFillTheDiagonalButKeepTheCapCircular() {
        UiRect panel=new UiRect(0,0,100,100), capsule=new UiRect(0,0,100,24);
        assertFalse(panel.containsRounded(4,4,20,0));
        assertTrue(panel.containsRounded(4,4,20,UiCorners.SMOOTHING));
        for(float smoothing : new float[]{0,UiCorners.SMOOTHING,1}) {
            assertFalse(capsule.containsRounded(1,1,12,smoothing));
            assertTrue(capsule.containsRounded(12,1,12,smoothing));
        }
    }
    @Test public void nestedSurfacesRestoreOwnershipWithoutInitializingGraphics() {
        UiRenderer ui=new UiRenderer();
        ui.enterSurface(UiRenderer.Surface.BOOT,null);
        ui.enterSurface(UiRenderer.Surface.SCREEN,this);
        assertEquals(UiRenderer.Surface.SCREEN,ui.surface());
        assertEquals(getClass().getName(),ui.surfaceIdentity());
        ui.leaveSurface(); assertEquals(UiRenderer.Surface.BOOT,ui.surface());
        ui.leaveSurface(); assertNull(ui.surface()); assertEquals("none",ui.surfaceIdentity());
        assertTrue(ui.status().contains("Graphics pending"));
        ui.close(); ui.close();
    }
    @Test public void emptyClipRejectsInputAndAdjacentEdgeDoesNotOverlap() {
        UiRect viewport=new UiRect(0,0,100,80);
        UiRect visible=viewport.intersect(new UiRect(80,60,40,40));
        assertTrue(visible.contains(99,79)); assertFalse(visible.contains(100,79));
        assertTrue(viewport.intersect(new UiRect(100,0,20,20)).empty());
        assertFalse(new UiRect(0,0,0,20).contains(0,10));
    }
    @Test public void transitionSettlesAndReversalKeepsTheCurrentPosition() {
        UiTransition transition=new UiTransition(100,0);
        transition.set(true,10);
        assertFalse(transition.isSettled(60));
        assertEquals(.5f,transition.value(60),.0001f);
        transition.set(false,60);
        assertEquals(.5f,transition.value(60),.0001f);
        assertTrue(transition.isSettled(160));
        assertEquals(0,transition.value(160),.0001f);
    }
    @Test public void maskShadowHasSoftCoverageOutsideSourceAndTransparentPadding() {
        BufferedImage source=new BufferedImage(5,5,BufferedImage.TYPE_INT_ARGB);
        source.setRGB(2,2,0xffff0000);
        BufferedImage shadow=UiMasks.shadow(source,0,2);
        int centerX=shadow.getWidth()/2,centerY=shadow.getHeight()/2;
        int center=shadow.getRGB(centerX,centerY)>>>24;
        int adjacent=shadow.getRGB(centerX+1,centerY)>>>24;
        int distant=shadow.getRGB(centerX+5,centerY)>>>24;
        assertTrue(center>adjacent && adjacent>distant);
        assertTrue(adjacent>0); assertEquals(0,shadow.getRGB(0,0)>>>24);
        assertEquals(0xffffff,shadow.getRGB(centerX,centerY)&0xffffff);
        assertEquals(0xffff0000,source.getRGB(2,2));
    }
    @Test public void iconContainsAntialiasedRoundStrokeCoverage() {
        BufferedImage image=UiMasks.exitIcon(19);
        int partial=0,solid=0;
        for(int y=0;y<image.getHeight();y++) for(int x=0;x<image.getWidth();x++) {
            int alpha=image.getRGB(x,y)>>>24;
            if(alpha>0 && alpha<255) partial++;
            if(alpha==255) solid++;
        }
        assertTrue(partial>10); assertTrue(solid>10);
        for(int x=0;x<image.getWidth();x++) assertEquals(0,image.getRGB(x,0)>>>24);
    }
}
