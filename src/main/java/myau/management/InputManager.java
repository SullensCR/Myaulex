package myau.management;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntPredicate;
import net.minecraft.client.settings.KeyBinding;

/** Client-thread exclusive holds, bound to the binding identity rather than its mutable key code. */
public final class InputManager {
    private record Hold(Object owner, int keyCode, boolean pressed) {}
    private final Map<KeyBinding, Hold> holds = new IdentityHashMap<>();
    private final IntPredicate physicalDown;

    public InputManager(IntPredicate physicalDown) {
        this.physicalDown = physicalDown;
    }

    public boolean hold(Object claimant, KeyBinding key) {
        return request(claimant, key, true);
    }

    public boolean physicalDown(KeyBinding key) {
        return physicalDown.test(key.getKeyCode());
    }

    /** A claim can hold or suppress a binding; other owners cannot undo either action. */
    public boolean request(Object claimant, KeyBinding key, boolean pressed) {
        Objects.requireNonNull(claimant, "owner");
        Objects.requireNonNull(key, "key binding");
        if (key.getKeyCode() == 0) return false;
        Hold hold = holds.get(key);
        if (hold != null && hold.owner != claimant) return false;
        holds.put(key, new Hold(claimant, key.getKeyCode(), pressed));
        key.myauSetPressed(pressed);
        return true;
    }

    /** Vanilla release events must not undo an active synthetic hold. */
    public boolean resolve(KeyBinding key, boolean pressed) {
        Hold hold = holds.get(key);
        return hold != null && hold.keyCode == key.getKeyCode() ? hold.pressed : pressed;
    }

    public boolean available(Object claimant, KeyBinding key) {
        Hold hold = holds.get(key);
        return hold == null || hold.owner == claimant;
    }

    public boolean ownedBy(Object claimant, KeyBinding key) {
        Hold hold = holds.get(key);
        return claimant != null && hold != null && hold.owner == claimant
                && hold.keyCode == key.getKeyCode();
    }

    public void release(Object claimant, KeyBinding key) {
        Hold hold = holds.get(key);
        if (hold != null && hold.owner == claimant) {
            restorePhysical(key);
            holds.remove(key);
        }
    }

    public void releaseOwner(Object claimant) {
        holds.entrySet().removeIf(entry -> {
            if (entry.getValue().owner != claimant) return false;
            restorePhysical(entry.getKey());
            return true;
        });
    }

    public void reset() {
        holds.keySet().forEach(this::restorePhysical);
        holds.clear();
    }

    /** Vanilla focus/screen clearing remains authoritative, including while the game is paused. */
    public void clear() {
        holds.clear();
    }

    private void restorePhysical(KeyBinding key) {
        Hold hold = holds.get(key);
        if (hold != null && key.isKeyDown() == hold.pressed) {
            key.myauSetPressed(physicalDown.test(key.getKeyCode()));
        }
    }
}
