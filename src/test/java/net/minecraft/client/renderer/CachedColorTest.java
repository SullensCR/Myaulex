package net.minecraft.client.renderer;

import org.joml.Vector4f;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class CachedColorTest {
    @Test public void copiesCachedColorAndUsesWhiteAfterReset() throws Exception {
        var field = GlStateManager.class.getDeclaredField("colorState");
        field.setAccessible(true);
        var color = (GlStateManager.Color) field.get(null);
        float r = color.red, g = color.green, b = color.blue, a = color.alpha;
        try {
            color.red = .2F; color.green = .3F; color.blue = .4F; color.alpha = .5F;
            var out = new Vector4f();
            GlStateManager.getCachedColor(out);
            assertEquals(new Vector4f(.2F, .3F, .4F, .5F), out);
            GlStateManager.resetColor();
            GlStateManager.getCachedColor(out);
            assertEquals(new Vector4f(1), out);
        } finally {
            color.red = r; color.green = g; color.blue = b; color.alpha = a;
        }
    }
}
