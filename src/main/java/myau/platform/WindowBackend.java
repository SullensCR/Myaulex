package myau.platform;

import java.util.List;
import java.util.Locale;
import static org.lwjgl.glfw.GLFW.*;

public final class WindowBackend {
    private WindowBackend() {}
    public static List<Integer> attempts(String requested, boolean linux, boolean waylandConnection) {
        String value=requested.toLowerCase(Locale.ROOT);
        if (!List.of("auto","wayland","x11").contains(value))
            throw new IllegalArgumentException("myau.window.backend must be auto, wayland or x11");
        if (!linux) {
            if (!value.equals("auto")) throw new IllegalArgumentException("Explicit Wayland/X11 selection is supported only on Linux");
            return List.of(GLFW_ANY_PLATFORM);
        }
        return switch (value) {
            case "wayland" -> List.of(GLFW_PLATFORM_WAYLAND);
            case "x11" -> List.of(GLFW_PLATFORM_X11);
            default -> waylandConnection ? List.of(GLFW_PLATFORM_WAYLAND,GLFW_PLATFORM_X11) : List.of(GLFW_PLATFORM_X11);
        };
    }
}
