package myau.render.ui;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A screen's tooltips, one per trigger. Each trigger keeps its own dwell and fade, so moving
 * quickly from one to another lets the first callout finish fading out with its own text while
 * the second starts its own dwell instead of both being replaced by a single shared state.
 *
 * <p>Usage per frame: register the hovered trigger (if any) with {@link #label}, {@link #details}
 * or {@link #wrapped}, then call {@link #update} and {@link #draw}. Registration is per frame;
 * a trigger that is not registered fades out on its own clock.
 */
public final class UiTooltipGroup {
    private static final int CAPACITY = 10;
    private static final int LABEL = 0, DETAILS = 1, WRAPPED = 2;

    private static final class Entry {
        final UiTooltip tip = new UiTooltip();
        int kind;
        String text = "", detail = "";
        float centerX, anchorY, maxWidth;
        boolean above;
    }

    private final LinkedHashMap<Object, Entry> entries = new LinkedHashMap<>(8, .75f, true);
    private Object hovered;

    public void label(Object identity, String text, float centerX, float anchorY, boolean above) {
        Entry entry = entry(identity);
        entry.kind = LABEL;
        entry.text = text;
        entry.centerX = centerX;
        entry.anchorY = anchorY;
        entry.above = above;
    }

    public void details(Object identity, String title, String detail, float centerX, float anchorY,
                        boolean above) {
        Entry entry = entry(identity);
        entry.kind = DETAILS;
        entry.text = title;
        entry.detail = detail;
        entry.centerX = centerX;
        entry.anchorY = anchorY;
        entry.above = above;
    }

    public void wrapped(Object identity, String text, float centerX, float anchorY, boolean above,
                        float maxWidth) {
        Entry entry = entry(identity);
        entry.kind = WRAPPED;
        entry.text = text;
        entry.maxWidth = maxWidth;
        entry.centerX = centerX;
        entry.anchorY = anchorY;
        entry.above = above;
    }

    /** Advances every callout; the trigger registered this frame is the one being hovered. */
    public void update(long nowNanos, UiMotion.Mode mode) {
        for (Iterator<Map.Entry<Object, Entry>> iterator = entries.entrySet().iterator(); iterator.hasNext(); ) {
            Map.Entry<Object, Entry> slot = iterator.next();
            Entry entry = slot.getValue();
            boolean active = hovered != null && Objects.equals(slot.getKey(), hovered);
            entry.tip.advance(active ? slot.getKey() : null, nowNanos, mode);
            if (!active && entry.tip.alpha() <= .001f && entry.tip.settled(nowNanos)) iterator.remove();
        }
        while (entries.size() > CAPACITY) {
            Object eldest = entries.keySet().iterator().next();
            if (Objects.equals(eldest, hovered)) break;
            entries.remove(eldest);
        }
        hovered = null;
    }

    /** Draws every callout that is still visible, oldest first so the newest sits on top. */
    public void draw(UiRenderer ui, float viewportWidth, float viewportHeight) {
        for (Entry entry : entries.values()) {
            float alpha = entry.tip.alpha();
            if (alpha <= .001f) continue;
            switch (entry.kind) {
                case DETAILS -> entry.tip.details(ui, entry.centerX, entry.anchorY, entry.above,
                        entry.text, entry.detail, alpha, viewportWidth, viewportHeight);
                case WRAPPED -> entry.tip.wrapped(ui, entry.centerX, entry.anchorY, entry.above,
                        entry.text, entry.maxWidth, alpha, viewportWidth, viewportHeight);
                default -> entry.tip.label(ui, entry.centerX, entry.anchorY, entry.above,
                        entry.text, alpha, viewportWidth, viewportHeight);
            }
        }
    }

    public boolean visible() {
        for (Entry entry : entries.values()) if (entry.tip.alpha() > .001f) return true;
        return false;
    }

    /** Fade of one trigger's callout, for probes and tests. */
    public float alpha(Object identity) {
        Entry entry = entries.get(identity);
        return entry == null ? 0 : entry.tip.alpha();
    }

    public void reset() {
        entries.clear();
        hovered = null;
    }

    private Entry entry(Object identity) {
        Entry entry = entries.get(identity);
        if (entry == null) {
            entry = new Entry();
            entries.put(identity, entry);
        }
        hovered = identity;
        return entry;
    }
}
