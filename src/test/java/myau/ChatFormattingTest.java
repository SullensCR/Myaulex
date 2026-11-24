package myau;

import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import myau.chat.ChatFormatting;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import org.junit.Test;

public class ChatFormattingTest {
    @Test
    public void recognizesAndStripsValidLegacyAndHexCodesOnly() {
        String text = "a\u00a7cB\u00a7#12aBcD!\u00a7x\u00a71\u00a7A\u00a72\u00a73\u00a74\u00a75z";
        assertEquals(2, ChatFormatting.codeLength(text, 1));
        assertEquals(8, ChatFormatting.codeLength(text, 4));
        assertEquals(0x12ABCD, ChatFormatting.rgb(text, 4));
        assertEquals(14, ChatFormatting.codeLength(text, 13));
        assertEquals(0x1A2345, ChatFormatting.rgb(text, 13));
        assertEquals("aB!z", ChatFormatting.strip(text));
        assertEquals("x\u00a7#bad12q", ChatFormatting.strip("x\u00a7#bad12q"));
    }

    @Test
    public void normalizesAmpersandHexAndFormatsCanonicalRgb() {
        assertEquals("A\u00a7#12abCDZ", ChatFormatting.normalize("A&#12abCDZ"));
        assertEquals("#12abCD", ChatFormatting.normalize("#12abCD"));
        assertEquals("\u00a7#21ABCD", ChatFormatting.colorCode(0x121ABCD));
    }

    @Test
    public void chatStyleRgbOverridesInheritsCopiesAndRoundTripsJson() {
        ChatStyle parent = new ChatStyle().setColor(EnumChatFormatting.RED);
        ChatStyle child = new ChatStyle().setParentStyle(parent).setRgbColor(0x12ABCD);
        assertNull(child.getColor());
        assertEquals(Integer.valueOf(0x12ABCD), child.getRgbColor());
        assertEquals(Integer.valueOf(0x12ABCD), child.createShallowCopy().getRgbColor());
        assertEquals(Integer.valueOf(0x12ABCD), child.createDeepCopy().getRgbColor());
        child.setRgbColor(null);
        assertEquals(EnumChatFormatting.RED, child.getColor());

        Gson gson =
                new GsonBuilder().registerTypeAdapter(ChatStyle.class, new ChatStyle.Serializer()).create();
        String json = gson.toJson(new ChatStyle().setRgbColor(0x12ABCD), ChatStyle.class);
        assertTrue(json.contains("#12ABCD"));
        ChatStyle restored = gson.fromJson(json, ChatStyle.class);
        assertEquals(Integer.valueOf(0x12ABCD), restored.getRgbColor());
        assertEquals(new ChatStyle().setRgbColor(0x12ABCD).hashCode(), restored.hashCode());
    }

    @Test
    public void fontMetricsTreatHexCodesAsAtomicFormattingTokens() throws Exception {
        MetricsFont font = metricsFont();
        String hex = "\u00a7#123456";
        assertEquals(2, font.getStringWidth("A" + hex + "B"));
        assertEquals(3, font.getStringWidth("\u00a7lA" + hex + "B"));
        assertEquals(3, font.getStringWidth("\u00a7lA\u00a7cB"));
        assertEquals(3, font.getStringWidth("\u00a7lA\u00a7rB"));
        assertEquals("\u00a7lA", font.trimStringToWidth("\u00a7lA" + hex + "B", 2));
        assertEquals("\u00a7lA" + hex + "B", font.trimStringToWidth("\u00a7lA" + hex + "B", 3));
        assertEquals("BC", font.trimStringToWidth("A" + hex + "BC", 2, true));
        assertEquals("A" + hex + "BC", font.trimStringToWidth("A" + hex + "BC", 3, true));
        assertEquals(12, font.getStringWidth("\u00a7#bad12q"));
        assertEquals("\u00a7#bad12", font.trimStringToWidth("\u00a7#bad12q", 11));
        assertEquals("\u00a7#bad12q", font.trimStringToWidth("\u00a7#bad12q", 12));
    }

    @Test
    public void fontWrapCarriesRgbAndLegacyFormattingState() throws Exception {
        MetricsFont font = metricsFont();
        assertEquals(Arrays.asList("\u00a7lA", "\u00a7lB\u00a7r", "CD"),
                font.listFormattedStringToWidth("\u00a7lAB\u00a7rCD", 2));
        assertEquals(Arrays.asList("\u00a7#123456A", "\u00a7#123456B"),
                font.listFormattedStringToWidth("\u00a7#123456AB", 1));
        assertEquals(
                Arrays.asList("\u00a7#bad12", "q"), font.listFormattedStringToWidth("\u00a7#bad12q", 11));
    }

    private static MetricsFont metricsFont() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field field = unsafeClass.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        Method allocate = unsafeClass.getMethod("allocateInstance", Class.class);
        MetricsFont font = (MetricsFont) allocate.invoke(unsafe, MetricsFont.class);
        Field glyphWidth = FontRenderer.class.getDeclaredField("glyphWidth");
        glyphWidth.setAccessible(true);
        byte[] glyphs = new byte[65536];
        glyphs['\u00a7'] = 0x2A;
        glyphWidth.set(font, glyphs);
        return font;
    }

    private static final class MetricsFont extends FontRenderer {
        private MetricsFont() {
            super(null, null, null, false);
        }

        @Override
        public int getCharWidth(char character) {
            if (character == '\u00a7')
                return -1;
            return character == ' ' ? 4 : 1;
        }
    }
}
