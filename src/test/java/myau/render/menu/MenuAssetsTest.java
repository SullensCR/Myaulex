package myau.render.menu;

import java.util.Map;
import javax.imageio.ImageIO;
import myau.render.font.TextEngine;
import org.junit.Test;
import static org.junit.Assert.*;

public class MenuAssetsTest {
    @Test public void exactLocalFigmaExportsRetainTransparencyAndDesignScale() throws Exception {
        Map<String,int[]> assets=Map.of("cat",new int[]{362,600},"discord",new int[]{48,36},
                "close",new int[]{72,72},"logout-pointer",new int[]{62,35});
        for (var entry:assets.entrySet()) try(var input=getClass().getResourceAsStream("/assets/myau/menu/"+entry.getKey()+".png")) {
            assertNotNull(entry.getKey(),input);
            var image=ImageIO.read(input);
            assertEquals(entry.getValue()[0],image.getWidth()); assertEquals(entry.getValue()[1],image.getHeight());
            int visible=0,partial=0;
            for(int y=0;y<image.getHeight();y++) for(int x=0;x<image.getWidth();x++) {
                int alpha=image.getRGB(x,y)>>>24;
                if(alpha>0) visible++;
                if(alpha>0&&alpha<255) partial++;
            }
            assertTrue(entry.getKey(),visible>20&&partial>5);
        }
    }

    @Test public void bundledVarelaRoundRendersAtSmallSizesWithoutFakeVariationAxes() {
        try(TextEngine fonts=new TextEngine()) {
            assertTrue(fonts.axes("varela-round").isEmpty());
            for(float size:new float[]{9,13}) {
                var text=fonts.rasterize("Login with Discord",new TextEngine.Style("varela-round",size,Map.of()),2);
                assertTrue(text.advance()>60);
                assertTrue(fonts.missingGlyphs().isEmpty());
            }
        }
        assertNotNull(getClass().getResource("/assets/myau/renderer/font/VarelaRound-OFL.txt"));
    }
}
