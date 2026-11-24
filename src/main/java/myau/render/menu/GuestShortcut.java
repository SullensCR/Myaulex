package myau.render.menu;

/** Counts discrete Escape presses; key repeat and login cancellation never count. */
public final class GuestShortcut {
    private int count;
    private long first;
    public boolean press(long now, boolean repeat) {
        if (repeat) return false;
        if (count == 0 || now - first > 2_000_000_000L) { first = now; count = 0; }
        if (++count < 3) return false;
        reset(); return true;
    }
    public void reset() { count = 0; }
}
