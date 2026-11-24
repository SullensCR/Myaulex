package myau.render.boot;

import static org.junit.Assert.*;
import java.awt.image.BufferedImage;
import org.junit.Test;

public class BootArtworkTest {
    @Test public void catUsesOriginalAspectGradientAndAntialiasedStrokeCoverage() {
        BufferedImage image = BootArtwork.cat(300);
        assertEquals(182, image.getWidth());
        assertEquals(300, image.getHeight());
        int antialiased = 0, opaque = 0;
        boolean bright = false, dark = false;
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            int pixel = image.getRGB(x, y), alpha = pixel >>> 24;
            if (alpha > 0 && alpha < 255) antialiased++;
            if (alpha == 255) opaque++;
            int rgb = pixel & 0xffffff;
            bright |= alpha > 200 && rgb > 0x9999cc;
            dark |= alpha > 200 && rgb < 0x606090;
        }
        assertTrue(antialiased > 40);
        assertTrue(opaque > 200);
        assertTrue("gradient includes its bright stop", bright);
        assertTrue("gradient reaches its dark stop", dark);
        assertEquals(0, image.getRGB(0, 0) >>> 24);
    }

    @Test public void catShadowIsSeparateSoftOffsetOuterOnlyCoverage() {
        BufferedImage cat = BootArtwork.cat(300);
        BufferedImage shadow = BootArtwork.catShadow(300);
        assertEquals(cat.getWidth() + 30, shadow.getWidth());
        assertEquals(cat.getHeight() + 38, shadow.getHeight());
        int maxAlpha = 0, maxX = 0, maxY = 0, lastY = 0, count = 0;
        for (int y = 0; y < shadow.getHeight(); y++) for (int x = 0; x < shadow.getWidth(); x++) {
            int alpha = shadow.getRGB(x, y) >>> 24;
            if (alpha > maxAlpha) { maxAlpha = alpha; maxX = x; maxY = y; }
            if (alpha > 0) { count++; lastY = y; }
        }
        assertTrue(maxAlpha > 30 && maxAlpha < 128);
        assertTrue(count > 1000);
        assertEquals("shadow is black alpha", 0, shadow.getRGB(maxX, maxY) & 0xffffff);
        int pad = 15, offsetY = 8;
        int catBottom = 0;
        for (int y = 0; y < cat.getHeight(); y++) for (int x = 0; x < cat.getWidth(); x++)
            if ((cat.getRGB(x, y) >>> 24) > 0) catBottom = y;
        assertTrue("shadow extends below the source after its SVG offset", lastY > catBottom + pad + offsetY);
        boolean checkedOpaqueSource = false, checkedShiftedShadow = false;
        for (int y = 0; y < cat.getHeight() && (!checkedOpaqueSource || !checkedShiftedShadow); y++)
            for (int x = 0; x < cat.getWidth(); x++) if ((cat.getRGB(x, y) >>> 24) == 255) {
                if (!checkedOpaqueSource) {
                    assertEquals("out operator removes shadow inside the original source", 0,
                            shadow.getRGB(x + pad, y + pad) >>> 24);
                    checkedOpaqueSource = true;
                }
                if (y + offsetY < cat.getHeight() && (cat.getRGB(x, y + offsetY) >>> 24) == 0) {
                    assertTrue("offset silhouette remains visible beyond the source", 
                            (shadow.getRGB(x + pad, y + pad + offsetY) >>> 24) > 0);
                    checkedShiftedShadow = true;
                }
                if (checkedOpaqueSource && checkedShiftedShadow) break;
            }
        assertTrue(checkedOpaqueSource);
        assertTrue(checkedShiftedShadow);
    }

    @Test public void throbberContainsTheOriginalTrackAndActiveSegment() {
        BufferedImage image = BootArtwork.throbber(100);
        assertEquals(100, image.getWidth());
        int track = 0, active = 0, antialiased = 0;
        for (int y = 0; y < 100; y++) for (int x = 0; x < 100; x++) {
            int pixel = image.getRGB(x, y);
            if ((pixel & 0xffffff) == 0x3d435b) track++;
            if ((pixel & 0xffffff) == 0xb9c5ff) active++;
            int a = pixel >>> 24;
            if (a > 0 && a < 255) antialiased++;
        }
        assertTrue(track > 1000);
        assertTrue(active > 1000);
        assertTrue(antialiased > 100);
        assertEquals(0, image.getRGB(50, 50) >>> 24);
    }

    @Test public void generatedArtworkRejectsUnsafeRasterBounds() {
        assertThrows(IllegalArgumentException.class, () -> BootArtwork.cat(0));
        assertThrows(IllegalArgumentException.class, () -> BootArtwork.cat(2047));
        assertThrows(IllegalArgumentException.class, () -> BootArtwork.catShadow(1817));
        assertThrows(IllegalArgumentException.class, () -> BootArtwork.throbber(2047));
    }
}
