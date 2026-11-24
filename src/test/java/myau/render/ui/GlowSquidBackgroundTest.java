package myau.render.ui;

import static org.junit.Assert.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import javax.imageio.ImageIO;
import org.junit.Test;

public class GlowSquidBackgroundTest {
    @Test public void packagedSheetContainsEveryFrameAndBothVariants() throws Exception {
        try (InputStream input = getClass().getResourceAsStream(GlowSquidBackground.ASSETS + "squids.png")) {
            assertNotNull(input);
            BufferedImage image = ImageIO.read(input);
            assertEquals(128, image.getWidth()); assertEquals(640, image.getHeight());
            for (int column = 0; column < 2; column++) for (int frame = 0; frame < 10; frame++) {
                int visible = 0, transparent = 0;
                for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
                    if ((image.getRGB(column * 64 + x, frame * 64 + y) >>> 24) == 0) transparent++;
                    else visible++;
                }
                assertTrue("Empty frame " + frame + " in variant " + column, visible > 100);
                assertTrue("Missing transparent sprite margin", transparent > 100);
            }
        }
    }

    @Test public void emptyViewportsAndUnusedCleanupNeedNoGraphicsContext() {
        GlowSquidBackground background = new GlowSquidBackground();
        assertFalse(background.render(0, 720)); assertFalse(background.render(1100, 0));
        assertFalse(background.render(-1, 720));
        background.close(); background.close();
    }
}
