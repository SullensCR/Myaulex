package myau.render.accounts;

import java.awt.image.BufferedImage;

/**
 * Small software voxel renderer for the front bust shown by the skin picker. Boxes use the
 * vanilla 64x64 skin layout (including the hat/jacket/sleeve overlay layers) and are rasterized
 * once at 3x before being downsampled, so cached entries stay crisp at UI scale.
 */
final class SkinBusts {
    private record Box(float x0, float x1, float y0, float y1, float z0, float z1,
                       int u, int v, boolean overlay) {}

    private record Vertex(float x, float y, float z, float u, float v) {}

    private static final int SUPERSAMPLE = 3;
    private static final float LIGHT_X = -0.42f, LIGHT_Y = 0.72f, LIGHT_Z = 0.55f;

    private SkinBusts() {}

    static BufferedImage render(BufferedImage skin, int size) {
        return render(skin, size, false);
    }

    static BufferedImage renderHead(BufferedImage skin, int size) {
        if (skin != null && skin.getWidth() == 64)
            skin = new net.minecraft.client.renderer.ImageBufferDownload().parseUserSkin(skin);
        return render(skin, size, true);
    }

    private static BufferedImage render(BufferedImage skin, int size, boolean head) {
        if (skin == null || size < 8) {
            return new BufferedImage(Math.max(1, size), Math.max(1, size), BufferedImage.TYPE_INT_ARGB);
        }
        boolean modern = skin.getHeight() >= skin.getWidth();
        float centreY = head ? 16f : 10.4f;
        float scale = size * SUPERSAMPLE / (head ? 15f : 22.6f);
        float yaw = (float) Math.toRadians(head ? -45 : -19);
        float pitch = (float) Math.toRadians(head ? 30 : 11);
        float cosYaw = (float) Math.cos(yaw), sinYaw = (float) Math.sin(yaw);
        float cosPitch = (float) Math.cos(pitch), sinPitch = (float) Math.sin(pitch);
        int width = size * SUPERSAMPLE, height = size * SUPERSAMPLE;
        float[] depth = new float[width * height];
        java.util.Arrays.fill(depth, Float.NEGATIVE_INFINITY);
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);

        java.util.List<Box> boxes = new java.util.ArrayList<>(8);
        boxes.add(new Box(-4, 4, 12, 20, -4, 4, 0, 0, false));
        boxes.add(new Box(-4, 4, 12, 20, -4, 4, 32, 0, true));
        if (!head) {
        boxes.add(new Box(-4, 4, 0, 12, -2, 2, 16, 16, false));
        boxes.add(new Box(-4, 4, 0, 12, -2, 2, 16, 32, true));
        boxes.add(new Box(-8, -4, 0, 12, -2, 2, 40, 16, false));
        boxes.add(new Box(-8, -4, 0, 12, -2, 2, 40, 32, true));
        boxes.add(new Box(4, 8, 0, 12, -2, 2, modern ? 32 : 40, modern ? 48 : 16, false));
        if (modern) boxes.add(new Box(4, 8, 0, 12, -2, 2, 48, 48, true));

        }
        for (Box box : boxes) {
            float inflate = box.overlay() ? (head ? .5f : .28f) : 0f;
            drawBox(target, depth, skin, box, inflate, width, height, scale, centreY,
                    cosYaw, sinYaw, cosPitch, sinPitch);
        }
        BufferedImage downsampled = downsample(target, size);
        if (head) return downsampled;
        shadow(downsampled);
        return fit(downsampled);
    }

    private static void drawBox(BufferedImage target, float[] depth, BufferedImage skin, Box box, float inflate,
                                int width, int height, float scale, float centreY,
                                float cosYaw, float sinYaw, float cosPitch, float sinPitch) {
        float x0 = box.x0() - inflate, x1 = box.x1() + inflate;
        float y0 = box.y0() - inflate, y1 = box.y1() + inflate;
        float z0 = box.z0() - inflate, z1 = box.z1() + inflate;
        int w = (int) (box.x1() - box.x0()), h = (int) (box.y1() - box.y0()), d = (int) (box.z1() - box.z0());
        int u = box.u(), v = box.v();

        face(target, depth, skin, box.overlay(), width, height, scale, centreY, cosYaw, sinYaw, cosPitch, sinPitch,
                0, 0, 1, u + d, v + d, w, h,
                new float[]{x0, y1, z1}, new float[]{x1, y1, z1}, new float[]{x1, y0, z1}, new float[]{x0, y0, z1});
        face(target, depth, skin, box.overlay(), width, height, scale, centreY, cosYaw, sinYaw, cosPitch, sinPitch,
                0, 0, -1, u + d + w, v + d, w, h,
                new float[]{x1, y1, z0}, new float[]{x0, y1, z0}, new float[]{x0, y0, z0}, new float[]{x1, y0, z0});
        face(target, depth, skin, box.overlay(), width, height, scale, centreY, cosYaw, sinYaw, cosPitch, sinPitch,
                1, 0, 0, u, v + d, d, h,
                new float[]{x1, y1, z1}, new float[]{x1, y1, z0}, new float[]{x1, y0, z0}, new float[]{x1, y0, z1});
        face(target, depth, skin, box.overlay(), width, height, scale, centreY, cosYaw, sinYaw, cosPitch, sinPitch,
                -1, 0, 0, u + d + w, v + d, d, h,
                new float[]{x0, y1, z0}, new float[]{x0, y1, z1}, new float[]{x0, y0, z1}, new float[]{x0, y0, z0});
        face(target, depth, skin, box.overlay(), width, height, scale, centreY, cosYaw, sinYaw, cosPitch, sinPitch,
                0, 1, 0, u + d, v, w, d,
                new float[]{x0, y1, z0}, new float[]{x1, y1, z0}, new float[]{x1, y1, z1}, new float[]{x0, y1, z1});
        face(target, depth, skin, box.overlay(), width, height, scale, centreY, cosYaw, sinYaw, cosPitch, sinPitch,
                0, -1, 0, u + d + w, v, w, d,
                new float[]{x0, y0, z1}, new float[]{x1, y0, z1}, new float[]{x1, y0, z0}, new float[]{x0, y0, z0});
    }

    private static void face(BufferedImage target, float[] depth, BufferedImage skin, boolean overlay,
                             int width, int height, float scale, float centreY,
                             float cosYaw, float sinYaw, float cosPitch, float sinPitch,
                             float nx, float ny, float nz, float u0, float v0, float uw, float vh,
                             float[]... corners) {
        // Rotate the normal: only the Z component decides whether the face looks at the camera.
        float rx = nx * cosYaw + nz * sinYaw;
        float rz = -nx * sinYaw + nz * cosYaw;
        float ry = ny * cosPitch - rz * sinPitch;
        float nz2 = ny * sinPitch + rz * cosPitch;
        if (nz2 <= .001f) return;
        float luminance = .68f + .32f * Math.max(0, rx * LIGHT_X + ry * LIGHT_Y + nz2 * LIGHT_Z);
        Vertex[] vertices = new Vertex[4];
        for (int c = 0; c < 4; c++) {
            float x = corners[c][0], y = corners[c][1] - centreY, z = corners[c][2];
            float xr = x * cosYaw + z * sinYaw;
            float zr = -x * sinYaw + z * cosYaw;
            float yr = y * cosPitch - zr * sinPitch;
            float zr2 = y * sinPitch + zr * cosPitch;
            vertices[c] = new Vertex(width / 2f + xr * scale, height / 2f - yr * scale, zr2,
                    u0 + (c == 0 || c == 3 ? 0 : uw), v0 + (c < 2 ? 0 : vh));
        }
        rasterize(target, depth, skin, vertices, overlay, luminance, width, height);
    }

    private static void rasterize(BufferedImage target, float[] depth, BufferedImage skin, Vertex[] v,
                                  boolean overlay, float shade, int width, int height) {
        int[] order = {0, 1, 2, 0, 2, 3};
        for (int t = 0; t < 6; t += 3) {
            Vertex a = v[order[t]], b = v[order[t + 1]], c = v[order[t + 2]];
            float area = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
            if (Math.abs(area) < 1e-4f) continue;
            int minX = (int) Math.max(0, Math.floor(Math.min(a.x, Math.min(b.x, c.x))));
            int maxX = (int) Math.min(width - 1, Math.ceil(Math.max(a.x, Math.max(b.x, c.x))));
            int minY = (int) Math.max(0, Math.floor(Math.min(a.y, Math.min(b.y, c.y))));
            int maxY = (int) Math.min(height - 1, Math.ceil(Math.max(a.y, Math.max(b.y, c.y))));
            for (int y = minY; y <= maxY; y++) {
                for (int x = minX; x <= maxX; x++) {
                    float px = x + .5f, py = y + .5f;
                    float w0 = ((b.x - a.x) * (py - a.y) - (b.y - a.y) * (px - a.x)) / area;
                    float w1 = ((px - a.x) * (c.y - a.y) - (py - a.y) * (c.x - a.x)) / area;
                    float w2 = 1 - w0 - w1;
                    if (w0 < -.002f || w1 < -.002f || w2 < -.002f) continue;
                    float z = a.z * w2 + b.z * w1 + c.z * w0;
                    int index = y * width + x;
                    if (z <= depth[index]) continue;
                    float u = a.u * w2 + b.u * w1 + c.u * w0;
                    float vv = a.v * w2 + b.v * w1 + c.v * w0;
                    u = Math.max(v[0].u, Math.min(v[2].u - .001f, u));
                    vv = Math.max(v[0].v, Math.min(v[2].v - .001f, vv));
                    int tx = Math.max(0, Math.min(skin.getWidth() - 1, (int) (u * skin.getWidth() / 64f)));
                    int ty = Math.max(0, Math.min(skin.getHeight() - 1, (int) (vv * skin.getWidth() / 64f)));
                    int argb = skin.getRGB(tx, ty);
                    int alpha = argb >>> 24;
                    if (alpha < (overlay ? 8 : 1)) continue;
                    int shaded = 0xff000000
                            | Math.min(255, (int) (((argb >> 16) & 255) * shade)) << 16
                            | Math.min(255, (int) (((argb >> 8) & 255) * shade)) << 8
                            | Math.min(255, (int) ((argb & 255) * shade));
                    target.setRGB(x, y, over(shaded, target.getRGB(x, y), alpha));
                    depth[index] = z;
                }
            }
        }
    }

    private static int over(int top, int bottom, int alpha) {
        if (alpha >= 250) return top;
        int inverse = 255 - alpha;
        int red = ((top >> 16 & 255) * alpha + (bottom >> 16 & 255) * inverse) / 255;
        int green = ((top >> 8 & 255) * alpha + (bottom >> 8 & 255) * inverse) / 255;
        int blue = ((top & 255) * alpha + (bottom & 255) * inverse) / 255;
        int outAlpha = Math.max(top >>> 24, bottom >>> 24);
        return outAlpha << 24 | red << 16 | green << 8 | blue;
    }

    private static BufferedImage downsample(BufferedImage source, int size) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int factor = SUPERSAMPLE;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                long a = 0, r = 0, g = 0, b = 0;
                for (int sy = 0; sy < factor; sy++) {
                    for (int sx = 0; sx < factor; sx++) {
                        int argb = source.getRGB(x * factor + sx, y * factor + sy);
                        int alpha = argb >>> 24;
                        a += alpha;
                        r += (argb >> 16 & 255) * alpha;
                        g += (argb >> 8 & 255) * alpha;
                        b += (argb & 255) * alpha;
                    }
                }
                if (a == 0) { out.setRGB(x, y, 0); continue; }
                int alpha = (int) (a / (factor * factor));
                out.setRGB(x, y, alpha << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a));
            }
        }
        return out;
    }

    /** Crops the transparent padding so the bust fills its square at UI scale. */
    private static BufferedImage fit(BufferedImage image) {
        int size = image.getWidth();
        int minX = size, minY = size, maxX = -1, maxY = -1;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if ((image.getRGB(x, y) >>> 24) == 0) continue;
                if (x < minX) minX = x;
                if (y < minY) minY = y;
                if (x > maxX) maxX = x;
                if (y > maxY) maxY = y;
            }
        }
        if (maxX < minX || maxY < minY) return image;
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, size, size, minX, minY, maxX + 1, maxY + 1, null);
        g.dispose();
        return out;
    }

    /** Soft contact shadow around the cropped bust, matching the design's floating look. */
    private static void shadow(BufferedImage image) {
        int size = image.getWidth();
        int radiusX = Math.max(4, size / 4), radiusY = Math.max(2, size / 14);
        float cx = size / 2f, cy = size - radiusY - 1.5f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = (x - cx) / radiusX, dy = (y - cy) / radiusY;
                float distance = dx * dx + dy * dy;
                if (distance >= 1f) continue;
                int existing = image.getRGB(x, y);
                if ((existing >>> 24) != 0) continue;
                float alpha = (1f - distance) * (1f - distance) * .38f;
                if (alpha <= .004f) continue;
                int sa = Math.round(alpha * 255);
                int inverse = 255 - sa;
                int red = ((0x0b) * sa + (existing >> 16 & 255) * inverse) / 255;
                int green = ((0x0b) * sa + (existing >> 8 & 255) * inverse) / 255;
                int blue = ((0x14) * sa + (existing & 255) * inverse) / 255;
                image.setRGB(x, y, sa << 24 | red << 16 | green << 8 | blue);
            }
        }
    }
}
