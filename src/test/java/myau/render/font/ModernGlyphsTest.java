package myau.render.font;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.function.IntFunction;
import myau.CombatFoundationIntegrationTest;
import myau.argentum.render.gui.font.Glyph;
import myau.argentum.render.gui.font.ModernGlyphs;
import org.junit.Test;

/** The packaged modern glyph mapping keeps ASCII and unmatched code points on the normal fallback. */
public class ModernGlyphsTest {
    @org.junit.BeforeClass
    public static void minecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Test
    public void nonAsciiCodePointsUsePackagedModernGlyphsAndEverythingElseFallsThrough() {
        IntFunction<Glyph> glyphs = ModernGlyphs.provider();

        assertNull("ASCII keeps the client bitmap font", glyphs.apply('A'));
        assertNull("unmapped code points keep the normal fallback", glyphs.apply(0xE000));

        Glyph star = glyphs.apply(0x2605);
        assertNotNull(star);
        assertTrue(star.visible());
        assertFalse(star.unicodePage);
        assertEquals(8.0F, star.advance, 0.0F);
        assertEquals(0.0F, star.top, 0.0F);
        assertEquals(8.0F, star.height, 0.0F);

        Glyph accented = glyphs.apply(0x00E9);
        assertNotNull(accented);
        assertEquals(6.0F, accented.advance, 0.0F);
        assertEquals(-3.0F, accented.top, 0.0F);
        assertEquals(12.0F, accented.height, 0.0F);
    }
}
