package myau.render.clickgui;

import javax.imageio.ImageIO;
import myau.config.EntityTargets;
import org.junit.Test;
import static org.junit.Assert.*;

public class EntityPickerTexturesTest {
    @Test public void everySelectableEntityHasAFaceInsideItsRealTexture() throws Exception {
        for(String type:EntityTargets.available()) {
            var face=EntityPickerTextures.face(type);assertNotNull(type,face);
            try(var stream=getClass().getResourceAsStream("/assets/minecraft/"+face.texture().getResourcePath())) {
                assertNotNull(type,stream);var image=ImageIO.read(stream);
                assertEquals(type,image.getWidth(),face.sheetWidth());assertEquals(type,image.getHeight(),face.sheetHeight());
                assertTrue(type,face.u0()>=0&&face.v0()>=0&&face.u1()<=1&&face.v1()<=1);
                assertTrue(type,face.width()>0&&face.height()>0);
            }
        }
    }
}
