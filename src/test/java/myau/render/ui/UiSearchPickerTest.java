package myau.render.ui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import myau.platform.Keyboard;
import org.junit.Test;
import static org.junit.Assert.*;

public class UiSearchPickerTest {
    @org.junit.Test public void springSettlesAtBothEndsAndOvershoots() {
        org.junit.Assert.assertEquals(0f, UiSearchPickerScene.dimension(0,true,false), 0.0001f);
        org.junit.Assert.assertEquals(1f, UiSearchPickerScene.dimension(1,true,false), 0.0001f);
        org.junit.Assert.assertTrue(UiSearchPickerScene.dimension(.35f,true,false)>1f);
        assertEquals(0f,UiSearchPickerScene.dimension(0,false,true),.0001f);
        assertEquals(1f,UiSearchPickerScene.dimension(1,false,true),.0001f);
        assertNotEquals(UiSearchPickerScene.dimension(.2f,true,false),UiSearchPickerScene.dimension(.2f,true,true),.001f);
        assertTrue(UiSearchPickerScene.dimension(.2f,false,false)<0);
    }
    @Test public void pickerFitsSmallViewportAndKeepsLastRowReachable() {
        var p=new UiSearchPicker<>(List.of("1","2","3","4","5","6","7","8"),s->s,s->"",false,s->false,s->{});
        var l=p.layout(300,220);
        assertTrue(l.panel().x()>=0 && l.panel().y()>=0);
        assertTrue(l.panel().x()+l.panel().width()<=300 && l.panel().y()+l.panel().height()<=220);
        for(int i=0;i<7;i++) p.key('\0',Keyboard.KEY_DOWN);
        var row=p.row(l,7);
        assertTrue(row.y()>=l.list().y() && row.y()+row.height()<=l.list().y()+l.list().height());
        assertEquals("8",p.hit(l,row.x()+10,row.y()+10));
    }
    @Test public void highlightGlidesAndFadesWithoutJumpingOnReentry() {
        var p=new UiSearchPicker<>(List.of("One","Two"),s->s,s->"",false,s->false,s->{});
        p.frame(0,UiMotion.Mode.FULL);
        assertEquals(0,p.highlightPosition(0,true,p.highlightVisibility(true)),.01f);
        p.frame(140_000_000L,UiMotion.Mode.FULL);
        assertEquals(1,p.highlightVisibility(true),.01f);
        assertEquals(0,p.highlightPosition(76,true,1),.01f);
        p.frame(240_000_000L,UiMotion.Mode.FULL);
        assertEquals(38,p.highlightPosition(76,true,1),.01f);
        assertEquals(1,p.highlightVisibility(false),.01f);
        p.frame(310_000_000L,UiMotion.Mode.FULL);
        float fading=p.highlightVisibility(false);
        assertTrue(fading>0 && fading<1);
        assertTrue(p.highlightPosition(0,false,fading)>38);
        p.frame(500_000_000L,UiMotion.Mode.FULL);
        assertEquals(0,p.highlightVisibility(false),.01f);
        assertEquals(114,p.highlightPosition(114,true,0),.01f);
    }
    @Test public void typingFiltersImmediatelyAndKeysToggleWithoutLosingQuery() {
        Set<String> selected=new HashSet<>();
        var p=new UiSearchPicker<>(List.of("Cow","Creeper","Zombie"),s->s,s->"rabbit",true,selected::contains,s->{if(!selected.add(s)) selected.remove(s);});
        p.key('c',Keyboard.KEY_C);assertEquals(List.of("Cow","Creeper"),p.results());
        p.key('\0',Keyboard.KEY_DOWN);p.key(' ',Keyboard.KEY_SPACE);
        assertEquals(Set.of("Creeper"),selected);assertEquals("c",p.query());
        p.key('\0',Keyboard.KEY_RETURN);assertTrue(selected.isEmpty());
        p.key('\0',Keyboard.KEY_ESCAPE);assertTrue(p.closed());assertTrue("Clearing every selection still commits",p.confirmed());
    }
    @Test public void escapeDismissesUntouchedEmptyPickerAndConfirmsExistingSelections() {
        var empty=new UiSearchPicker<>(List.of("Cow"),s->s,s->"rabbit",true,s->false,s->{});
        empty.key('\0',Keyboard.KEY_ESCAPE);assertFalse(empty.confirmed());
        var selected=new UiSearchPicker<>(List.of("Cow"),s->s,s->"rabbit",true,s->true,s->{});
        selected.key('\0',Keyboard.KEY_ESCAPE);assertTrue(selected.confirmed());
    }
    @Test public void keyboardScrollsToTheActiveResultAndMouseMovementTakesOver() {
        List<String> items=new ArrayList<>();for(int i=0;i<20;i++) items.add("Item "+i);
        var p=new UiSearchPicker<>(items,s->s,s->"rabbit",false,s->false,s->{});
        var l=p.layout(700,800);p.pointer(l,0,0);
        for(int i=0;i<10;i++) p.key('\0',Keyboard.KEY_DOWN);
        assertEquals(10,p.cursor());assertEquals(4,p.first());assertTrue(p.highlighted("Item 10"));
        p.pointer(l,0,0);assertTrue("Stationary pointer must not steal keyboard focus",p.highlighted("Item 10"));
        var row=p.row(l,5);p.pointer(l,row.x()+10,row.y()+10);assertTrue(p.highlighted("Item 5"));assertFalse(p.highlighted("Item 10"));
        p.paste("missing");assertTrue(p.results().isEmpty());p.key('\0',Keyboard.KEY_RETURN);assertFalse(p.closed());
    }
    @Test public void singleChoiceActivatesOnceAndCloses() {
        List<String> actions=new ArrayList<>();var p=new UiSearchPicker<>(List.of("One"),s->s,s->"rabbit",false,s->false,actions::add);
        p.key('\0',Keyboard.KEY_RETURN);p.key('\0',Keyboard.KEY_RETURN);
        assertEquals(List.of("One"),actions);assertTrue(p.confirmed());
    }
    @Test public void backspaceRemovesOneUnicodeCodePointAndPasteDropsControls() {
        var p=new UiSearchPicker<>(List.of("One"),s->s,s->"rabbit",true,s->false,s->{});
        p.paste("\ud83d\ude00\n");assertEquals("\ud83d\ude00",p.query());p.key('\0',Keyboard.KEY_BACK);assertEquals("",p.query());
    }
    @Test public void smoothScrollRendersAndHitsBothPartialRowsBeforeSettling() {
        List<String> items=new ArrayList<>();for(int i=0;i<20;i++) items.add("Item "+i);
        var p=new UiSearchPicker<>(items,s->s,s->"rabbit",true,s->false,s->{});
        var l=p.layout(700,800);p.frame(0,UiMotion.Mode.FULL);p.wheel(1);
        assertEquals(0,p.scrollOffset(),0);
        p.frame(60_000_000,UiMotion.Mode.FULL);
        assertEquals(19f,p.scrollOffset(),.01f);assertEquals(0,p.first());assertEquals(7,p.end());
        p.pointer(l,l.list().x()+10,l.list().y()-8);
        assertFalse("Clipped rows cannot hover through the search field",p.highlighted("Item 0"));
        assertNull(p.hit(l,l.list().x()+10,l.list().y()-8));
        assertEquals("Item 0",p.hit(l,l.list().x()+10,l.list().y()+3));
        assertEquals("Item 6",p.hit(l,l.list().x()+10,l.list().y()+225));
        p.frame(120_000_000,UiMotion.Mode.FULL);assertEquals(38,p.scrollOffset(),.01f);
        assertEquals("Item 1",p.hit(l,l.list().x()+10,l.list().y()+3));
        p.paste("Item 19");assertEquals(0,p.scrollOffset(),0);assertEquals(1,p.results().size());
    }
    @Test public void disablingMotionFinishesPendingPickerScroll() {
        var p=new UiSearchPicker<>(List.of("1","2","3","4","5","6","7"),s->s,s->"rabbit",false,s->false,s->{});
        p.frame(0,UiMotion.Mode.FULL);p.wheel(1);p.frame(10_000_000,UiMotion.Mode.OFF);
        assertEquals(p.maxScroll(),p.scrollOffset(),.01f);
    }

}
