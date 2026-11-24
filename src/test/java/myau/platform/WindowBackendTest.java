package myau.platform;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.lwjgl.glfw.GLFW.*;

public final class WindowBackendTest {
    @Test public void advertisedWaylandPrefersNativeAndHasOneX11Fallback() {
        assertEquals(List.of(GLFW_PLATFORM_WAYLAND,GLFW_PLATFORM_X11),WindowBackend.attempts("auto",true,true));
        assertEquals(List.of(GLFW_PLATFORM_X11),WindowBackend.attempts("auto",true,false));
    }
    @Test public void explicitSelectionsDoNotSilentlyChangeBackend() {
        assertEquals(List.of(GLFW_PLATFORM_WAYLAND),WindowBackend.attempts("wayland",true,false));
        assertEquals(List.of(GLFW_PLATFORM_X11),WindowBackend.attempts("x11",true,true));
        assertEquals(List.of(GLFW_ANY_PLATFORM),WindowBackend.attempts("auto",false,false));
    }
    @Test public void unsupportedSelectionsFailClearly() {
        assertThrows(IllegalArgumentException.class,()->WindowBackend.attempts("typo",true,true));
        assertThrows(IllegalArgumentException.class,()->WindowBackend.attempts("wayland",false,true));
    }
}
