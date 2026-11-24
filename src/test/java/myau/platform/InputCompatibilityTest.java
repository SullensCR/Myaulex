package myau.platform;

import myau.util.KeyBindUtil;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.lwjgl.glfw.GLFW.*;

public final class InputCompatibilityTest {
    @After public void reset() {Keyboard.reset();Keyboard.enableRepeatEvents(false);Mouse.reset();}
    @Test public void existingKeyNamesAndNumbersRemainStable() {
        assertEquals(19,KeyBindUtil.parse("R")); assertEquals(219,KeyBindUtil.parse("LMETA"));
        assertEquals(-100,KeyBindUtil.parse("MOUSE1")); assertEquals(-97,KeyBindUtil.parse("MOUSE4"));
        assertEquals(-85,KeyBindUtil.parse("MOUSE16")); assertEquals(0,KeyBindUtil.parse("NONE"));
        assertEquals(Keyboard.KEY_R,Keyboard.legacyKey(GLFW_KEY_R));
        assertEquals("F11",Keyboard.getKeyName(87));
        assertEquals(0,Keyboard.legacyKey(GLFW_KEY_UNKNOWN));
    }
    @Test public void graveAndUnknownCharacterBindingsRetainPressAndRelease() {
        assertEquals(41,Keyboard.legacyKey(GLFW_KEY_GRAVE_ACCENT));
        Keyboard.keyEvent(GLFW_KEY_UNKNOWN,123,GLFW_PRESS);Keyboard.characterEvent('é');
        Keyboard.keyEvent(GLFW_KEY_UNKNOWN,123,GLFW_RELEASE);
        assertTrue(Keyboard.next());assertTrue(Keyboard.isTextEvent());
        assertEquals('é'+256,Keyboard.getEventKey());assertTrue(Keyboard.isKeyDown('é'+256));
        assertTrue(Keyboard.next());assertFalse(Keyboard.isTextEvent());
        assertEquals('é'+256,Keyboard.getEventKey());assertFalse(Keyboard.isKeyDown('é'+256));
        assertFalse(Keyboard.next());
    }
    @Test public void physicalKeysAndUnicodeTextAreSeparateAndOrdered() {
        Keyboard.keyEvent(GLFW_KEY_A,GLFW_PRESS); Keyboard.characterEvent('a');
        Keyboard.characterEvent(0x1f431); Keyboard.keyEvent(GLFW_KEY_A,GLFW_RELEASE);
        assertTrue(Keyboard.next());assertFalse(Keyboard.isTextEvent());assertEquals(30,Keyboard.getEventKey());assertEquals(0,Keyboard.getEventCharacter());
        assertTrue(Keyboard.next());assertTrue(Keyboard.isTextEvent());assertEquals('a',Keyboard.getEventCharacter());assertEquals(0,Keyboard.getEventKey());
        assertTrue(Keyboard.next());char high=Keyboard.getEventCharacter();
        assertTrue(Keyboard.next());assertEquals(0x1f431,Character.toCodePoint(high,Keyboard.getEventCharacter()));
        assertTrue(Keyboard.next());assertFalse(Keyboard.getEventKeyState());assertFalse(Keyboard.next());
    }
    @Test public void modifiersFollowTheQueuedEventEvenWhenReleasedBeforeTheTick() {
        Keyboard.keyEvent(GLFW_KEY_LEFT_CONTROL,GLFW_PRESS); Keyboard.keyEvent(GLFW_KEY_C,GLFW_PRESS);
        Keyboard.keyEvent(GLFW_KEY_LEFT_CONTROL,GLFW_RELEASE);
        assertTrue(Keyboard.next()); assertTrue(Keyboard.isKeyDown(29));
        assertTrue(Keyboard.next()); assertTrue(Keyboard.isKeyDown(29));
        assertTrue(Keyboard.next()); assertFalse(Keyboard.isKeyDown(29));
    }
    @Test public void repeatsDoNotCreateExtraPhysicalPressesUnlessEnabled() {
        Keyboard.keyEvent(GLFW_KEY_A,GLFW_PRESS);Keyboard.characterEvent('a');
        Keyboard.keyEvent(GLFW_KEY_A,GLFW_REPEAT);Keyboard.characterEvent('a');
        assertTrue(Keyboard.next());assertTrue(Keyboard.next());assertFalse(Keyboard.next());
        Keyboard.enableRepeatEvents(true); Keyboard.keyEvent(GLFW_KEY_A,GLFW_REPEAT);Keyboard.characterEvent('a');
        assertTrue(Keyboard.next());assertTrue(Keyboard.isRepeatEvent());
        assertTrue(Keyboard.next());assertTrue(Keyboard.isTextEvent());assertTrue(Keyboard.isRepeatEvent());
    }
    @Test public void openingAChatScreenDoesNotInsertItsOpeningKey() {
        Keyboard.keyEvent(GLFW_KEY_T,GLFW_PRESS);Keyboard.characterEvent('t');
        Keyboard.keyEvent(GLFW_KEY_H,GLFW_PRESS);Keyboard.characterEvent('h');
        assertTrue(Keyboard.next());Keyboard.discardLeadingTextEvents();
        assertTrue(Keyboard.next());assertEquals(35,Keyboard.getEventKey());
        assertTrue(Keyboard.next());assertEquals('h',Keyboard.getEventCharacter());assertFalse(Keyboard.next());
    }
    @Test public void focusResetClearsPressedKeysButtonsTextAndScrolling() {
        Keyboard.keyEvent(GLFW_KEY_W,GLFW_PRESS);Keyboard.characterEvent('w');
        Mouse.buttonEvent(0,GLFW_PRESS);Mouse.scrollEvent(1);
        Keyboard.reset();Mouse.reset();
        assertFalse(Keyboard.isKeyDown(17));assertFalse(Keyboard.next());assertFalse(Mouse.isButtonDown(0));
        assertFalse(Mouse.next());assertEquals(0,Mouse.getDWheel());assertEquals(0,Mouse.getDX());assertEquals(0,Mouse.getDY());
    }
    @Test public void fastMouseClicksStillExposeThePressBeforeRelease() {
        Mouse.buttonEvent(0,GLFW_PRESS);Mouse.buttonEvent(0,GLFW_RELEASE);
        assertTrue(Mouse.next());assertTrue(Mouse.isButtonDown(0));assertTrue(Mouse.getEventButtonState());
        assertTrue(Mouse.next());assertFalse(Mouse.isButtonDown(0));assertFalse(Mouse.getEventButtonState());
    }
    @Test public void logicalPointerCoordinatesBecomeFramebufferPixels() {
        assertEquals(100,Mouse.framebufferX(50.25,400,800));
        assertEquals(499,Mouse.framebufferY(50,300,600));
        assertEquals(599,Mouse.framebufferY(0,300,600));
        assertEquals(0,Mouse.framebufferY(299.5,300,600));
    }
    @Test public void fractionsSurvivePollingInBothDirections() {
        FractionalDelta value=new FractionalDelta();
        value.add(.6);assertEquals(0,value.take());value.add(.6);assertEquals(1,value.take());
        value.add(-.6);assertEquals(0,value.take());value.add(-.6);assertEquals(-1,value.take());
        value.clear();value.add(.25);value.add(.25);value.add(.25);value.add(.25);assertEquals(1,value.take());
        value.add(Double.NaN);value.add(Double.POSITIVE_INFINITY);assertEquals(0,value.take());
    }
    @Test public void fractionalWheelOffsetsAccumulateWithoutDroppingSmallEvents() {
        for(int i=0;i<4;i++) Mouse.scrollEvent(.002);
        assertFalse(Mouse.next());Mouse.scrollEvent(.002);
        assertTrue(Mouse.next());assertEquals(1,Mouse.getEventDWheel());assertEquals(1,Mouse.getDWheel());
        assertEquals(0,Mouse.getDWheel());
    }
}
