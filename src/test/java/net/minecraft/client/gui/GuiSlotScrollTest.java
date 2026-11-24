package net.minecraft.client.gui;

import myau.render.ui.UiMotion;
import org.junit.Test;
import static org.junit.Assert.*;

public class GuiSlotScrollTest {
    private static final class List extends GuiSlot {
        long now;
        int count=30;
        UiMotion.Mode mode=UiMotion.Mode.FULL;
        List() {super(null,300,200,10,180,20);}
        @Override protected long scrollTime() {return now;}
        @Override protected UiMotion.Mode scrollMotion() {return mode;}
        @Override protected int getSize() {return count;}
        @Override protected void elementClicked(int index,boolean twice,int x,int y) {}
        @Override protected boolean isSelected(int index) {return false;}
        @Override protected void drawBackground() {}
        @Override protected void drawSlot(int index,int x,int y,int height,int mx,int my) {}
        void frame(long time) {now=time;bindAmountScrolled();}
        void drag(float value) {setAmountScrolled(value);}
    }
    @Test public void standardMenusAccumulateSmoothScrollAndHitTheVisibleRow() {
        var list=new List();list.scrollBy(40);assertEquals(0,list.getAmountScrolled());
        list.frame(60_000_000);assertEquals(20,list.getAmountScrolled());
        assertEquals(1,list.getSlotIndexFromScreenCoords(150,24));
        list.scrollBy(40);list.frame(180_000_000);assertEquals(80,list.getAmountScrolled());
    }
    @Test public void draggingAndPageResetsCancelPendingAnimation() {
        var list=new List();list.scrollBy(60);list.frame(30_000_000);list.drag(11);
        list.frame(400_000_000);assertEquals(11,list.getAmountScrolled());
        list.scrollBy(60);list.drag(0);list.frame(800_000_000);assertEquals(0,list.getAmountScrolled());
    }
    @Test public void shrinkingListsAndReducedMotionCannotLeaveAnOldScrollTarget() {
        var list=new List();list.scrollBy(80);list.frame(120_000_000);
        list.count=1;list.frame(180_000_000);assertEquals(0,list.getAmountScrolled());
        list.count=30;list.mode=UiMotion.Mode.OFF;list.scrollBy(40);assertEquals(40,list.getAmountScrolled());
    }
}
