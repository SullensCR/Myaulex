package myau.management;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntPredicate;
import myau.Myau;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;

/**
 * Single arbitration point for the local sprint input and state. Modules declare
 * what they need instead of racing for the sprint binding: FORCE keeps it pressed,
 * PERMIT mirrors the physical key and keeps an active sprint alive, RETAIN only
 * preserves an in-progress sprint across an action, SUPPRESS stops both input and
 * state. Suppression is the strongest intent, so InventoryMove's container gating,
 * Scaffold's placement stop and Keep Sprint's retention all yield to it. Claims are
 * applied once per tick after the PRE handlers, so module registration order no
 * longer decides who wins the binding.
 */
public final class SprintManager {
    private enum Intent { RETAIN, PERMIT, FORCE, SUPPRESS }

    private final Map<Object, Intent> claims = new LinkedHashMap<>();
    private final IntPredicate physicalDown;
    private KeyBinding applied;
    private boolean pressed;

    public SprintManager(IntPredicate physicalDown) {
        this.physicalDown = physicalDown;
    }

    /**
     * Keeps an in-progress sprint through an action without touching the binding;
     * subordinates itself to a suppression from another owner.
     *
     * @return true when the sprint may be kept
     */
    public boolean retain(Object owner) {
        if (owner == null) {
            return false;
        }
        claims.put(owner, Intent.RETAIN);
        return !suppressed();
    }

    /** Normal sprint input: mirror the physical key and keep an active sprint alive. */
    public void permit(Object owner) {
        if (owner != null) claims.put(owner, Intent.PERMIT);
    }

    /** Sprint without the physical key; another owner's suppression still wins. */
    public void force(Object owner) {
        if (owner != null) claims.put(owner, Intent.FORCE);
    }

    /**
     * Stops sprint input and state now.
     *
     * @return false when another owner keeps the binding, so the stop could not be
     *         guaranteed; the previous intent of {@code owner} is restored
     */
    public boolean suppress(Object owner) {
        if (owner == null) {
            return false;
        }
        Intent previous = claims.put(owner, Intent.SUPPRESS);
        if (resolve()) {
            return true;
        }
        if (previous == null) {
            claims.remove(owner);
        } else {
            claims.put(owner, previous);
        }
        resolve();
        return false;
    }

    /** Drops every claim of the owner and applies the remaining ones immediately. */
    public void release(Object owner) {
        if (owner != null && claims.remove(owner) != null) {
            resolve();
        }
    }

    /** True while a suppression outranks every other claim. */
    public boolean suppressed() {
        return winner() == Intent.SUPPRESS;
    }

    /** True while this service holds the sprint binding pressed. */
    public boolean holdingInput() {
        return applied != null && pressed;
    }

    /** Applies the winning intent; call once per tick after the PRE handlers. */
    public boolean resolve() {
        Minecraft minecraft = Minecraft.getMinecraft();
        KeyBinding binding = minecraft == null ? null : minecraft.gameSettings.keyBindSprint;
        EntityPlayerSP player = minecraft == null ? null : minecraft.thePlayer;
        if (binding == null || Myau.inputs() == null || player == null || player.isDead) {
            releaseApplied();
            return false;
        }
        Intent intent = winner();
        if (intent == Intent.SUPPRESS) {
            if (!apply(binding, false)) {
                return false;
            }
            player.setSprinting(false);
            return true;
        }
        boolean hold = intent == Intent.FORCE
                || intent == Intent.PERMIT
                        && (physicalDown.test(binding.getKeyCode()) || player.isSprinting());
        if (!hold) {
            releaseApplied();
            return Myau.inputs().available(this, binding);
        }
        return apply(binding, true);
    }

    public void reset() {
        claims.clear();
        releaseApplied();
    }

    private Intent winner() {
        Intent winner = null;
        for (Intent intent : claims.values()) {
            if (winner == null || rank(intent) > rank(winner)) {
                winner = intent;
            }
        }
        return winner;
    }

    private static int rank(Intent intent) {
        return switch (intent) {
            case RETAIN -> 0;
            case PERMIT -> 1;
            case FORCE -> 2;
            case SUPPRESS -> 3;
        };
    }

    private boolean apply(KeyBinding binding, boolean value) {
        if (applied == binding && pressed == value) {
            return true;
        }
        if (!Myau.inputs().request(this, binding, value)) {
            return false;
        }
        applied = binding;
        pressed = value;
        return true;
    }

    private void releaseApplied() {
        if (applied == null) {
            return;
        }
        KeyBinding binding = applied;
        applied = null;
        pressed = false;
        if (Myau.inputs() != null) {
            Myau.inputs().release(this, binding);
        }
    }
}
