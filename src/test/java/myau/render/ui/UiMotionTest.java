package myau.render.ui;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Set;

public class UiMotionTest {
    @Test public void timingDoesNotDependOnFrameRateOrRepeatedTargets() {
        for (int fps : new int[]{24,30,60,144,240}) {
            UiTransition t = new UiTransition(220_000_000L, 40);
            t.set(300,220_000_000L,0);
            for(long now=0;now<110_000_000L;now+=1_000_000_000L/fps) t.set(300,220_000_000L,now);
            assertEquals(170,t.value(110_000_000L),.001f);
            assertEquals(300,t.value(220_000_000L),0);
        }
    }
    @Test public void rapidReversalKeepsVisibleValueAndUsesNewDuration() {
        UiTransition t = new UiTransition(220,40);
        t.set(300,220,0);
        float half=t.value(110);
        t.set(40,120,110);
        assertEquals(half,t.value(110),0);
        assertEquals((half+40)/2,t.value(170),.001f);
        t.set(300,180,170);
        assertEquals((half+40)/2,t.value(170),.001f);
        assertEquals(300,t.value(350),0);
        t.set(-10,0,351);
        assertEquals(-10,t.value(351),0);
    }
    @Test public void finiteScalarExtremesStayFinite() {
        UiTransition t=new UiTransition(100,-Float.MAX_VALUE);t.set(Float.MAX_VALUE,100,0);
        assertEquals(0,t.value(50),0);assertEquals(Float.MAX_VALUE,t.value(100),0);
    }
    @Test public void invalidValuesAreRejected() {
        for(float v:new float[]{Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class,()->new UiTransition(1,v));
            UiTransition t=new UiTransition(1,0);
            assertThrows(IllegalArgumentException.class,()->t.set(v,1,0));
            assertThrows(IllegalArgumentException.class,()->t.snap(v));
        }
        assertThrows(IllegalArgumentException.class,()->new UiTransition(1,0).set(1,-1,0));
    }
    @Test public void policyChangesSettleExistingTracksAndReducedOnlyFades() {
        UiMotion m=new UiMotion(); m.reset("height",40); m.reset("alpha",0);
        assertEquals(40,m.value("height",300,220,true,0),0);
        m.value("alpha",1,180,false,0);
        assertEquals(170,m.value("height",300,220,true,110_000_000),.001f);
        m.setMode(UiMotion.Mode.REDUCED);
        assertEquals(300,m.value("height",300,220,true,110_000_000),0);
        assertEquals(1,m.value("alpha",1,180,false,110_000_000),0);
        assertEquals(40,m.value("height",40,220,true,120_000_000),0);
        m.value("alpha",0,180,false,120_000_000);
        assertEquals(.5f,m.value("alpha",0,180,false,170_000_000),.001f);
        m.setMode(UiMotion.Mode.OFF);
        assertEquals(0,m.value("alpha",0,180,false,170_000_000),0);
        assertEquals(1,m.value("alpha",1,180,false,170_000_000),0);
    }
    @Test public void availabilityStartsAtCurrentStateAndReversesSmoothly() {
        UiMotion motion = new UiMotion();
        Object key = new Object();
        assertEquals(0, motion.availability(key, false, 0), 0);
        assertEquals(0, motion.availability(key, true, 0), 0);
        assertEquals(.5f, motion.availability(key, true, 90_000_000), .001f);
        assertEquals(1, motion.availability(key, true, 180_000_000), 0);
        assertEquals(1, motion.availability(key, false, 180_000_000), 0);
        assertEquals(.5f, motion.availability(key, false, 270_000_000), .001f);
        assertEquals(0, motion.availability(key, false, 360_000_000), 0);
        motion.setMode(UiMotion.Mode.OFF);
        assertEquals(1, motion.availability(key, true, 361_000_000), 0);
    }
    @Test public void obsoleteOwnerStateCanBePrunedAndCleared() {
        UiMotion m=new UiMotion();m.reset("removed",0);m.reset("kept",0);
        m.value("removed",1,100,false,0);m.value("kept",1,100,false,0);
        m.retainKeys(Set.of("kept"));
        assertEquals(1,m.value("removed",1,100,false,10),0);
        assertFalse(m.isSettled("kept",10));
        m.clear();assertTrue(m.isSettled("kept",10));
    }
}
