package myau.argentum;

import org.embeddedt.embeddium.api.util.ColorABGR;
import org.junit.Test;
import static org.junit.Assert.*;

public class CeleritasTest {
    @Test public void colorPacking() {
        int color = ColorABGR.pack(17, 34, 51, 68);
        assertEquals(0x44332211, color);
        assertEquals(17, ColorABGR.unpackRed(color));
        assertEquals(51, ColorABGR.unpackBlue(color));
        assertEquals(68, ColorABGR.unpackAlpha(color));
    }
    @Test public void optionsJsonRoundTrip() {
        var gson = new com.google.gson.GsonBuilder().setFieldNamingPolicy(com.google.gson.FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create();
        var options = new org.embeddedt.embeddium.impl.gui.SodiumGameOptions();
        options.performance.chunkBuilderThreads = 3;
        var decoded = gson.fromJson(gson.toJson(options), org.embeddedt.embeddium.impl.gui.SodiumGameOptions.class);
        assertEquals(3, decoded.performance.chunkBuilderThreads);
        assertTrue(decoded.performance.alwaysDeferChunkUpdates);
    }
}
