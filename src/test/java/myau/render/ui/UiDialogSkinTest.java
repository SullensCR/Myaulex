package myau.render.ui;

import java.awt.Shape;
import org.junit.Test;
import static org.junit.Assert.*;

public class UiDialogSkinTest {
    @Test public void footerHugsUnequalLabelsAndCentersTheWholeGroup() {
        UiRect panel=new UiRect(80,30,278,151);
        var frame=UiDialog.Frame.COMPACT;
        var a=frame.footer(panel,30,48);
        assertEquals(10,(a.cancel().width()-30)/2,.001f);
        assertEquals(10,(a.primary().width()-48)/2,.001f);
        assertEquals(frame.buttonGap(),a.primary().x()-a.cancel().x()-a.cancel().width(),.001f);
        assertEquals(panel.x()+panel.width()/2,
                (a.cancel().x()+a.primary().x()+a.primary().width())/2,.001f);
        var wider=frame.footer(panel,30,70);
        assertEquals(a.cancel().width(),wider.cancel().width(),.001f);
        assertEquals(22,wider.primary().width()-a.primary().width(),.001f);
        var single=frame.action(panel,44);
        assertEquals(64,single.width(),.001f);
        assertEquals(panel.x()+panel.width()/2,single.x()+single.width()/2,.001f);
    }

    @Test public void bowedOutlineKeepsItsCornerInsetsWhenResized() {
        for (float[] size : new float[][]{{278,151},{360,460},{540,270}}) {
            Shape p = UiDialogSkin.outline(size[0],size[1]);
            assertFalse(p.contains(0,0));
            assertTrue(p.contains(size[0]/2,size[1]/2));
            assertTrue(p.contains(size[0]/2,1));
            assertFalse(p.contains(12,1));
            assertTrue(p.contains(12,12));
            assertFalse(p.contains(size[0]+1,size[1]/2));
        }
    }
    @Test public void panelBorderStaysInsideAndWarmCallsReuseMasks() {
        var r = new UiRect(0,0,278,151);
        var a = UiDialogSkin.masks(r,1,true,false);
        var b = UiDialogSkin.masks(new UiRect(100,50,278,151),1,true,false);
        assertSame(a,b);
        int outlinePixels=0;
        for(int y=0;y<a.fill().getHeight();y++) for(int x=0;x<a.fill().getWidth();x++) {
            int fill=a.fill().getRGB(x,y)>>>24, border=a.border().getRGB(x,y)>>>24;
            if(border>0) {assertTrue(fill>0);outlinePixels++;}
        }
        assertTrue(outlinePixels>500);
        assertEquals(0,a.border().getRGB(139,75)>>>24);
        int pad=Math.round(a.shadowPadding()/2);
        assertEquals(0,a.shadow().getRGB(139/2+pad,75/2+pad)>>>24);
        assertTrue((a.shadow().getRGB(139/2+pad,pad-2)>>>24)>0);
    }
    @Test public void fieldHighlightTracksItsSilhouetteAtFractionalScales() {
        for(float scale:new float[]{1,1.5f,2}) {
            var a=UiDialogSkin.masks(new UiRect(0,0,48,25),scale,false,true);
            assertEquals(0,a.border().getRGB(0,0)>>>24);
            float columnCoverage=0;
            int middle=a.border().getWidth()/2;
            for(int y=0;y<a.border().getHeight();y++) {
                columnCoverage+=(a.border().getRGB(middle,y)>>>24)/255f;
                for(int x=0;x<a.border().getWidth();x++)
                    if((a.border().getRGB(x,y)>>>24)>0)assertTrue((a.fill().getRGB(x,y)>>>24)>0);
            }
            assertEquals(1.4f,columnCoverage/scale,.2f);
        }
    }

    @Test public void insetEffectsAreClippedAndFaceOppositeDirections() {
        var a=UiDialogSkin.masks(new UiRect(0,0,58,20),1,false,false);
        assertTrue((a.top().getRGB(29,0)>>>24)>(a.top().getRGB(29,19)>>>24));
        assertTrue((a.bottom().getRGB(29,19)>>>24)>(a.bottom().getRGB(29,0)>>>24));
        assertEquals(0,a.top().getRGB(0,0)>>>24);
        assertEquals(0,a.bottom().getRGB(0,0)>>>24);
    }

    @Test public void rectangularChoiceEffectsAndOutlineFollowTheSameCorners() {
        var rect = new UiRect(0,0,216,40);
        for(float scale:new float[]{1,1.5f,2}) {
            var row = UiDialogSkin.buttonMasks(rect,scale,6);
            var pill = UiDialogSkin.masks(rect,scale,false,false);
            assertNotSame(row,pill);
            assertTrue((row.fill().getRGB(Math.round(8*scale),Math.round(scale))>>>24)
                    >(pill.fill().getRGB(Math.round(8*scale),Math.round(scale))>>>24));
            for(var mask:new java.awt.image.BufferedImage[]{row.border(),row.top(),row.bottom(),row.softTop()})
                for(int y=0;y<mask.getHeight();y++) for(int x=0;x<mask.getWidth();x++)
                    if((mask.getRGB(x,y)>>>24)>0) assertTrue((row.fill().getRGB(x,y)>>>24)>0);
        }
    }
}
