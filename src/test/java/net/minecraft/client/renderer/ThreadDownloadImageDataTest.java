package net.minecraft.client.renderer;

import org.junit.Test;
import java.awt.image.BufferedImage;
import static org.junit.Assert.*;

public class ThreadDownloadImageDataTest {
    @Test public void cacheFilePublishesPixelsWithoutStartingDownload() throws Exception {
        java.nio.file.Path file=java.nio.file.Files.createTempFile("baked-head-", ".png");
        try {
            BufferedImage image=new BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB);
            image.setRGB(1,1,0xff123456);javax.imageio.ImageIO.write(image,"png",file.toFile());
            ThreadDownloadImageData texture=new ThreadDownloadImageData(file.toFile(),null,null,null) {
                @Override protected void loadTextureFromServer(){throw new AssertionError("unexpected network");}
            };
            texture.loadTexture(null);
            assertEquals(0xff123456,texture.argentum$getHeadPixels()[65]);
        } finally {java.nio.file.Files.deleteIfExists(file);}
    }
    @Test public void setBufferedImagePublishesHeadPixelsAndUnsupportedSentinel() {
        ThreadDownloadImageData texture = new ThreadDownloadImageData(null, null, new net.minecraft.util.ResourceLocation("test:skin"), null);
        assertNull(texture.argentum$getHeadPixels());
        BufferedImage image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(2, 3, 0x7f123456);
        texture.setBufferedImage(image);
        assertEquals(64*16, texture.argentum$getHeadPixels().length);
        assertEquals(0x7f123456, texture.argentum$getHeadPixels()[2+3*64]);
        texture.setBufferedImage(new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB));
        assertNotNull(texture.argentum$getHeadPixels());
        assertEquals(0, texture.argentum$getHeadPixels().length);
    }
}
