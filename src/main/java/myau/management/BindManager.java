package myau.management;

import java.util.HashSet;
import java.util.Set;
import java.util.function.IntConsumer;

/** LWJGL keyboard codes; mouse button n is n-100, matching Minecraft 1.8.9. */
public final class BindManager {
    private final Set<Integer> down = new HashSet<>();

    public void update(int key, boolean pressed, boolean screenOpen, IntConsumer action) {
        if (!pressed) {
            down.remove(key);
            return;
        }
        if (down.add(key) && !screenOpen && key != 0)
            action.accept(key);
    }

    public void reset() {
        down.clear();
    }
}
