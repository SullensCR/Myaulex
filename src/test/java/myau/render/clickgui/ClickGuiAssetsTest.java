package myau.render.clickgui;

import java.util.HashSet;
import java.util.Set;
import javax.imageio.ImageIO;
import myau.module.ModuleCatalog;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClickGuiAssetsTest {
    @Test public void popupCheckUsesTheLocalFigmaVectorAtItsDesignSize() throws Exception {
        try (var input = getClass().getResourceAsStream("/assets/myau/clickgui/check.png")) {
            assertNotNull(input);
            var bitmap = ImageIO.read(input);
            assertTrue(bitmap.getWidth() >= 57 && bitmap.getHeight() >= 57);
            long visible = 0;
            for (int y = 0; y < bitmap.getHeight(); y++) for (int x = 0; x < bitmap.getWidth(); x++)
                if ((bitmap.getRGB(x, y) >>> 24) != 0) visible++;
            assertTrue(visible > 20);
        }
        assertNotNull(getClass().getResource("/assets/myau/clickgui/check.svg"));
    }

    @Test public void everyModuleAndCategoryHasAnAntialiasedLocalLucideIcon() throws Exception {
        Set<String> categories = new HashSet<>(), names = new HashSet<>();
        for (int i=0;i<5;i++) categories.add(ClickGuiScene.categoryIcon(i));
        assertEquals(5,categories.size());
        names.addAll(categories);
        ModuleCatalog.categories().keySet().forEach(name -> names.add(ClickGuiScene.moduleIcon(name)));
        for (String name : names) {
            String base="/assets/myau/clickgui/lucide/"+name;
            try (var input=getClass().getResourceAsStream(base+".png")) {
                assertNotNull(name,input);
                var image=ImageIO.read(input);
                assertEquals(96,image.getWidth()); assertEquals(96,image.getHeight());
                int partial=0,solid=0;
                for (int y=0;y<96;y++) for (int x=0;x<96;x++) {
                    int pixel=image.getRGB(x,y),alpha=pixel>>>24;
                    if (alpha>0 && alpha<255) partial++;
                    if (alpha==255) solid++;
                    if (alpha>0) assertEquals(name,0xffffff,pixel&0xffffff);
                }
                assertTrue(name,partial>20 && solid>20);
                assertEquals(0,image.getRGB(0,0)>>>24);
            }
            try(var svg=getClass().getResourceAsStream(base+".svg")) {
                assertNotNull(name,svg);
                String source=new String(svg.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(source.contains("stroke-linecap=\"round\""));
                assertTrue(source.contains("stroke-linejoin=\"round\""));
            }
        }
        assertNotNull(getClass().getResource("/assets/myau/clickgui/lucide/LICENSE.txt"));
    }
}
