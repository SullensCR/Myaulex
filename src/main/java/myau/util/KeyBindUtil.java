package myau.util;

import java.util.Locale;
import net.minecraft.client.settings.KeyBinding;
import myau.platform.Keyboard;
import myau.platform.Mouse;

public final class KeyBindUtil {
    public static boolean isKeyDown(int key) {
        return key < 0
                ? Mouse.isCreated() && key >= -100 && key + 100 < Mouse.getButtonCount()
                        && Mouse.isButtonDown(key + 100)
                : Keyboard.isCreated() && key > 0 && Keyboard.isKeyDown(key);
    }

    public static void updateKeyState(int key) {
        KeyBinding.setKeyBindState(key, isKeyDown(key));
    }

    public static int parse(String value) {
        String name = value.toUpperCase(Locale.ROOT);
        if (name.equals("NONE"))
            return 0;
        if (name.matches("MOUSE[1-9][0-9]?")) {
            int button = Integer.parseInt(name.substring(5));
            if (button <= 16)
                return button - 101;
        }
        int key = Keyboard.getKeyIndex(name);
        if (key == 0)
            throw new IllegalArgumentException("Unknown key; use R, MOUSE1 or NONE");
        return key;
    }
}
