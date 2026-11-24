package myau.render.boot;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import myau.render.ui.UiMasks;

/** Compiled supplied boot geometry; there is no general SVG importer. */
public final class BootArtwork {
    private static final double CAT_WIDTH = 91, CAT_HEIGHT = 150;
    private static final Color[] CAT_COLORS = {new Color(0xb8baff), new Color(0x7e83ff), new Color(0x434678)};
    private static final float[] CAT_STOPS = {0, .201923f, .644231f};
    private static final float[] GRADIENT_X = {85.5f, 3.5f};
    private static final float[] GRADIENT_Y = {3.5f, 145};

    private BootArtwork() {}

    /** Returns the 91:150 cat artwork at exactly {@code physicalHeight} pixels, without a shadow. */
    public static BufferedImage cat(int physicalHeight) {
        checkSize(physicalHeight, 2046);
        int width = Math.max(1, (int) Math.round(CAT_WIDTH * physicalHeight / CAT_HEIGHT));
        BufferedImage image = new BufferedImage(width, physicalHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            antialias(g);
            double scale = physicalHeight / CAT_HEIGHT;
            g.scale(scale, scale);
            g.setPaint(new LinearGradientPaint(GRADIENT_X[0], GRADIENT_Y[0], GRADIENT_X[1], GRADIENT_Y[1],
                    CAT_STOPS, CAT_COLORS, LinearGradientPaint.CycleMethod.NO_CYCLE));
            g.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10, null, 0));
            for (Path2D path : catStrokes()) g.draw(path);
            Path2D eye = path("M64.2971 22.5685 C64.5659 22.4607 65.5108 22.5816 66.0369 23.8883 C66.563 25.1951 65.9654 25.9369 65.6968 26.0454 C65.4284 26.1534 64.4824 26.0334 63.9561 24.726 C63.4299 23.4187 64.0287 22.6765 64.2971 22.5685 Z");
            g.fill(eye);
            g.draw(eye);
        } finally { g.dispose(); }
        return image;
    }

    /**
     * Returns the SVG's separate 50%-opacity Gaussian drop shadow. Place this image at
     * (catX-padding, catY-padding); the shadow silhouette is shifted down by 4*scale.
     * Its buffer has {@code padding=ceil(7.5*scale)} on each side, plus the downward offset.
     */
    public static BufferedImage catShadow(int physicalHeight) {
        checkSize(physicalHeight, 1816);
        BufferedImage cat = cat(physicalHeight);
        double scale = physicalHeight / CAT_HEIGHT;
        float sigma = (float) (2.5 * scale);
        int pad = (int) Math.ceil(3 * sigma);
        int offsetY = (int) Math.round(4 * scale);
        BufferedImage blurred = UiMasks.shadow(cat, 0, sigma);
        int width = blurred.getWidth(), height = blurred.getHeight() + offsetY;
        if (height > 2046) throw new IllegalArgumentException("Boot shadow too large");
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < blurred.getHeight(); y++) for (int x = 0; x < width; x++) {
            int sourceX = x - pad, sourceY = y + offsetY - pad;
            int sourceAlpha = sourceX >= 0 && sourceX < cat.getWidth() && sourceY >= 0 && sourceY < cat.getHeight()
                    ? cat.getRGB(sourceX, sourceY) >>> 24 : 0;
            int alpha = blurred.getRGB(x, y) >>> 24;
            int hardAlpha = Math.min(255, sourceAlpha * 127);
            alpha = Math.round(alpha * (255 - hardAlpha) / 255f * .5f);
            if (alpha != 0) result.setRGB(x, y + offsetY, alpha << 24);
        }
        return result;
    }

    /** Returns the supplied 25:25 track and active segment; callers own any rotation animation. */
    public static BufferedImage throbber(int physicalSize) {
        checkSize(physicalSize, 2046);
        BufferedImage image = new BufferedImage(physicalSize, physicalSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            antialias(g);
            g.scale(physicalSize / 25.0, physicalSize / 25.0);
            g.setColor(new Color(0x3d435b));
            Path2D track = new Path2D.Double(Path2D.WIND_EVEN_ODD);
            track.append(new Ellipse2D.Double(0, 0, 25, 25), false);
            track.append(new Ellipse2D.Double(5, 5, 15, 15), false);
            g.fill(track);
            g.setColor(new Color(0xb9c5ff));
            g.fill(activeTrack());
        } finally { g.dispose(); }
        return image;
    }

    private static void checkSize(int size, int max) {
        if (size < 1 || size > max) throw new IllegalArgumentException("Invalid boot artwork size");
    }

    private static void antialias(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    private static Path2D[] catStrokes() {
        return new Path2D[] {
            path("M52.0685 102.708 C52.0685 93.5818 44.2439 92.2332 44.2439 67.774"),
            path("M60.4845 79.0825 V102.531"),
            path("M68.6607 102.134 C68.6607 94.0769 73.7504 84.3125 73.7504 71.4825 C73.7504 58.6501 72.2024 47.3494 71.7872 40.348"),
            path("M68.8206 41.3574 C68.8206 41.3574 76.7578 40.7358 79.4997 28.3491"),
            path("M56.7103 16.9691 C56.7103 16.9691 53.3821 6.62769 50.5674 6.62769 C47.7528 6.62769 42.8296 20.1215 42.8296 40.4689 C42.8296 45.7252 15.4129 59.5216 21.2251 91.3879 C22.1586 96.5012 24.4948 106.252 24.4948 106.289 C24.4948 106.327 30.4007 128.64 17.7655 128.64 C15.1362 128.64 13.8766 127.185 11.2473 127.185 C8.62035 127.185 6.5 128.98 6.5 131.309 C6.5 133.638 9.10352 139.363 18.38 139.363 C35.1434 139.363 35.7813 125.321 35.7813 116.22 C35.7813 107.119 35.6969 109.936 35.6969 108.447 C35.6969 103.458 39.8532 102.442 41.3965 101.877"),
            path("M62.0722 13.4608 C70.3824 13.4608 72.3315 23.5184 78.6456 23.5184"),
            path("M67.9214 10.4745 C67.9214 10.4745 65.5407 5 63.4861 5 C61.4314 5 58.4667 10.6973 58.4667 10.6973")
        };
    }

    private static Path2D activeTrack() {
        return path("M22.5 12.5 C23.8807 12.5 25.0252 13.6302 24.7508 14.9834 C24.3968 16.7298 23.6714 18.3901 22.6127 19.8473 C21.0611 21.9829 18.8733 23.5725 16.3627 24.3882 C13.8522 25.2039 11.1478 25.2039 8.63729 24.3882 C6.92428 23.8316 5.36151 22.9148 4.04858 21.71 C3.03127 20.7765 3.29281 19.1894 4.40983 18.3779 C5.52685 17.5663 7.07641 17.8611 8.20879 18.6511 C8.81103 19.0712 9.47537 19.4032 10.1824 19.6329 C11.6887 20.1224 13.3113 20.1224 14.8176 19.6329 C16.324 19.1435 17.6367 18.1897 18.5676 16.9084 C19.0046 16.307 19.3469 15.6479 19.5872 14.954 C20.0389 13.6493 21.1193 12.5 22.5 12.5 Z");
    }

    private static Path2D path(String svg) {
        Path2D.Double p = new Path2D.Double();
        int[] i = {0};
        double[] xy = new double[2];
        char command = 0;
        while (i[0] < svg.length()) {
            skip(svg, i);
            if (i[0] == svg.length()) break;
            char c = svg.charAt(i[0]);
            if (Character.isLetter(c)) { command = c; i[0]++; }
            switch (command) {
                case 'M' -> { number(svg, i, xy); p.moveTo(xy[0], xy[1]); command = 'L'; }
                case 'L' -> { number(svg, i, xy); p.lineTo(xy[0], xy[1]); }
                case 'H' -> { double x = number(svg, i); p.lineTo(x, p.getCurrentPoint().getY()); }
                case 'V' -> { double y = number(svg, i); p.lineTo(p.getCurrentPoint().getX(), y); }
                case 'C' -> { double x1=number(svg,i), y1=number(svg,i), x2=number(svg,i), y2=number(svg,i), x=number(svg,i), y=number(svg,i); p.curveTo(x1,y1,x2,y2,x,y); }
                case 'Z', 'z' -> { p.closePath(); command = 0; }
                default -> throw new IllegalArgumentException("Unsupported compiled SVG command: " + command);
            }
        }
        return p;
    }

    private static void number(String s, int[] i, double[] pair) { pair[0]=number(s,i); pair[1]=number(s,i); }
    private static double number(String s, int[] i) {
        skip(s, i); int start=i[0];
        if (i[0] < s.length() && (s.charAt(i[0])=='-' || s.charAt(i[0])=='+')) i[0]++;
        while (i[0] < s.length() && (Character.isDigit(s.charAt(i[0])) || s.charAt(i[0])=='.')) i[0]++;
        if (i[0] < s.length() && (s.charAt(i[0])=='e' || s.charAt(i[0])=='E')) { i[0]++; if(i[0]<s.length()&&(s.charAt(i[0])=='-'||s.charAt(i[0])=='+')) i[0]++; while(i[0]<s.length()&&Character.isDigit(s.charAt(i[0])))i[0]++; }
        return Double.parseDouble(s.substring(start, i[0]));
    }
    private static void skip(String s, int[] i) { while(i[0]<s.length()&&(Character.isWhitespace(s.charAt(i[0]))||s.charAt(i[0])==','))i[0]++; }
}
