package myau.render.font;

import org.junit.Test;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class TextEngineTest {
    @Test public void rendersBundledFredokaFooterWithoutMissingGlyphs() {
        try (TextEngine engine = new TextEngine()) {
            assertTrue(engine.axes("fredoka").containsKey("wght"));
            TextEngine.Bitmap bitmap=engine.rasterize("Myaulex V2",new TextEngine.Style("fredoka",10,Map.of("wght",400f)),2);
            assertTrue(bitmap.advance()>20);
            assertTrue(engine.missingGlyphs().isEmpty());
        }
    }

    @Test public void readsActualVariableAxesAndRendersWeightInstances() {
        try (TextEngine engine = new TextEngine()) {
            assertEquals(200f, engine.axes("sn-pro").get("wght").minimum(), 0);
            assertEquals(900f, engine.axes("sn-pro").get("wght").maximum(), 0);
            Map<String, TextEngine.Axis> google = engine.axes("google-sans-flex");
            assertEquals(6f, google.get("opsz").minimum(), 0);
            assertEquals(144f, google.get("opsz").maximum(), 0);
            assertEquals(6, google.size());
            TextEngine.Bitmap light = engine.rasterize("Variable", new TextEngine.Style("sn-pro", 24, Map.of("wght", 200f)), 1);
            TextEngine.Bitmap heavy = engine.rasterize("Variable", new TextEngine.Style("sn-pro", 24, Map.of("wght", 900f)), 1);
            assertTrue(pixelDifference(light.image(), heavy.image()) > 0);
            assertTrue(Math.abs(light.advance() - heavy.advance()) > .1f);
        }
    }

    @Test public void googleCustomAxesAndOpticalSizeUseRealFontVariations() {
        try (TextEngine engine = new TextEngine()) {
            TextEngine.Bitmap base = engine.rasterize("Flex", new TextEngine.Style("google-sans-flex", 14, Map.of()), 1);
            TextEngine.Bitmap custom = engine.rasterize("Flex", new TextEngine.Style("google-sans-flex", 14,
                    Map.of("wght", 800f, "wdth", 70f, "GRAD", 80f, "ROND", 80f, "slnt", -8f)), 1);
            assertTrue(pixelDifference(base.image(), custom.image()) > 0);
            engine.rasterize("Ag", new TextEngine.Style("google-sans-flex", 12, Map.of()), 1);
            String statusAtOne = engine.status();
            engine.rasterize("Ag", new TextEngine.Style("google-sans-flex", 12, Map.of()), 2);
            assertEquals(statusAtOne, engine.status());
            assertTrue(engine.status().contains("opsz=12.0"));
        }
    }

    @Test public void shapesClustersBidiAndReportsMissingGlyphs() {
        try (TextEngine engine = new TextEngine()) {
            TextEngine.Bitmap ligature = engine.rasterize("office fi", new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            TextEngine.Bitmap arrow = engine.rasterize("->", new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            TextEngine.Bitmap hyphen = engine.rasterize("-", new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            TextEngine.Bitmap greater = engine.rasterize(">", new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            TextEngine.Bitmap combining = engine.rasterize("e\u0301", new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            String mixedText = "abc אבג 123";
            TextEngine.Bitmap bidi = engine.rasterize(mixedText, new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            assertTrue(ligature.advance() > 0 && pixelDifference(ligature.image(), combining.image()) > 0);
            assertTrue("documented arrow ligature should shape", arrow.advance() < hyphen.advance() + greater.advance() - .2f);
            assertTrue(bidi.advance() > 0 && pixelDifference(bidi.image(), ligature.image()) > 0);
            List<String> visualRuns = TextEngine.bidiRuns(mixedText).stream().map(run -> mixedText.substring(run.start(), run.end())).toList();
            assertEquals(List.of("abc ", "123", "אבג "), visualRuns);
            assertTrue(engine.status(), engine.status().contains("bidi runs=3"));
            assertTrue(engine.status(), engine.status().contains("script runs=3"));
            TextEngine.Bitmap[] parts = {engine.rasterize("abc ", new TextEngine.Style("sn-pro", 16, Map.of()), 1),
                    engine.rasterize("123", new TextEngine.Style("sn-pro", 16, Map.of()), 1),
                    engine.rasterize("אבג ", new TextEngine.Style("sn-pro", 16, Map.of()), 1)};
            assertEquals("raster pixels must follow visual bidi run order", 0, pixelDifference(bidi.image(), composeAtBaseline(bidi, parts)));
            engine.rasterize("A\uD83E\uDDDFA", new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            assertTrue(engine.status().contains("missing glyphs="));
            assertFalse(engine.status().contains("missing glyphs=0"));
            assertTrue(engine.missingGlyphs().contains(0x1F9DF));
            engine.rasterize("A\uD83E\uDDDFA", new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            assertEquals("cache hits restore matching missing-glyph diagnostics", List.of(0x1F9DF), engine.missingGlyphs());
            engine.rasterize("plain ASCII", new TextEngine.Style("sn-pro", 16, Map.of()), 1);
            assertTrue(engine.missingGlyphs().isEmpty());
        }
    }

    @Test public void rejectsUnsupportedAndNonFiniteAxesButClampsSupportedValues() {
        try (TextEngine engine = new TextEngine()) {
            assertThrows(IllegalArgumentException.class, () -> engine.rasterize("x", new TextEngine.Style("sn-pro", 12, Map.of("GRAD", 10f)), 1));
            assertThrows(IllegalArgumentException.class, () -> new TextEngine.Style("sn-pro", 12, Map.of("wght", Float.NaN)));
            TextEngine.Bitmap clamped = engine.rasterize("x", new TextEngine.Style("sn-pro", 12, Map.of("wght", 5000f)), 1);
            TextEngine.Bitmap max = engine.rasterize("x", new TextEngine.Style("sn-pro", 12, Map.of("wght", 900f)), 1);
            assertEquals(0, pixelDifference(clamped.image(), max.image()));
        }
    }

    @Test public void fallsBackOnlyWhenAlternateBundledFontCoversWholeRun() {
        try (TextEngine engine = new TextEngine()) {
            TextEngine.Bitmap fallback = engine.rasterize("\u2780", new TextEngine.Style("sn-pro", 18, Map.of("wght", 650f)), 1);
            assertTrue(fallback.advance() > 0);
            assertTrue(engine.status(), engine.status().contains("fallback runs=1"));
            assertTrue(engine.missingGlyphs().isEmpty());

            engine.rasterize("\uD83D\uDE00", new TextEngine.Style("sn-pro", 18, Map.of()), 1);
            assertTrue(engine.status(), engine.status().contains("fallback runs=0"));
            assertFalse("emoji absent from both bundled fonts must remain reported", engine.missingGlyphs().isEmpty());
        }
    }

    @Test public void preservesWhitespaceAdvanceAndInkBearing() {
        try (TextEngine engine = new TextEngine()) {
            TextEngine.Bitmap spaces = engine.rasterize("   ", new TextEngine.Style("sn-pro", 14, Map.of()), 2);
            TextEngine.Bitmap descender = engine.rasterize("j", new TextEngine.Style("sn-pro", 14, Map.of()), 2);
            assertTrue(spaces.advance() > 0);
            assertTrue(spaces.originX() >= 2);
            assertTrue(descender.baseline() > 0 && descender.originX() >= 0);
            boolean hasInk = false;
            for (int y = 0; y < spaces.image().getHeight(); y++) for (int x = 0; x < spaces.image().getWidth(); x++)
                hasInk |= (spaces.image().getRGB(x, y) >>> 24) != 0;
            assertFalse(hasInk);
        }
    }

    @Test public void multilineUsesCommonOriginWithoutClippingNegativeBearing() {
        try (TextEngine engine = new TextEngine()) {
            TextEngine.Style style = new TextEngine.Style("sn-pro", 128, Map.of());
            TextEngine.Bitmap single = engine.rasterize("j", style, 1);
            TextEngine.Bitmap multiline = engine.rasterize("A\nj", style, 1);
            int dx = Math.round(multiline.originX() - single.originX());
            int singleTop = firstInkRow(single.image(), 0);
            int multiTop = firstInkRow(multiline.image(), (int)Math.ceil(128 * 1.25f));
            assertTrue("expected ink on the second line", multiTop >= 0);
            int dy = multiTop - singleTop;
            for (int y = 0; y < single.height(); y++) for (int x = 0; x < single.width(); x++) {
                if ((single.image().getRGB(x, y) >>> 24) == 0) continue;
                int tx = x + dx, ty = y + dy;
                assertTrue("second-line ink clipped at left", tx >= 0);
                assertTrue("second-line ink clipped at right", tx < multiline.width());
                assertTrue("second-line ink clipped vertically", ty >= 0 && ty < multiline.height());
                assertEquals("second-line ink differs from standalone j", single.image().getRGB(x, y) >>> 24,
                        multiline.image().getRGB(tx, ty) >>> 24);
            }
        }
    }

    @Test public void warmRasterAndMeasureReuseBoundedResolvedResults() {
        try (TextEngine engine = new TextEngine()) {
            TextEngine.Style style = new TextEngine.Style("sn-pro", 12, Map.of("wght", 450f));
            TextEngine.Bitmap first = engine.rasterize("Warm", style, 1);
            int entries = engine.cachedRasterCount();
            assertSame(first, engine.rasterize("Warm", style, 1));
            assertEquals(first.advance(), engine.measure("Warm", style, 1), 0);
            assertEquals(entries, engine.cachedRasterCount());
            assertNotSame(first, engine.rasterize("Warm", style, 2));
            for (int weight = 200; weight < 500; weight++)
                engine.rasterize("Axis", new TextEngine.Style("sn-pro", 12, Map.of("wght", (float)weight)), 1);
            assertTrue(engine.cachedRasterCount() <= 256);
            assertTrue(engine.cachedRasterBytes() <= 16L * 1024 * 1024);
            assertTrue(engine.cachedInstanceCount() <= 32);
            engine.close();
            assertEquals(0, engine.cachedRasterCount());
            assertEquals(0, engine.cachedInstanceCount());
        }
    }

    @Test public void repeatedEngineLifetimesReleaseNativeResources() {
        for (int i = 0; i < 20; i++) {
            TextEngine engine = new TextEngine();
            engine.rasterize("reload", new TextEngine.Style("sn-pro", 14, Map.of()), 1);
            engine.close();
            engine.close();
            assertEquals("closed", engine.status());
            assertEquals(List.of(), engine.missingGlyphs());
        }
    }

    @Test public void registersAndSafelyReplacesClientFonts() throws IOException {
        try (TextEngine engine = new TextEngine()) {
            assertEquals(1L, engine.resourceGeneration());
            byte[] snPro = resource("/assets/myau/renderer/font/SNPro-VariableFont_wght.ttf");
            byte[] google = resource("/assets/myau/renderer/font/GoogleSansFlex.ttf");
            engine.registerFont("client-display", snPro);
            assertEquals(2L, engine.resourceGeneration());
            assertEquals(engine.axes("sn-pro"), engine.axes("client-display"));
            TextEngine.Style style = new TextEngine.Style("client-display", 18, Map.of("wght", 700f));
            TextEngine.Bitmap before = engine.rasterize("Registered", style, 1);
            int cached = engine.cachedRasterCount();
            assertTrue(cached > 0);

            assertThrows(IllegalArgumentException.class, () -> engine.registerFont("client-display", new byte[]{1, 2, 3}));
            assertEquals("invalid replacement preserves the old font and generation", 2L, engine.resourceGeneration());
            assertSame(before, engine.rasterize("Registered", style, 1));

            engine.registerFont("client-display", google);
            assertEquals(3L, engine.resourceGeneration());
            assertTrue(engine.axes("client-display").containsKey("opsz"));
            assertEquals(0, engine.cachedRasterCount());
            assertTrue(engine.rasterize("Registered", style, 1).advance() > 0);
            assertThrows(IllegalArgumentException.class, () -> engine.axes("not-registered"));
            assertThrows(IllegalArgumentException.class, () -> new TextEngine.Style("bad font id", 12, Map.of()));
        }
    }

    private static int pixelDifference(BufferedImage a, BufferedImage b) {
        int difference = Math.abs(a.getWidth() - b.getWidth()) + Math.abs(a.getHeight() - b.getHeight());
        for (int y = 0; y < Math.min(a.getHeight(), b.getHeight()); y++) for (int x = 0; x < Math.min(a.getWidth(), b.getWidth()); x++)
            if ((a.getRGB(x, y) >>> 24) != (b.getRGB(x, y) >>> 24)) difference++;
        return difference;
    }

    private static BufferedImage composeAtBaseline(TextEngine.Bitmap line, TextEngine.Bitmap[] parts) {
        BufferedImage image = new BufferedImage(line.width(), line.height(), BufferedImage.TYPE_INT_ARGB);
        float advance = 0;
        for (TextEngine.Bitmap part : parts) {
            int xOffset = (int)Math.floor(line.originX() + advance - part.originX());
            int yOffset = Math.round(line.baseline() - part.baseline());
            for (int y = 0; y < part.height(); y++) for (int x = 0; x < part.width(); x++) {
                int tx = x + xOffset, ty = y + yOffset;
                if (tx >= 0 && ty >= 0 && tx < image.getWidth() && ty < image.getHeight()) {
                    int source = part.image().getRGB(x, y);
                    if ((source >>> 24) > (image.getRGB(tx, ty) >>> 24)) image.setRGB(tx, ty, source);
                }
            }
            advance += part.advance();
        }
        return image;
    }

    private static int firstInkRow(BufferedImage image, int startRow) {
        for (int y = startRow; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++)
            if ((image.getRGB(x, y) >>> 24) != 0) return y;
        return -1;
    }

    private static byte[] resource(String path) throws IOException {
        try (InputStream in = TextEngineTest.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Missing test font " + path);
            return in.readAllBytes();
        }
    }
}
