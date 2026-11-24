package net.minecraft.client.gui;

import com.google.common.collect.Lists;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.MathHelper;
import myau.chat.ChatFormatting;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class GuiNewChat extends Gui
{
    private static final Logger logger = LogManager.getLogger();
    private final Minecraft mc;
    private final List<String> sentMessages = Lists.<String>newArrayList();
    private final List<ChatLine> chatLines = Lists.<ChatLine>newArrayList();
    private final List<ChatLine> drawnChatLines = Lists.<ChatLine>newArrayList();
    private int scrollPos;
    private final myau.render.ui.UiScroll smoothScroll=new myau.render.ui.UiScroll();
    private float visibleScroll;
    private boolean scrollPresented;
    protected long scrollTime() {return System.nanoTime();}
    protected myau.render.ui.UiMotion.Mode scrollMotion() {return myau.render.ui.UiMotion.clientPolicy();}
    private float maxScroll() {return Math.max(0,drawnChatLines.size()-getLineCount());}
    protected float updateScroll() {
        smoothScroll.seek(scrollPos,maxScroll(),scrollMotion(),scrollTime());
        visibleScroll=smoothScroll.value(maxScroll(),scrollMotion(),scrollTime());
        scrollPresented=true;return visibleScroll;
    }
    int rowAtChatY(float y) {
        return MathHelper.floor_float(y/mc.fontRendererObj.FONT_HEIGHT+(scrollPresented?visibleScroll:scrollPos));
    }
    private void anchorScroll(int rows) {
        scrollPos=Math.max(0,Math.min((int)maxScroll(),scrollPos+rows));
        smoothScroll.shift(rows,maxScroll(),scrollMotion(),scrollTime());
        visibleScroll=Math.max(0,Math.min(maxScroll(),visibleScroll+rows));
    }
    private boolean isScrolled;
    private long nextMessageId = 1L;
    private static final int MAX_MESSAGES = 1000;
    private static final int MAX_DRAWN_LINES = 10000;
    private static final int MAX_SENT_MESSAGES = 1000;

    public GuiNewChat(Minecraft mcIn)
    {
        this.mc = mcIn;
    }

    public void drawChat(int updateCounter)
    {
        if (this.mc.gameSettings.chatVisibility != EntityPlayer.EnumChatVisibility.HIDDEN)
        {
            int i = this.getLineCount();
            float scroll=this.updateScroll();
            int first=MathHelper.floor_float(scroll);
            float fraction=scroll-first;
            boolean flag = false;
            int j = 0;
            int k = this.drawnChatLines.size();
            float f = this.mc.gameSettings.chatOpacity * 0.9F + 0.1F;

            if (k > 0)
            {
                if (this.getChatOpen())
                {
                    flag = true;
                }

                float f1 = this.getChatScale();
                int l = MathHelper.ceiling_float_int((float)this.getChatWidth() / f1);
                GlStateManager.pushMatrix();
                GlStateManager.translate(2.0F, 20.0F, 0.0F);
                GlStateManager.scale(f1, f1, 1.0F);

                ScaledResolution resolution=new ScaledResolution(mc);
                double screenScale=resolution.getScaleFactor();
                int clipX=(int)Math.floor(2*screenScale);
                int clipY=(int)Math.floor(mc.displayHeight-(resolution.getScaledHeight()-28)*screenScale);
                org.lwjgl.opengl.GL11.glPushAttrib(org.lwjgl.opengl.GL11.GL_SCISSOR_BIT);
                org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
                org.lwjgl.opengl.GL11.glScissor(clipX,clipY,(int)Math.ceil((l+4)*f1*screenScale),(int)Math.ceil(i*9*f1*screenScale));
                try {
                for (int i1 = 0; i1 + first < this.drawnChatLines.size() && i1 < i+(fraction>0?1:0); ++i1)
                {
                    ChatLine chatline = (ChatLine)this.drawnChatLines.get(i1 + first);

                    if (chatline != null)
                    {
                        int j1 = updateCounter - chatline.getUpdatedCounter();

                        if (j1 < 200 || flag)
                        {
                            double d0 = (double)j1 / 200.0D;
                            d0 = 1.0D - d0;
                            d0 = d0 * 10.0D;
                            d0 = MathHelper.clamp_double(d0, 0.0D, 1.0D);
                            d0 = d0 * d0;
                            int l1 = (int)(255.0D * d0);

                            if (flag)
                            {
                                l1 = 255;
                            }

                            l1 = (int)((float)l1 * f);
                            ++j;

                            if (l1 > 3)
                            {
                                int i2 = 0;
                                float j2 = (-i1+fraction) * 9;
                                drawRect(i2, MathHelper.floor_float(j2 - 9), i2 + l + 4, MathHelper.floor_float(j2), l1 / 2 << 24);
                                String s = chatline.getChatComponent().getFormattedText();
                                GlStateManager.enableBlend();
                                this.mc.fontRendererObj.drawStringWithShadow(s, (float)i2, (float)(j2 - 8), 16777215 + (l1 << 24));
                                GlStateManager.disableAlpha();
                                GlStateManager.disableBlend();
                            }
                        }
                    }
                }

                } finally {org.lwjgl.opengl.GL11.glPopAttrib();}
                if (flag)
                {
                    int k2 = this.mc.fontRendererObj.FONT_HEIGHT;
                    GlStateManager.translate(-3.0F, 0.0F, 0.0F);
                    int l2 = k * k2 + k;
                    int visible=Math.min(i,k);
                    int i3 = visible * k2 + visible;
                    int j3 = (int)(scroll * i3 / k);
                    int k1 = i3 * i3 / l2;

                    if (l2 != i3)
                    {
                        int k3 = j3 > 0 ? 170 : 96;
                        int l3 = this.isScrolled ? 13382451 : 3355562;
                        drawRect(0, -j3, 2, -j3 - k1, l3 + (k3 << 24));
                        drawRect(2, -j3, 1, -j3 - k1, 13421772 + (k3 << 24));
                    }
                }

                GlStateManager.popMatrix();
            }
        }
    }

    /**
     * Clears the chat.
     */
    public void clearChatMessages()
    {
        this.drawnChatLines.clear();
        this.chatLines.clear();
        this.sentMessages.clear();
        this.resetScroll();
    }

    public void printChatMessage(IChatComponent chatComponent)
    {
        this.printChatMessageWithOptionalDeletion(chatComponent, 0);
    }

    public long addChatMessage(IChatComponent component)
    {
        long id = this.nextMessageId++;
        return this.addIncomingMessage(component, 0, id);
    }

    public boolean replaceChatMessage(long id, IChatComponent component)
    {
        return this.replaceChatMessage(id, component, false);
    }

    public boolean replaceChatMessage(long id, IChatComponent component, boolean refreshAge)
    {
        for (int i = 0; i < this.chatLines.size(); i++)
        {
            ChatLine line = this.chatLines.get(i);
            if (line.getMessageId() == id)
            {
                int updatedCounter = refreshAge ? this.mc.ingameGUI.getUpdateCounter() : line.getUpdatedCounter();
                this.chatLines.set(i, new ChatLine(updatedCounter, component, line.getChatLineID(), id));
                this.replaceDrawnRows(id, updatedCounter, line.getChatLineID(), component);
                return true;
            }
        }
        return false;
    }

    public IChatComponent getChatMessage(long id)
    {
        for (ChatLine line : this.chatLines)
        {
            if (line.getMessageId() == id)
            {
                return line.getChatComponent().createCopy();
            }
        }
        return null;
    }

    public boolean setChatCharacterColor(long id, int codePointIndex, int rgb)
    {
        IChatComponent source = this.getChatMessage(id);
        if (source == null || codePointIndex < 0)
        {
            return false;
        }
        int[] index = new int[] {0};
        IChatComponent colored = colorCodePoint(source, codePointIndex, rgb, index);
        if (index[0] <= codePointIndex)
        {
            return false;
        }
        return this.replaceChatMessage(id, colored);
    }

    static IChatComponent colorCodePoint(IChatComponent source, int target, int rgb, int[] index)
    {
        ChatComponentText result = new ChatComponentText("");
        boolean[] changed = {false};
        for (IChatComponent part : source)
        {
            String text = ChatFormatting.normalize(part.getUnformattedTextForChat());
            if (text.isEmpty()) continue;
            ChatStyle style = part.getChatStyle().createDeepCopy();
            int selectedStart = -1;
            int selectedEnd = -1;
            for (int i = 0; i < text.length();)
            {
                int token = ChatFormatting.codeLength(text, i);
                if (token > 0)
                {
                    i += token;
                    continue;
                }
                int cp = text.codePointAt(i);
                if (index[0] == target)
                {
                    selectedStart = i;
                    selectedEnd = i + Character.charCount(cp);
                    changed[0] = true;
                }
                index[0]++;
                i += Character.charCount(cp);
            }

            if (selectedStart < 0)
            {
                result.appendSibling(new ChatComponentText(text).setChatStyle(style));
                continue;
            }

            String before = text.substring(0, selectedStart);
            String after = text.substring(selectedEnd);
            if (!before.isEmpty()) result.appendSibling(new ChatComponentText(before).setChatStyle(style.createDeepCopy()));

            String active = FontRenderer.getFormatFromString(style.getFormattingCode() + before);
            ChatStyle coloredStyle = style.createDeepCopy().setRgbColor(rgb);
            coloredStyle.setBold(hasActiveFormat(active, 'l'));
            coloredStyle.setItalic(hasActiveFormat(active, 'o'));
            coloredStyle.setUnderlined(hasActiveFormat(active, 'n'));
            coloredStyle.setStrikethrough(hasActiveFormat(active, 'm'));
            coloredStyle.setObfuscated(hasActiveFormat(active, 'k'));
            String glyph = text.substring(selectedStart, selectedEnd);
            result.appendSibling(new ChatComponentText(glyph).setChatStyle(coloredStyle));
            if (!after.isEmpty())
            {
                result.appendSibling(new ChatComponentText("\u00a7r" + (active.isEmpty() ? "" : active) + after)
                    .setChatStyle(style.createDeepCopy()));
            }
        }
        return changed[0] ? result : null;
    }

    private static boolean hasActiveFormat(String formatting, char wanted)
    {
        boolean active = false;
        for (int i = 0; i < formatting.length();)
        {
            int length = ChatFormatting.codeLength(formatting, i);
            if (length == 0)
            {
                i++;
                continue;
            }
            char code = Character.toLowerCase(formatting.charAt(i + 1));
            if (length == 2 && code == wanted) active = true;
            else if (length == 2 && code == 'r' || length == 2 && "0123456789abcdef".indexOf(code) >= 0 || length == 8 || length == 14)
                active = false;
            i += length;
        }
        return active;
    }

    public long getChatMessageIdAt(int mouseX, int mouseY)
    {
        IChatComponent hit = this.getChatComponent(mouseX, mouseY);
        if (hit == null)
        {
            return -1L;
        }
        ScaledResolution scaled = new ScaledResolution(this.mc);
        int scale = scaled.getScaleFactor();
        int row = rowAtChatY(MathHelper.floor_float((float)(mouseY / scale - 27) / this.getChatScale()));
        return row >= 0 && row < this.drawnChatLines.size() ? this.drawnChatLines.get(row).getMessageId() : -1L;
    }

    public String getPlainChatMessageAt(int mouseX, int mouseY)
    {
        long id = this.getChatMessageIdAt(mouseX, mouseY);
        IChatComponent message = id < 0L ? null : this.getChatMessage(id);
        return message == null ? null : ChatFormatting.strip(ChatFormatting.normalize(message.getUnformattedText()));
    }

    /**
     * prints the ChatComponent to Chat. If the ID is not 0, deletes an existing Chat Line of that ID from the GUI
     */
    public void printChatMessageWithOptionalDeletion(IChatComponent chatComponent, int chatLineId)
    {
        this.addIncomingMessage(chatComponent, chatLineId, this.nextMessageId++);
    }

    private long addIncomingMessage(IChatComponent component, int chatLineId, long messageId)
    {
        this.setChatLine(component, chatLineId, this.mc.ingameGUI.getUpdateCounter(), false, messageId);
        logger.info("[CHAT] " + component.getUnformattedText());
        return messageId;
    }

    private void setChatLine(IChatComponent chatComponent, int chatLineId, int updateCounter, boolean displayOnly)
    {
        this.setChatLine(chatComponent, chatLineId, updateCounter, displayOnly, 0L);
    }

    private void setChatLine(IChatComponent chatComponent, int chatLineId, int updateCounter, boolean displayOnly, long messageId)
    {
        if (chatLineId != 0 && !displayOnly)
        {
            this.deleteChatLine(chatLineId);
        }

        int i = MathHelper.floor_float((float)this.getChatWidth() / this.getChatScale());
        List<IChatComponent> list = GuiUtilRenderComponents.splitText(chatComponent, i, this.mc.fontRendererObj, false, false);
        boolean flag = this.getChatOpen();

        for (IChatComponent ichatcomponent : list)
        {
            boolean anchored=flag&&(this.scrollPos>0||this.visibleScroll>0);
            this.drawnChatLines.add(0, new ChatLine(updateCounter, ichatcomponent, chatLineId, messageId));
            if(anchored) {this.isScrolled=true;this.anchorScroll(1);}
        }

        while (this.drawnChatLines.size() > MAX_DRAWN_LINES)
        {
            this.drawnChatLines.remove(this.drawnChatLines.size() - 1);
        }

        if (!displayOnly)
        {
            this.chatLines.add(0, new ChatLine(updateCounter, chatComponent, chatLineId, messageId));

            while (this.chatLines.size() > MAX_MESSAGES)
            {
                ChatLine removed = this.chatLines.remove(this.chatLines.size() - 1);
                Iterator<ChatLine> rows = this.drawnChatLines.iterator();
                while (rows.hasNext())
                {
                    if (rows.next().getMessageId() == removed.getMessageId()) rows.remove();
                }
            }
        }
    }

    public void refreshChat()
    {
        this.drawnChatLines.clear();
        this.resetScroll();

        for (int i = this.chatLines.size() - 1; i >= 0; --i)
        {
            ChatLine chatline = (ChatLine)this.chatLines.get(i);
            this.setChatLine(chatline.getChatComponent(), chatline.getChatLineID(), chatline.getUpdatedCounter(), true, chatline.getMessageId());
        }
    }

    private void replaceDrawnRows(long id, int updateCounter, int chatLineId, IChatComponent component)
    {
        int first = -1;
        int removed = 0;
        for (int i = 0; i < this.drawnChatLines.size();)
        {
            if (this.drawnChatLines.get(i).getMessageId() == id)
            {
                if (first < 0) first = i;
                this.drawnChatLines.remove(i);
                removed++;
            }
            else
            {
                i++;
            }
        }
        if (first < 0) return;

        int width = MathHelper.floor_float((float)this.getChatWidth() / this.getChatScale());
        List<IChatComponent> wrapped = GuiUtilRenderComponents.splitText(component, width, this.mc.fontRendererObj, false, false);
        List<ChatLine> rows = Lists.newArrayList();
        for (IChatComponent row : wrapped)
        {
            rows.add(0, new ChatLine(updateCounter, row, chatLineId, id));
        }
        this.drawnChatLines.addAll(Math.min(first, this.drawnChatLines.size()), rows);
        if (first < this.scrollPos) this.anchorScroll(rows.size() - removed);
        while (this.drawnChatLines.size() > MAX_DRAWN_LINES)
        {
            this.drawnChatLines.remove(this.drawnChatLines.size() - 1);
        }
        this.scroll(0);
    }

    public List<String> getSentMessages()
    {
        return this.sentMessages;
    }

    /**
     * Adds this string to the list of sent messages, for recall using the up/down arrow keys
     *  
     * @param message The message to add in the sendMessage List
     */
    public void addToSentMessages(String message)
    {
        if (this.sentMessages.isEmpty() || !((String)this.sentMessages.get(this.sentMessages.size() - 1)).equals(message))
        {
            this.sentMessages.add(message);
            while (this.sentMessages.size() > MAX_SENT_MESSAGES)
            {
                this.sentMessages.remove(0);
            }
        }
    }

    /**
     * Resets the chat scroll (executed when the GUI is closed, among others)
     */
    public void resetScroll()
    {
        this.scrollPos = 0;
        this.visibleScroll=0;this.smoothScroll.snap(0,0);this.scrollPresented=false;
        this.isScrolled = false;
    }

    /**
     * Scrolls the chat by the given number of lines.
     *  
     * @param amount The amount to scroll
     */
    public void scroll(int amount)
    {
        this.scrollPos += amount;
        int i = this.drawnChatLines.size();

        if (this.scrollPos > i - this.getLineCount())
        {
            this.scrollPos = i - this.getLineCount();
        }

        if (this.scrollPos <= 0)
        {
            this.scrollPos = 0;
            this.isScrolled = false;
        }
        this.smoothScroll.seek(scrollPos,maxScroll(),scrollMotion(),scrollTime());
    }

    /**
     * Gets the chat component under the mouse
     *  
     * @param mouseX The x position of the mouse
     * @param mouseY The y position of the mouse
     */
    public IChatComponent getChatComponent(int mouseX, int mouseY)
    {
        if (!this.getChatOpen())
        {
            return null;
        }
        else
        {
            ScaledResolution scaledresolution = new ScaledResolution(this.mc);
            int i = scaledresolution.getScaleFactor();
            float f = this.getChatScale();
            int j = mouseX / i - 3;
            int k = mouseY / i - 27;
            j = MathHelper.floor_float((float)j / f);
            k = MathHelper.floor_float((float)k / f);

            if (j >= 0 && k >= 0)
            {
                int l = Math.min(this.getLineCount(), this.drawnChatLines.size());

                if (j <= MathHelper.floor_float((float)this.getChatWidth() / this.getChatScale()) && k < this.mc.fontRendererObj.FONT_HEIGHT * l)
                {
                    int i1 = this.rowAtChatY(k);

                    if (i1 >= 0 && i1 < this.drawnChatLines.size())
                    {
                        ChatLine chatline = (ChatLine)this.drawnChatLines.get(i1);
                        int j1 = 0;

                        for (IChatComponent ichatcomponent : chatline.getChatComponent())
                        {
                            if (ichatcomponent instanceof ChatComponentText)
                            {
                                j1 += this.mc.fontRendererObj.getStringWidth(GuiUtilRenderComponents.func_178909_a(((ChatComponentText)ichatcomponent).getChatComponentText_TextValue(), false));

                                if (j1 > j)
                                {
                                    return ichatcomponent;
                                }
                            }
                        }
                    }

                    return null;
                }
                else
                {
                    return null;
                }
            }
            else
            {
                return null;
            }
        }
    }

    /**
     * Returns true if the chat GUI is open
     */
    public boolean getChatOpen()
    {
        return this.mc.currentScreen instanceof GuiChat;
    }

    /**
     * finds and deletes a Chat line by ID
     *  
     * @param id The ChatLine's id to delete
     */
    public void deleteChatLine(int id)
    {
        Iterator<ChatLine> iterator = this.drawnChatLines.iterator();

        while (iterator.hasNext())
        {
            ChatLine chatline = (ChatLine)iterator.next();

            if (chatline.getChatLineID() == id)
            {
                iterator.remove();
            }
        }

        iterator = this.chatLines.iterator();

        while (iterator.hasNext())
        {
            ChatLine chatline1 = (ChatLine)iterator.next();

            if (chatline1.getChatLineID() == id)
            {
                iterator.remove();
                break;
            }
        }
    }

    public int getChatWidth()
    {
        return calculateChatboxWidth(this.mc.gameSettings.chatWidth);
    }

    public int getChatHeight()
    {
        return calculateChatboxHeight(this.getChatOpen() ? this.mc.gameSettings.chatHeightFocused : this.mc.gameSettings.chatHeightUnfocused);
    }

    /**
     * Returns the chatscale from mc.gameSettings.chatScale
     */
    public float getChatScale()
    {
        return this.mc.gameSettings.chatScale;
    }

    public static int calculateChatboxWidth(float scale)
    {
        int i = 320;
        int j = 40;
        return MathHelper.floor_float(scale * (float)(i - j) + (float)j);
    }

    public static int calculateChatboxHeight(float scale)
    {
        int i = 180;
        int j = 20;
        return MathHelper.floor_float(scale * (float)(i - j) + (float)j);
    }

    public int getLineCount()
    {
        return this.getChatHeight() / 9;
    }
}
