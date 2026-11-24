package myau.management;

import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Client-thread exclusive slot selection. Manual selection blocks the claim until release. */
public final class HotbarManager {
    private final Supplier<?> player;
    private final Supplier<?> world;
    private final IntSupplier currentSlot;
    private final IntConsumer selectSlot;
    private final SlotOwnership slots = new SlotOwnership();
    private Object owner;
    private Object session;
    private Object sessionWorld;
    private boolean overridden;
    private boolean restore = true;
    private long selectionRevision;

    public HotbarManager(Supplier<?> player, Supplier<?> world, IntSupplier currentSlot, IntConsumer selectSlot) {
        this.player = player;
        this.world = world;
        this.currentSlot = currentSlot;
        this.selectSlot = selectSlot;
    }

    public boolean select(Object claimant, int slot, boolean restoreOnRelease) {
        Objects.requireNonNull(claimant, "owner");
        if (slot < 0 || slot > 8) throw new IllegalArgumentException("Hotbar slot must be 0..8");
        Object currentPlayer = player.get();
        Object currentWorld = world.get();
        if (currentPlayer != session || currentWorld != sessionWorld) reset();
        if (currentPlayer == null || currentWorld == null || owner != null && owner != claimant) return false;
        int current = currentSlot.getAsInt();
        if (owner == null) {
            owner = claimant;
            session = currentPlayer;
            sessionWorld = currentWorld;
        } else if (slots.changed(current)) {
            overridden = true;
            slots.clear();
        }
        if (overridden) return false;
        restore = restoreOnRelease;
        slots.select(current, slot);
        selectSlot.accept(slot);
        selectionRevision++;
        return true;
    }

    public boolean owns(Object claimant) {
        return claimant != null && owner == claimant && player.get() == session && world.get() == sessionWorld
                && !overridden && !slots.changed(currentSlot.getAsInt());
    }

    public void releaseOwner(Object claimant) {
        if (owner != claimant || owner == null) return;
        if (player.get() == session && world.get() == sessionWorld) {
            int current = currentSlot.getAsInt();
            int next = slots.restore(current, restore && !overridden);
            if (next != current) { selectSlot.accept(next); selectionRevision++; }
        }
        reset();
    }

    /** Called even when the user explicitly selects the slot we already selected. */
    public long selectionRevision() { return selectionRevision; }

    public void manualSelection() {
        selectionRevision++;
        if (owner != null) {
            overridden = true;
            slots.clear();
        }
    }

    /** Session replacement discards restoration into the previous player's inventory. */
    public void reset() {
        owner = session = sessionWorld = null;
        overridden = false;
        restore = true;
        slots.clear();
    }
}
