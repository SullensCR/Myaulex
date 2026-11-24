package myau.render.ui;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import myau.render.font.TextEngine;

/**
 * Shared tooltip shell (Figma "Group 91" revision): one merged body/pointer silhouette,
 * radius 8, backdrop blur, a translucent lavender tint, opposing inner edges and the
 * client's 250 ms dwell policy. Sizes hug their content; nothing is fixed-width.
 */
public final class UiTooltip {
    public static final float RADIUS = 8, PAD_X = 6, PAD_Y = 2.5f, LABEL_HEIGHT = 18, LINE_HEIGHT = 13, MARGIN = 6;
    /** #adaddd at 40%; the silhouette's only fill, so the blurred backdrop stays visible. */
    public static final int FILL = 0x66adaddd;
    /** Drop shadow radius 8 at 70% black, painted behind the glass. */
    public static final int SHADOW = 0xb2000000;
    /** Inner shadow ±2: 25% black along the lower edge, 10% white along the upper edge. */
    public static final int INNER_DARK = 0x40000000, INNER_LIGHT = 0x1affffff,
            LABEL_COLOR = 0xffffffff, DETAIL_COLOR = 0xffcfcfe4;
    public static final TextEngine.Style LABEL = style(10, 700), DETAIL = style(9, 500);
    public static final long DELAY_NANOS = 250_000_000L;
    private static final float SHADOW_SIGMA = 4.5f;
    private static final int BLUR_LEVELS = 3, CACHE_LIMIT = 6;
    /** Silhouettes are geometry-only, so every screen shares them. */
    private static final LinkedHashMap<Key, Masks> CACHE = new LinkedHashMap<>(8, .75f, true);

    /** Receives the body rect; content applies {@link #PAD_X} itself when it needs the shared inset. */
    public interface Content {
        void draw(UiRenderer ui, float x, float y, float width, float height);
    }

    private record Key(int width, int height, boolean above, float scale, int tip, int pointer) {}
    private record Masks(BufferedImage silhouette, BufferedImage shadow, BufferedImage light, BufferedImage dark,
                         float width, float height, float padding) {}

    private final UiTransition fade = new UiTransition(1, 0);
    private Object hovered;
    private long since = Long.MIN_VALUE, lastNow = Long.MIN_VALUE;

    public void reset() {
        hovered = null;
        since = Long.MIN_VALUE;
        lastNow = Long.MIN_VALUE;
        fade.snap(0);
    }

    /**
     * Advances the hover identity, dwell and fade. Non-null identity after {@link #DELAY_NANOS}
     * shows; changing identity restarts the dwell. Off settles immediately.
     */
    public float advance(Object identity, long nowNanos, UiMotion.Mode mode) {
        Objects.requireNonNull(mode);
        if (!Objects.equals(identity, hovered)) {
            hovered = identity;
            since = nowNanos;
        }
        boolean shown = identity != null && nowNanos - since >= DELAY_NANOS;
        fade.set(shown ? 1 : 0, UiMotion.duration(mode, shown ? 100 : 80, false) * 1_000_000L, nowNanos);
        lastNow = nowNanos;
        return fade.value(nowNanos);
    }

    /** Fade sampled at the last {@link #advance}; zero before the first call. */
    public float alpha() {
        return lastNow == Long.MIN_VALUE ? 0 : fade.value(lastNow);
    }

    public boolean settled(long nowNanos) {
        return fade.isSettled(nowNanos);
    }

    public static float labelWidth(UiRenderer ui, String text) {
        return ui.textWidth(text, LABEL) + PAD_X * 2;
    }

    /** Single-line callout with the pointer at {@code anchorY}. */
    public void label(UiRenderer ui, float centerX, float anchorY, boolean above, String text, float alpha,
                      float viewportWidth, float viewportHeight) {
        float width = Math.max(40, labelWidth(ui, text));
        draw(ui, centerX, anchorY, above, width, LABEL_HEIGHT, alpha, viewportWidth, viewportHeight,
                (u, x, y, w, h) -> {
                    String line = fit(u, text, w - PAD_X * 2, LABEL);
                    u.text(line, x + (w - u.textWidth(line, LABEL)) / 2, y + h / 2 + LABEL.size() * .36f,
                            LABEL, LABEL_COLOR);
                });
    }

    /** Wrapped multi-line callout; the body hugs its longest measured line. */
    public void wrapped(UiRenderer ui, float centerX, float anchorY, boolean above, String text, float maxWidth,
                        float alpha, float viewportWidth, float viewportHeight) {
        wrapped(ui, centerX, anchorY, above, text, maxWidth, alpha, MARGIN, MARGIN,
                viewportWidth - MARGIN, viewportHeight - MARGIN);
    }

    /** Variant confined to a bounds rect, e.g. a tooltip that must stay inside its panel's clip. */
    public void wrapped(UiRenderer ui, float centerX, float anchorY, boolean above, String text, float maxWidth,
                        float alpha, float left, float top, float right, float bottom) {
        if (text == null || text.isEmpty()) return;
        float limit = Math.min(maxWidth, right - left);
        List<String> lines = wrap(ui, text, limit - PAD_X * 2, LABEL);
        float measured = 0;
        for (String line : lines) measured = Math.max(measured, ui.textWidth(line, LABEL));
        float width = Math.min(limit, measured + PAD_X * 2);
        float height = Math.max(LABEL_HEIGHT, lines.size() * LINE_HEIGHT + 2 * PAD_Y);
        draw(ui, centerX, anchorY, above, width, height, alpha, left, top, right, bottom,
                (u, x, y, w, h) -> {
                    float first = y + (h - lines.size() * LINE_HEIGHT) / 2;
                    for (int i = 0; i < lines.size(); i++) {
                        String line = lines.get(i);
                        u.text(line, x + (w - u.textWidth(line, LABEL)) / 2, first + LABEL.size() + i * LINE_HEIGHT,
                                LABEL, LABEL_COLOR);
                    }
                });
    }

    /** Label plus one secondary line, e.g. a truncated setting with its current value. */
    public void details(UiRenderer ui, float centerX, float anchorY, boolean above, String title, String detail,
                        float alpha, float viewportWidth, float viewportHeight) {
        float width = Math.max(labelWidth(ui, title), ui.textWidth(detail, DETAIL) + PAD_X * 2);
        width = Math.min(width, viewportWidth - 2 * MARGIN);
        String line = fit(ui, detail, width - PAD_X * 2, DETAIL);
        float height = LABEL_HEIGHT + 11;
        draw(ui, centerX, anchorY, above, width, height, alpha, viewportWidth, viewportHeight,
                (u, x, y, w, h) -> {
                    String heading = fit(u, title, w - PAD_X * 2, LABEL);
                    u.text(heading, x + (w - u.textWidth(heading, LABEL)) / 2, y + PAD_Y + LABEL.size(),
                            LABEL, LABEL_COLOR);
                    u.text(line, x + (w - u.textWidth(line, DETAIL)) / 2,
                            y + PAD_Y + LABEL.size() + DETAIL.size() + 2, DETAIL, DETAIL_COLOR);
                });
    }

    /**
     * Draws shadow, blurred backdrop, tint and inner edges behind {@code content}.
     * {@code above} places the body over the anchor with the pointer pointing down.
     */
    public void draw(UiRenderer ui, float centerX, float anchorY, boolean above, float width, float height,
                     float alpha, float viewportWidth, float viewportHeight, Content content) {
        draw(ui, centerX, anchorY, above, width, height, alpha, MARGIN, MARGIN,
                viewportWidth - MARGIN, viewportHeight - MARGIN, content);
    }

    /** Same placement, confined to {@code left..right}/{@code top..bottom}. */
    public void draw(UiRenderer ui, float centerX, float anchorY, boolean above, float width, float height,
                     float alpha, float left, float top, float right, float bottom, Content content) {
        if (!(alpha > .001f) || !(width > 0) || !(height > 0)) return;
        width = Math.min(width, Math.max(1, right - left));
        height = Math.min(height, Math.max(1, bottom - top - 9));
        float pointer = pointerWidth(width), outside = pointerOutside(width, height);
        float total = height + outside;
        float x = Math.max(left, Math.min(right - width, centerX - width / 2));
        boolean up = above;
        float maskTop = up ? anchorY - total : anchorY;
        if (up && maskTop < top) {
            up = false;
            maskTop = anchorY;
        } else if (!up && maskTop + total > bottom) {
            up = true;
            maskTop = anchorY - total;
        }
        maskTop = Math.max(top, Math.min(bottom - total, maskTop));
        float bodyY = up ? maskTop : maskTop + outside;
        float tip = Math.max(x + pointer / 2 + 2, Math.min(x + width - pointer / 2 - 2, centerX));
        Masks masks = masks(ui.pixelScale(), width, height, up, Math.round(tip - x), Math.round(pointer));
        ui.beginComposite(Math.min(1, alpha));
        ui.fillMask(masks.shadow(), x - masks.padding(), maskTop - masks.padding(),
                masks.width() + 2 * masks.padding(), masks.height() + 2 * masks.padding(), SHADOW);
        ui.blurMask(masks.silhouette(), x, maskTop, masks.width(), masks.height(), BLUR_LEVELS, 1);
        ui.fillMask(masks.silhouette(), x, maskTop, masks.width(), masks.height(), FILL);
        // Inner edges are the union's own outline minus its interior, so they run along the
        // pointer's sides and tip exactly as they do along the body: one continuous shape.
        ui.fillMask(masks.light(), x, maskTop, masks.width(), masks.height(), INNER_LIGHT);
        ui.fillMask(masks.dark(), x, maskTop, masks.width(), masks.height(), INNER_DARK);
        if (content != null) content.draw(ui, x, bodyY, width, height);
        ui.endComposite();
    }

    /** Proportional to the body, bounded by the design's 35 px pointer. */
    private static float pointerWidth(float width) {
        return Math.max(12, Math.min(35, width * .3f));
    }

    /** Visible reach beyond the body edge (the rest of the pointer merges into it). */
    private static float pointerOutside(float width, float height) {
        // The design's pointer is 35 wide by ~9 visible (19 tall with its base merged), so the tip
        // scales with its own width and never flattens out on short bodies.
        return Math.max(4.5f, Math.min(9, pointerWidth(width) * .26f));
    }

    private static Masks masks(float scale, float width, float bodyHeight, boolean above, int tip, int pointer) {
        Key key = new Key(Math.round(width * 8), Math.round(bodyHeight * 8), above, scale, tip, pointer);
        Masks masks = CACHE.get(key);
        if (masks == null) {
            masks = build(scale, width, bodyHeight, above, tip, pointer);
            CACHE.put(key, masks);
            while (CACHE.size() > CACHE_LIMIT) CACHE.remove(CACHE.keySet().iterator().next());
        }
        return masks;
    }

    private static Masks build(float scale, float width, float bodyHeight, boolean above, int tip, int pointer) {
        // Keep the silhouette and its padded shadow inside one atlas page on very large tooltips.
        float outside = pointerOutside(width, bodyHeight), inside = outside + 1, total = bodyHeight + outside;
        scale *= Math.min(1, 1900f / Math.max(1, Math.max(width, total) * scale));
        int pixelsWide = Math.max(1, Math.round(width * scale)), pixelsHigh = Math.max(1, Math.round(total * scale));
        BufferedImage silhouette = new BufferedImage(pixelsWide, pixelsHigh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = silhouette.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(java.awt.Color.WHITE);
            float bodyTop = above ? 0 : outside * scale;
            float bodyPixels = bodyHeight * scale, radius = RADIUS * scale;
            graphics.fill(new RoundRectangle2D.Float(0, bodyTop, pixelsWide, bodyPixels, radius * 2, radius * 2));
            float bodyBottom = bodyTop + bodyPixels;
            float base = above ? bodyBottom - inside * scale : bodyTop + inside * scale;
            float apex = above ? base + (inside + outside) * scale : base - (inside + outside) * scale;
            float half = pointer * scale / 2f, tipX = tip * scale;
            graphics.fill(roundedTriangle(tipX - half, base, tipX + half, base, tipX, apex, 3 * scale));
        } finally {
            graphics.dispose();
        }
        BufferedImage shadow = UiMasks.shadow(silhouette, 0, SHADOW_SIGMA * scale);
        float padding = (float) Math.ceil(3 * SHADOW_SIGMA * scale) / scale;
        // Group 89's two inner shadows: radius 2, offsets (0,-2) black 25% and (0,+2) white 10%.
        int offset = Math.max(1, Math.round(2 * scale));
        int[] coverage = alphaPlane(silhouette);
        return new Masks(silhouette, shadow,
                innerShadow(coverage, pixelsWide, pixelsHigh, offset, offset),
                innerShadow(coverage, pixelsWide, pixelsHigh, -offset, offset),
                pixelsWide / scale, pixelsHigh / scale, padding);
    }

    private static int[] alphaPlane(BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        int[] pixels = image.getRGB(0, 0, width, height, null, 0, width), alpha = new int[pixels.length];
        for (int i = 0; i < pixels.length; i++) alpha[i] = pixels[i] >>> 24;
        return alpha;
    }

    /**
     * One Figma inner shadow: the shape minus the shape shifted by {@code shiftDown}, blurred by
     * {@code radius} and clipped back inside the silhouette. With the design's radius 2 and a 2 px
     * offset this is a soft band hugging the edge, not a hard rim.
     */
    private static BufferedImage innerShadow(int[] coverage, int width, int height, int shiftDown, int radius) {
        // The shifted copy is blurred first, so the shadow keeps full strength against the edge and
        // fades inward over the blur radius. Cutting a hard band and blurring that instead would
        // spread the same amount of light over twice the area and halve the visible shadow.
        int[] shifted = new int[coverage.length];
        for (int y = 0; y < height; y++) {
            int sourceY = y - shiftDown;
            if (sourceY < 0 || sourceY >= height) continue;
            System.arraycopy(coverage, sourceY * width, shifted, y * width, width);
        }
        blur(shifted, width, height, radius);
        int[] pixels = new int[coverage.length];
        for (int i = 0; i < coverage.length; i++) {
            int alpha = coverage[i] * (255 - shifted[i]) / 255;
            if (alpha > 0) pixels[i] = alpha << 24 | 0xffffff;
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, pixels, 0, width);
        return image;
    }

    /** Two separable box passes approximate a Gaussian of the same width closely enough. */
    private static void blur(int[] values, int width, int height, int radius) {
        if (radius <= 0) return;
        int[] line = new int[Math.max(width, height)];
        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < height; y++) {
                box(values, y * width, 1, width, radius, line);
                System.arraycopy(line, 0, values, y * width, width);
            }
            for (int x = 0; x < width; x++) {
                box(values, x, width, height, radius, line);
                for (int y = 0; y < height; y++) values[y * width + x] = line[y];
            }
        }
    }

    private static void box(int[] values, int start, int step, int length, int radius, int[] out) {
        int window = radius * 2 + 1;
        long sum = 0;
        for (int i = -radius; i <= radius; i++) sum += values[start + clamp(i, length - 1) * step];
        for (int i = 0; i < length; i++) {
            out[i] = (int) (sum / window);
            sum += values[start + clamp(i + radius + 1, length - 1) * step]
                    - values[start + clamp(i - radius, length - 1) * step];
        }
    }

    private static int clamp(int index, int last) {
        return index < 0 ? 0 : Math.min(index, last);
    }

    private static Path2D.Float roundedTriangle(float x1, float y1, float x2, float y2, float x3, float y3,
                                               float radius) {
        Path2D.Float path = new Path2D.Float();
        corner(path, x1, y1, x3, y3, x2, y2, radius, true);
        corner(path, x2, y2, x1, y1, x3, y3, radius, false);
        corner(path, x3, y3, x2, y2, x1, y1, radius, false);
        path.closePath();
        return path;
    }

    private static void corner(Path2D path, float x, float y, float previousX, float previousY,
                               float nextX, float nextY, float radius, boolean start) {
        float incoming = (float) Math.hypot(previousX - x, previousY - y);
        float outgoing = (float) Math.hypot(nextX - x, nextY - y);
        if (incoming == 0 || outgoing == 0) return;
        float r = Math.min(radius, Math.min(incoming, outgoing) / 2);
        float entryX = x + (previousX - x) / incoming * r, entryY = y + (previousY - y) / incoming * r;
        if (start) path.moveTo(entryX, entryY);
        else path.lineTo(entryX, entryY);
        path.quadTo(x, y, x + (nextX - x) / outgoing * r, y + (nextY - y) / outgoing * r);
    }

    public static List<String> wrap(UiRenderer ui, String text, float width, TextEngine.Style style) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n")) {
            String remaining = paragraph;
            while (!remaining.isEmpty()) {
                int end = remaining.length();
                while (end > 0 && ui.textWidth(remaining.substring(0, end), style) > width)
                    end = remaining.offsetByCodePoints(end, -1);
                if (end == 0) end = remaining.offsetByCodePoints(0, 1);
                if (end < remaining.length()) {
                    int space = remaining.lastIndexOf(' ', end);
                    if (space > 0) end = space;
                }
                lines.add(remaining.substring(0, end).stripTrailing());
                remaining = remaining.substring(end).stripLeading();
            }
        }
        return lines.isEmpty() ? List.of("") : lines;
    }

    public static String fit(UiRenderer ui, String text, float width, TextEngine.Style style) {
        if (text == null) return "";
        if (ui.textWidth(text, style) <= width) return text;
        int end = text.length();
        while (end > 0 && ui.textWidth(text.substring(0, end) + "…", style) > width)
            end = text.offsetByCodePoints(end, -1);
        return end == 0 ? "" : text.substring(0, end) + "…";
    }

    private static TextEngine.Style style(float size, int weight) {
        return new TextEngine.Style("sn-pro", size, Map.of("wght", (float) weight));
    }
}
