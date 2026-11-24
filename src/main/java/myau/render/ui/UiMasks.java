package myau.render.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;

/** Coverage-only images; tint and premultiplied composition belong to the GPU. */
public final class UiMasks {
    private UiMasks() {}

    public static BufferedImage exitIcon(int size) {
        if (size < 1 || size > 1024) throw new IllegalArgumentException("Invalid icon size");
        BufferedImage image = new BufferedImage(size + 4, size + 4, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.translate(2, 2);
            graphics.scale(size / 24.0, size / 24.0);
            graphics.setColor(Color.WHITE);
            graphics.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D path = new Path2D.Float();
            path.moveTo(9, 4); path.lineTo(7, 4); path.quadTo(5, 4, 5, 6);
            path.lineTo(5, 18); path.quadTo(5, 20, 7, 20); path.lineTo(9, 20);
            path.moveTo(11, 12); path.lineTo(21, 12);
            path.moveTo(17, 8); path.lineTo(21, 12); path.lineTo(17, 16);
            graphics.draw(path);
        } finally { graphics.dispose(); }
        return image;
    }

    public static BufferedImage shadow(BufferedImage source, int spread, float sigma) {
        if (spread < 0 || spread > 32 || !Float.isFinite(sigma) || sigma <= 0 || sigma > 64)
            throw new IllegalArgumentException("Invalid mask shadow");
        int radius = (int) Math.ceil(3 * sigma), padding = radius + spread;
        int width = source.getWidth() + padding * 2, height = source.getHeight() + padding * 2;
        if (width > 2046 || height > 2046) throw new IllegalArgumentException("Mask too large");
        float[] alpha = new float[width * height];
        for (int y = 0; y < source.getHeight(); y++) for (int x = 0; x < source.getWidth(); x++) {
            float coverage = (source.getRGB(x, y) >>> 24) / 255f;
            for (int dy = -spread; dy <= spread; dy++) for (int dx = -spread; dx <= spread; dx++) {
                if (dx * dx + dy * dy > spread * spread) continue;
                int index = (y + padding + dy) * width + x + padding + dx;
                alpha[index] = Math.max(alpha[index], coverage);
            }
        }
        float[] kernel = new float[radius * 2 + 1];
        float total = 0;
        for (int i = -radius; i <= radius; i++) total += kernel[i + radius] = (float) Math.exp(-i * i / (2 * sigma * sigma));
        for (int i = 0; i < kernel.length; i++) kernel[i] /= total;
        float[] horizontal = new float[alpha.length];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            float value = 0;
            for (int k = -radius; k <= radius; k++) if (x + k >= 0 && x + k < width)
                value += alpha[y * width + x + k] * kernel[k + radius];
            horizontal[y * width + x] = value;
        }
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            float value = 0;
            for (int k = -radius; k <= radius; k++) if (y + k >= 0 && y + k < height)
                value += horizontal[(y + k) * width + x] * kernel[k + radius];
            result.setRGB(x, y, Math.round(value * 255) << 24 | 0xffffff);
        }
        return result;
    }
}
