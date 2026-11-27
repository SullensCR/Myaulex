package myau.management;

import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.IntToDoubleFunction;
import java.util.function.Supplier;

/**
 * Client-thread exclusive slot selection. Manual selection blocks the claim until release.
 * A held claim keeps the slot instead and applies the manually requested slot when it ends.
 */
public final class HotbarManager {
    private final Supplier<?> player;
    private final Supplier<?> world;
    private final IntSupplier currentSlot;
    private final IntConsumer selectSlot;
    private final SlotOwnership slots = new SlotOwnership();
    private Object renderOwner, renderPlayer, renderWorld;
    private int renderSlot = -1;
    private Object owner;
    private Object session;
    private Object sessionWorld;
    private boolean overridden;
    private boolean restore = true;
    private boolean retained;
    private int deferred = -1;
    private long selectionRevision;

    public HotbarManager(Supplier<?> player, Supplier<?> world, IntSupplier currentSlot, IntConsumer selectSlot) {
        this.player = player;
        this.world = world;
        this.currentSlot = currentSlot;
        this.selectSlot = selectSlot;
    }

    public boolean spoofRenderSlot(Object claimant, int slot) {
        Objects.requireNonNull(claimant, "owner");
        if (slot < 0 || slot > 8) throw new IllegalArgumentException("Hotbar slot must be 0..8");
        Object p = player.get(), w = world.get();
        if (renderPlayer != p || renderWorld != w) clearRenderSlot();
        if (p == null || w == null || renderOwner != null && renderOwner != claimant) return false;
        renderOwner = claimant; renderPlayer = p; renderWorld = w; renderSlot = slot;
        return true;
    }

    public int renderSlot() {
        return renderOwner != null && player.get() == renderPlayer && world.get() == renderWorld
                ? renderSlot : currentSlot.getAsInt();
    }

    private void clearRenderSlot() {
        renderOwner = renderPlayer = renderWorld = null;
        renderSlot = -1;
    }

    public boolean select(Object claimant, int slot, boolean restoreOnRelease) {
        return claim(claimant, slot, restoreOnRelease, false) >= 0;
    }

    /**
     * Holds the slot for the owner's whole session: manual hotbar input is remembered and applied
     * when the owner releases instead of cancelling the claim.
     */
    public boolean hold(Object claimant, int slot, boolean restoreOnRelease) {
        return claim(claimant, slot, restoreOnRelease, true) >= 0;
    }

    /**
     * Selects the first acceptable slot in cyclic order, starting at the current slot when requested.
     * @return the selected slot, or -1 when nothing qualified or the claim was denied
     */
    public int selectMatching(Object claimant, IntPredicate acceptable, boolean includeCurrent,
                              boolean restoreOnRelease) {
        Objects.requireNonNull(acceptable, "acceptable");
        int start = currentSlot.getAsInt();
        for (int offset = includeCurrent ? 0 : 1; offset < 9; offset++) {
            int slot = (start + offset) % 9;
            if (acceptable.test(slot)) return claim(claimant, slot, restoreOnRelease, false);
        }
        return -1;
    }

    /**
     * Selects the highest scoring slot, retaining the current slot on ties.
     * @return the selected slot, or -1 when the claim was denied
     */
    public int selectBest(Object claimant, IntToDoubleFunction score, boolean restoreOnRelease) {
        Objects.requireNonNull(score, "score");
        int current = currentSlot.getAsInt();
        int best = current;
        double bestScore = score.applyAsDouble(current);
        for (int slot = 0; slot < 9; slot++) {
            if (slot == current) continue;
            double candidate = score.applyAsDouble(slot);
            if (candidate > bestScore) {
                best = slot;
                bestScore = candidate;
            }
        }
        return claim(claimant, best, restoreOnRelease, false);
    }

    /** Shared claim path; returns the slot now selected, or -1 when the request was denied. */
    private int claim(Object claimant, int slot, boolean restoreOnRelease, boolean retain) {
        Objects.requireNonNull(claimant, "owner");
        if (slot < 0 || slot > 8) throw new IllegalArgumentException("Hotbar slot must be 0..8");
        Object currentPlayer = player.get();
        Object currentWorld = world.get();
        if (owner != null && (currentPlayer != session || currentWorld != sessionWorld)) resetSelection();
        if (currentPlayer == null || currentWorld == null || owner != null && owner != claimant) return -1;
        if (owner == null) {
            owner = claimant;
            session = currentPlayer;
            sessionWorld = currentWorld;
        }
        retained |= retain;
        int current = currentSlot.getAsInt();
        if (slots.changed(current)) {
            if (retained) {
                // Pick block and similar unprompted changes become the deferred restore target.
                deferred = current;
                slots.rebase(current);
            } else {
                overridden = true;
                slots.clear();
            }
        }
        if (overridden) return -1;
        restore = restoreOnRelease;
        slots.select(current, slot);
        selectSlot.accept(slot);
        selectionRevision++;
        return slot;
    }

    public boolean owns(Object claimant) {
        return claimant != null && owner == claimant && player.get() == session && world.get() == sessionWorld
                && !overridden && (retained || !slots.changed(currentSlot.getAsInt()));
    }

    public void releaseOwner(Object claimant) {
        if (renderOwner == claimant && claimant != null) clearRenderSlot();
        if (owner != claimant || owner == null) return;
        if (player.get() == session && world.get() == sessionWorld) {
            int current = currentSlot.getAsInt();
            int next = current;
            if (restore && !overridden && current == slots.selected()) {
                int target = deferred >= 0 ? deferred : slots.previous();
                if (target >= 0) next = target;
            }
            if (next != current) { selectSlot.accept(next); selectionRevision++; }
        }
        resetSelection();
    }

    /** Called even when the user explicitly selects the slot we already selected. */
    public long selectionRevision() { return selectionRevision; }

    /** Called for physical input whose target slot is applied by the caller. */
    public void manualSelection() {
        selectionRevision++;
        if (owner != null && !retained) {
            overridden = true;
            slots.clear();
        }
        // A held owner rebases onto the applied slot at its next claim.
    }

    /**
     * A physical scroll or number key.
     * @return false when a held owner keeps the slot, so the caller must not apply the change
     */
    public boolean manualSelection(int requestedSlot) {
        if (requestedSlot < 0 || requestedSlot > 8) return true;
        selectionRevision++;
        if (owner != null) {
            if (retained) {
                deferred = requestedSlot;
                return false;
            }
            overridden = true;
            slots.clear();
        }
        return true;
    }

    /** Session replacement discards restoration into the previous player's inventory. */
    public void reset() {
        clearRenderSlot();
        resetSelection();
    }

    private void resetSelection() {
        owner = session = sessionWorld = null;
        overridden = false;
        restore = true;
        retained = false;
        deferred = -1;
        slots.clear();
    }
}
