package net.minecraft.client.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.LanguageManager;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import org.junit.Test;

public class GuiChatPatchTest {
    @Test
    public void repeatedMessagesKeepSeparateHandlesAndInteractiveStyles() throws Exception {
        Minecraft mc = fakeMinecraft();
        GuiNewChat chat = new GuiNewChat(mc);
        ChatComponentText source = new ChatComponentText("repeat");
        ClickEvent click = new ClickEvent(ClickEvent.Action.RUN_COMMAND, ".repeat");
        HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText("details"));
        source.getChatStyle().setChatClickEvent(click).setChatHoverEvent(hover);
        long first = chat.addChatMessage(source);
        long second = chat.addChatMessage(source.createCopy());
        chat.printChatMessageWithOptionalDeletion(source.createCopy(), 0);
        assertEquals(3, logicalLines(chat).size());
        assertTrue(first != second);
        assertEquals("repeat", chat.getChatMessage(first).getUnformattedText());
        assertEquals("repeat", chat.getChatMessage(second).getUnformattedText());
        assertEquals(click, chat.getChatMessage(second).getChatStyle().getChatClickEvent());
        assertEquals(hover, chat.getChatMessage(second).getChatStyle().getChatHoverEvent());
        chat.clearChatMessages();
        assertEquals(0, logicalLines(chat).size());
    }

    @Test
    public void wrappedRowsCanReferToOneLogicalMessageWithoutChangingVanillaId() {
        ChatComponentText first = new ChatComponentText("first row");
        ChatComponentText second = new ChatComponentText("second row");
        ChatLine firstRow = new ChatLine(42, first, 0, 9001L);
        ChatLine secondRow = new ChatLine(42, second, 0, 9001L);

        assertEquals(9001L, firstRow.getMessageId());
        assertEquals(firstRow.getMessageId(), secondRow.getMessageId());
        assertEquals(0, firstRow.getChatLineID());
        assertEquals(42, firstRow.getUpdatedCounter());
    }

    @Test
    public void recoloringOneCodePointRestoresInlineFormattingAndRepeatedUpdatesStayBounded() {
        ChatComponentText source = new ChatComponentText("\u00a7aA\ud83d\ude00BC");
        source.getChatStyle().setBold(true);
        int[] index = {0};

        ChatComponentText first = (ChatComponentText) GuiNewChat.colorCodePoint(source, 2, 0x123456, index);
        String once = first.getUnformattedText();
        assertEquals("\u00a7aA\ud83d\ude00B\u00a7r\u00a7aC", once);
        assertEquals(Integer.valueOf(0x123456), styledCodePoint(first, 2).getChatStyle().getRgbColor());

        index[0] = 0;
        ChatComponentText second = (ChatComponentText) GuiNewChat.colorCodePoint(first, 2, 0xabcdef, index);
        String twice = second.getUnformattedText();
        assertEquals(once, twice);
        assertEquals(Integer.valueOf(0xABCDEF), styledCodePoint(second, 2).getChatStyle().getRgbColor());
        assertEquals(once.length(), twice.length());

        index[0] = 0;
        ChatComponentText plain = (ChatComponentText) GuiNewChat.colorCodePoint(
                new ChatComponentText("ABC"), 1, 0x111111, index);
        int plainLength = plain.getUnformattedText().length();
        index[0] = 0;
        ChatComponentText recolored =
                (ChatComponentText) GuiNewChat.colorCodePoint(plain, 1, 0x222222, index);
        assertEquals("AB\u00a7rC", recolored.getUnformattedText());
        assertEquals(plainLength, recolored.getUnformattedText().length());
        assertEquals(Integer.valueOf(0x222222), styledCodePoint(recolored, 1).getChatStyle().getRgbColor());
    }

    @Test
    public void productionHistoryReplaceRefreshEvictAndWholeMessageLookup() throws Exception {
        Minecraft mc = fakeMinecraft();
        GuiNewChat chat = new GuiNewChat(mc);
        long first = chat.addChatMessage(new ChatComponentText("first message"));
        for (int i = 0; i < 30; i++) chat.addChatMessage(new ChatComponentText("history " + i));
        setField(GuiNewChat.class, chat, "scrollPos", 1);
        assertTrue(chat.replaceChatMessage(first, new ChatComponentText("replacement")));
        assertEquals("replacement", chat.getChatMessage(first).getUnformattedText());
        ChatLine replaced = logicalLines(chat)
                                    .stream()
                                    .filter(line -> line.getMessageId() == first)
                                    .findFirst()
                                    .orElseThrow();
        assertEquals(20, replaced.getUpdatedCounter());
        assertEquals(1, getIntField(GuiNewChat.class, chat, "scrollPos"));

        chat.printChatMessageWithOptionalDeletion(new ChatComponentText("optional"), 41);
        int logicalCount = logicalLines(chat).size();
        chat.refreshChat();
        assertEquals(logicalCount, logicalLines(chat).size());
        assertTrue(logicalLines(chat).stream().anyMatch(line -> line.getChatLineID() == 41));

        chat.clearChatMessages();
        long evicted = chat.addChatMessage(new ChatComponentText("old"));
        for (int i = 0; i < 1000; i++) chat.addChatMessage(new ChatComponentText("message " + i));
        assertNull(chat.getChatMessage(evicted));
        assertFalse(drawnLines(chat).stream().anyMatch(line -> line.getMessageId() == evicted));

        chat.clearChatMessages();
        String whole = " leading &#A1B2C3"
                + "formatted text ".repeat(10);
        chat.addChatMessage(new ChatComponentText(whole));
        mc.currentScreen = (GuiChat) allocate(GuiChat.class);
        assertTrue(drawnLines(chat).size() > 1);
        assertEquals(" leading "
                        + "formatted text ".repeat(10),
                chat.getPlainChatMessageAt(3, 36));
        mc.gameSettings.guiScale = 2;
        assertEquals(" leading "
                        + "formatted text ".repeat(10),
                chat.getPlainChatMessageAt(6, 72));
        mc.currentScreen = null;
        assertNull(chat.getPlainChatMessageAt(3, 27));
        chat.scroll(100000);
        assertTrue(getIntField(GuiNewChat.class, chat, "scrollPos")
                <= drawnLines(chat).size() - chat.getLineCount());
    }

    @Test
    public void wrappedRowsRetainInlineLegacyAndRgbFormatting() throws Exception {
        Minecraft mc = fakeMinecraft();
        GuiNewChat chat = new GuiNewChat(mc);
        long id = chat.addChatMessage(new ChatComponentText("\u00a7#123456\u00a7l"
                + "A".repeat(100)));
        List<ChatLine> rows = drawnLines(chat).stream().filter(line -> line.getMessageId() == id).toList();
        assertTrue(rows.size() > 1);
        for (ChatLine row : rows) {
            String formatted = row.getChatComponent().getFormattedText();
            assertTrue(formatted.contains("\u00a7l"));
            assertTrue(formatted.contains("\u00a7#123456"));
        }

        long newlineId = chat.addChatMessage(new ChatComponentText("\u00a7#ABCDEF\u00a7lA\nBC"));
        List<ChatLine> newlineRows =
                drawnLines(chat).stream().filter(line -> line.getMessageId() == newlineId).toList();
        assertEquals(2, newlineRows.size());
        for (ChatLine row : newlineRows) {
            String formatted = row.getChatComponent().getFormattedText();
            assertTrue(formatted.contains("\u00a7#ABCDEF"));
            assertTrue(formatted.contains("\u00a7l"));
        }

        ChatComponentText resetText = new ChatComponentText("\u00a7r"
                + "A".repeat(100));
        resetText.getChatStyle().setBold(true);
        long resetId = chat.addChatMessage(resetText);
        List<ChatLine> resetRows =
                drawnLines(chat).stream().filter(line -> line.getMessageId() == resetId).toList();
        assertTrue(resetRows.size() > 1);
        for (ChatLine row : resetRows) {
            String formatted = row.getChatComponent().getFormattedText();
            int glyph = formatted.indexOf('A');
            assertTrue(glyph >= 0);
            assertEquals("", FontRenderer.getFormatFromString(formatted.substring(0, glyph)));
        }
    }

    @Test
    public void productionColorApiUpdatesDifferentAndRepeatedIndicesWithoutGrowingText() throws Exception {
        Minecraft mc = fakeMinecraft();
        GuiNewChat chat = new GuiNewChat(mc);
        long id = chat.addChatMessage(new ChatComponentText("ABC"));
        assertTrue(chat.setChatCharacterColor(id, 0, 0xFF0000));
        assertTrue(chat.setChatCharacterColor(id, 2, 0x00FF00));
        assertTrue(chat.setChatCharacterColor(id, 1, 0x0000FF));
        IChatComponent colored = chat.getChatMessage(id);
        assertEquals("A\u00a7rBC", colored.getUnformattedText());
        assertEquals(Integer.valueOf(0xFF0000), styledCodePoint(colored, 0).getChatStyle().getRgbColor());
        assertEquals(Integer.valueOf(0x0000FF), styledCodePoint(colored, 1).getChatStyle().getRgbColor());
        assertEquals(Integer.valueOf(0x00FF00), styledCodePoint(colored, 2).getChatStyle().getRgbColor());
        int length = colored.getUnformattedText().length();

        assertTrue(chat.setChatCharacterColor(id, 0, 0xFFFF00));
        IChatComponent recolored = chat.getChatMessage(id);
        assertEquals("A\u00a7rBC", recolored.getUnformattedText());
        assertEquals(Integer.valueOf(0xFFFF00), styledCodePoint(recolored, 0).getChatStyle().getRgbColor());
        assertEquals(Integer.valueOf(0x0000FF), styledCodePoint(recolored, 1).getChatStyle().getRgbColor());
        assertEquals(Integer.valueOf(0x00FF00), styledCodePoint(recolored, 2).getChatStyle().getRgbColor());
        assertEquals(length, recolored.getUnformattedText().length());
        assertEquals(18, mc.fontRendererObj.getStringWidth(recolored.getFormattedText()));
        int componentCount = recolored.getSiblings().size();
        for (int i = 0; i < 100; i++) assertTrue(chat.setChatCharacterColor(id, 0, 0xFFFF00));
        IChatComponent repeatedlyRecolored = chat.getChatMessage(id);
        assertEquals(componentCount, repeatedlyRecolored.getSiblings().size());
        assertEquals("A\u00a7rBC", repeatedlyRecolored.getUnformattedText());

        long styledId = chat.addChatMessage(new ChatComponentText("X"));
        IChatComponent styled = chat.getChatMessage(styledId);
        ClickEvent click = new ClickEvent(ClickEvent.Action.RUN_COMMAND, ".example");
        HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText("details"));
        styled.getChatStyle().setBold(true).setItalic(true).setChatClickEvent(click).setChatHoverEvent(hover);
        assertTrue(chat.replaceChatMessage(styledId, styled));
        assertTrue(chat.setChatCharacterColor(styledId, 0, 0x010203));
        IChatComponent recoloredStyled = chat.getChatMessage(styledId);
        assertEquals("X", recoloredStyled.getUnformattedText());
        IChatComponent styledGlyph = styledCodePoint(recoloredStyled, 0);
        assertEquals(click, styledGlyph.getChatStyle().getChatClickEvent());
        assertEquals(hover, styledGlyph.getChatStyle().getChatHoverEvent());
        assertEquals(Integer.valueOf(0x010203), styledGlyph.getChatStyle().getRgbColor());

        long restoredId = chat.addChatMessage(new ChatComponentText("ABC"));
        IChatComponent originalStyle = chat.getChatMessage(restoredId);
        originalStyle.getChatStyle().setColor(EnumChatFormatting.GREEN).setBold(true);
        assertTrue(chat.replaceChatMessage(restoredId, originalStyle));
        assertTrue(chat.setChatCharacterColor(restoredId, 1, 0x123456));
        IChatComponent restored = chat.getChatMessage(restoredId);
        IChatComponent afterGlyph = styledCodePoint(restored, 2);
        assertEquals(EnumChatFormatting.GREEN, afterGlyph.getChatStyle().getColor());
        assertNull(afterGlyph.getChatStyle().getRgbColor());
        assertTrue(afterGlyph.getChatStyle().getBold());
        assertTrue(afterGlyph.getUnformattedTextForChat().startsWith("\u00a7r"));

        ChatComponentText styledName = new ChatComponentText("Player");
        ClickEvent nameClick = new ClickEvent(ClickEvent.Action.RUN_COMMAND, ".name");
        HoverEvent nameHover =
                new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText("player info"));
        styledName.getChatStyle().setBold(true).setChatClickEvent(nameClick).setChatHoverEvent(nameHover);
        IChatComponent translated = new ChatComponentTranslation("%s", styledName);
        long translatedId = chat.addChatMessage(translated);
        assertTrue(chat.setChatCharacterColor(translatedId, 3, 0x445566));
        IChatComponent translatedAfter = chat.getChatMessage(translatedId);
        assertEquals("Player", myau.chat.ChatFormatting.strip(translatedAfter.getUnformattedText()));
        IChatComponent nameLeaf = styledCodePoint(translatedAfter, 0);
        assertEquals(nameClick, nameLeaf.getChatStyle().getChatClickEvent());
        assertEquals(nameHover, nameLeaf.getChatStyle().getChatHoverEvent());
        assertTrue(nameLeaf.getChatStyle().getBold());
        assertEquals(
                Integer.valueOf(0x445566), styledCodePoint(translatedAfter, 3).getChatStyle().getRgbColor());
    }

    private static final class SmoothChat extends GuiNewChat {
        long now;
        myau.render.ui.UiMotion.Mode mode=myau.render.ui.UiMotion.Mode.FULL;
        SmoothChat(Minecraft mc) {super(mc);}
        @Override public boolean getChatOpen() {return true;}
        @Override public int getLineCount() {return 4;}
        @Override protected long scrollTime() {return now;}
        @Override protected myau.render.ui.UiMotion.Mode scrollMotion() {return mode;}
        float frame(long time) {now=time;return updateScroll();}
    }

    @Test public void chatScrollingAndMessageHitsUseThePresentedFractionalPosition() throws Exception {
        var chat=new SmoothChat(fakeMinecraft());
        for(int i=0;i<20;i++) chat.addChatMessage(new ChatComponentText("m"+i));
        chat.frame(0);chat.scroll(3);
        assertEquals(1.5f,chat.frame(60_000_000),.001f);
        long expected=drawnLines(chat).get(1).getMessageId();
        assertEquals(expected,chat.getChatMessageIdAt(3,27));
        chat.scroll(1);
        assertEquals("Input between frames still hits what was drawn",expected,chat.getChatMessageIdAt(3,27));
        chat.frame(180_000_000);assertEquals(drawnLines(chat).get(4).getMessageId(),chat.getChatMessageIdAt(3,27));
        chat.resetScroll();assertEquals(0,chat.frame(200_000_000),0);
    }

    @Test public void incomingMessagesAnchorTheViewportDuringSmoothScrolling() throws Exception {
        var chat=new SmoothChat(fakeMinecraft());
        for(int i=0;i<20;i++) chat.addChatMessage(new ChatComponentText("m"+i));
        chat.frame(0);chat.scroll(3);chat.frame(60_000_000);
        long before=chat.getChatMessageIdAt(3,27);
        chat.addChatMessage(new ChatComponentText("new"));
        assertEquals(before,chat.getChatMessageIdAt(3,27));
        assertEquals(4,chat.frame(180_000_000),.001f);
        chat.mode=myau.render.ui.UiMotion.Mode.OFF;chat.scroll(-2);assertEquals(2,chat.frame(180_000_000),0);
        chat.clearChatMessages();assertEquals(0,chat.frame(200_000_000),0);
    }

    private static Minecraft fakeMinecraft() throws Exception {
        Minecraft mc = (Minecraft) allocate(Minecraft.class);
        GameSettings settings = new GameSettings();
        settings.chatColours = true;
        settings.guiScale = 1;
        settings.chatWidth = 0.0F;
        mc.gameSettings = settings;
        mc.displayWidth = 640;
        mc.displayHeight = 480;
        mc.fontRendererObj = (FontRenderer) allocate(StubFontRenderer.class);
        mc.fontRendererObj.FONT_HEIGHT = 9;
        mc.ingameGUI = (GuiIngame) allocate(GuiIngame.class);
        setField(GuiIngame.class, mc.ingameGUI, "updateCounter", 20);
        setField(Minecraft.class, mc, "mcLanguageManager", allocate(StubLanguageManager.class));
        setField(Minecraft.class, null, "theMinecraft", mc);
        return mc;
    }

    private static Object allocate(Class<?> type) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field field = unsafeClass.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        return unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe, type);
    }

    private static void setField(Class<?> owner, Object instance, String name, Object value)
            throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    private static int getIntField(Class<?> owner, Object instance, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(instance);
    }

    private static List<ChatLine> logicalLines(GuiNewChat chat) throws Exception {
        return getLines(chat, "chatLines");
    }

    private static IChatComponent styledCodePoint(IChatComponent component, int target) {
        int visible = 0;
        for (IChatComponent part : component) {
            String text = part.getUnformattedTextForChat();
            for (int i = 0; i < text.length();) {
                int token = myau.chat.ChatFormatting.codeLength(text, i);
                if (token > 0) {
                    i += token;
                    continue;
                }
                int cp = text.codePointAt(i);
                if (visible == target)
                    return part;
                visible++;
                i += Character.charCount(cp);
            }
        }
        throw new AssertionError("No chat code point " + target);
    }

    private static List<ChatLine> drawnLines(GuiNewChat chat) throws Exception {
        return getLines(chat, "drawnChatLines");
    }

    @SuppressWarnings("unchecked")
    private static List<ChatLine> getLines(GuiNewChat chat, String fieldName) throws Exception {
        Field field = GuiNewChat.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return (List<ChatLine>) field.get(chat);
    }

    private static final class StubFontRenderer extends FontRenderer {
        private StubFontRenderer() {
            super(null, null, null, false);
        }

        @Override
        public int getStringWidth(String text) {
            int width = 0;
            for (int i = 0; i < text.length();) {
                int token = myau.chat.ChatFormatting.codeLength(text, i);
                if (token > 0)
                    i += token;
                else {
                    width += 6;
                    i += Character.charCount(text.codePointAt(i));
                }
            }
            return width;
        }

        @Override
        public String trimStringToWidth(String text, int width, boolean reverse) {
            if (reverse)
                throw new UnsupportedOperationException();
            int end = 0;
            int used = 0;
            while (end < text.length()) {
                int token = myau.chat.ChatFormatting.codeLength(text, end);
                if (token > 0) {
                    end += token;
                } else if (used + 6 <= width) {
                    int cp = text.codePointAt(end);
                    used += 6;
                    end += Character.charCount(cp);
                } else
                    break;
            }
            return text.substring(0, end);
        }
    }

    private static final class StubLanguageManager extends LanguageManager {
        private StubLanguageManager() {
            super(null, null);
        }

        @Override
        public boolean isCurrentLocaleUnicode() {
            return false;
        }
    }
}
