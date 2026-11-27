package myau.management;

/** Restores only a slot still owned by the feature. Manual selection cancels restoration. */
public final class SlotOwnership {
    private int previous = -1;
    private int selected = -1;

    public void select(int current, int next) {
        if (previous < 0)
            previous = current;
        selected = next;
    }

    public boolean changed(int current) {
        return selected >= 0 && selected != current;
    }

    public int selected() {
        return selected;
    }

    public int previous() {
        return previous;
    }

    /** Accepts an externally applied slot without losing the original restoration target. */
    public void rebase(int current) {
        if (previous < 0) previous = current;
        selected = current;
    }

    public int restore(int current, boolean enabled) {
        int result = enabled && current == selected && previous >= 0 ? previous : current;
        clear();
        return result;
    }

    public void clear() {
        previous = selected = -1;
    }
}
