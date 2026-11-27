package myau.render.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Compiled Figma Account Manager / Wii U style concept, node 303:66. */
final class UiDialogSkin {
    private record Key(float width, float height, float scale, boolean panel, boolean field, float radius) {}
    record Masks(BufferedImage fill, BufferedImage border, BufferedImage top,
                 BufferedImage bottom, BufferedImage softTop, BufferedImage shadow, float shadowPadding) {}
    private UiDialogSkin() {}

    static Masks masks(UiRect r, float pixelScale, boolean panel, boolean field) {
        return prepare(r, pixelScale, panel, field).join();
    }

    static Masks buttonMasks(UiRect r, float pixelScale, float radius) {
        return prepare(r, pixelScale, false, false, radius).join();
    }

    static java.util.concurrent.CompletableFuture<Masks> prepare(UiRect r, float pixelScale, boolean panel, boolean field) {
        return prepare(r, pixelScale, panel, field, r.height()/2);
    }

    private static java.util.concurrent.CompletableFuture<Masks> prepare(UiRect r, float pixelScale, boolean panel, boolean field, float radius) {
        float scale = Math.min(Math.max(.5f, Math.round(pixelScale * 4) / 4f),
                Math.min(2, 1800 / Math.max(r.width(), r.height())));
        Key key = new Key(r.width(), r.height(), scale, panel, field, radius);
        return UiAssets.generated(key, () -> create(key));
    }

    private static Masks create(Key key) {
        float w = key.width(), h = key.height(), scale = key.scale();
        boolean rectangularButton = !key.panel() && !key.field() && key.radius() < h/2;
        Shape shape = key.panel() ? outline(w, h) : key.field() ? field(w, h) : rectangularButton ? field(w, h, key.radius()) :
                new RoundRectangle2D.Float(0, 0, w, h, h, h);
        BufferedImage fill = raster(shape, w, h, scale);
        float effectScale=key.field() || key.panel()?1:h/UiDialog.BUTTON_HEIGHT;
        Area edge = new Area(new BasicStroke(key.panel() ? 2 : 2 * UiDialog.HIGHLIGHT_STROKE * (rectangularButton ? effectScale : 1)).createStrokedShape(shape));
        edge.intersect(new Area(shape));
        BufferedImage border = key.panel() || key.field() || rectangularButton ? raster(edge, w, h, scale) : null;
        BufferedImage top = key.panel() ? null : inner(fill, Math.round(2 * scale * effectScale), 2 * scale * effectScale);
        BufferedImage bottom = key.panel() || key.field() ? null : inner(fill, -Math.round(2 * scale * effectScale), 2 * scale * effectScale);
        BufferedImage shadow = null;
        float padding = 0;
        if (key.panel()) {
            // Shadows need less resolution than the one-pixel outline; never convolve a full DPI panel.
            BufferedImage small = raster(shape, w, h, .5f);
            shadow = UiMasks.shadow(small, 0, 40.666664f / 4);
            int pad = (shadow.getWidth() - small.getWidth()) / 2;
            padding = pad * 2;
            for (int y = 0; y < small.getHeight(); y++) for (int x = 0; x < small.getWidth(); x++) {
                int alpha = (shadow.getRGB(x + pad, y + pad) >>> 24) * (255 - (small.getRGB(x, y) >>> 24)) / 255;
                shadow.setRGB(x + pad, y + pad, alpha << 24 | 0xffffff);
            }
        }
        return new Masks(fill, border, top, bottom, key.panel() || key.field() ? null : inner(fill, Math.round(scale*effectScale), 2 * scale*effectScale), shadow, padding);
    }

    private static BufferedImage raster(Shape shape, float width, float height, float scale) {
        BufferedImage image = new BufferedImage(Math.max(1, (int)Math.ceil(width * scale)),
                Math.max(1, (int)Math.ceil(height * scale)), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.scale(scale, scale); g.setColor(Color.WHITE); g.fill(shape);
        } finally { g.dispose(); }
        return image;
    }

    private static BufferedImage inner(BufferedImage fill, int offset, float sigma) {
        BufferedImage blurred = UiMasks.shadow(fill, 0, sigma);
        int pad = (blurred.getWidth() - fill.getWidth()) / 2;
        BufferedImage result = new BufferedImage(fill.getWidth(), fill.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < fill.getHeight(); y++) for (int x = 0; x < fill.getWidth(); x++) {
            int sy = y + pad - offset;
            int shifted = sy < 0 || sy >= blurred.getHeight() ? 0 : blurred.getRGB(x + pad, sy) >>> 24;
            int alpha = (fill.getRGB(x, y) >>> 24) * (255 - shifted) / 255;
            result.setRGB(x, y, alpha << 24 | 0xffffff);
        }
        return result;
    }

    private static Shape field(float w, float h) {
        return field(w, h, 4);
    }

    private static Shape field(float w, float h, float radius) {
        // Continuous cubic transitions preserve the requested corner radius.
        float r = Math.min(radius, Math.min(w, h) / 2), e = r * 2;
        Path2D.Float p = new Path2D.Float();
        p.moveTo(e, 0); p.lineTo(w-e, 0); p.curveTo(w, 0, w, 0, w, e);
        p.lineTo(w, h-e); p.curveTo(w, h, w, h, w-e, h);
        p.lineTo(e, h); p.curveTo(0, h, 0, h, 0, h-e);
        p.lineTo(0, e); p.curveTo(0, 0, 0, 0, e, 0); p.closePath();
        return p;
    }

    static Shape outline(float width, float height) {
        // SVG coordinates include 40.6667 points of shadow overflow. Stretch the middle only.
        double[][] curves = {
            {41.7281,57.8904,41.9107,51.2667,46.1332,47.0437},
            {50.3557,42.8207,57.0003,42.6367,70.2896,42.2687},
            {149.084,40.0871,204.687,40.1586,289.252,42.3306},
            {302.722,42.6766,309.457,42.8496,313.699,47.1268},
            {317.942,51.4041,318.059,58.1092,318.294,71.5195},
            {318.851,103.384,318.75,128.61,318.213,160.484},
            {317.987,173.898,317.875,180.606,313.662,184.881},
            {309.449,189.155,302.746,189.367,289.338,189.789},
            {207.328,192.374,151.558,192.227,70.1419,189.735},
            {56.904,189.33,50.2851,189.127,46.0782,184.91},
            {41.8713,180.692,41.6864,174.112,41.3166,160.953},
            {40.4094,128.668,40.477,103.274,41.3629,71.138}
        };
        Path2D.Double p = new Path2D.Double();
        p.moveTo(map(41.3629, 278, width), map(71.138, 151, height));
        for (double[] c : curves) p.curveTo(map(c[0],278,width),map(c[1],151,height),
                map(c[2],278,width),map(c[3],151,height),map(c[4],278,width),map(c[5],151,height));
        p.closePath(); return p;
    }
    private static double map(double coordinate, double original, double size) {
        double v = coordinate - 40.666667, end = 30;
        if (size < end * 2) return v * size / original;
        if (v < end) return v;
        if (v > original - end) return size - (original - v);
        return end + (v - end) * (size - end * 2) / (original - end * 2);
    }
}
