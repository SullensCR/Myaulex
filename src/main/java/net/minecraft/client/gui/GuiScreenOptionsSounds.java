package net.minecraft.client.gui;

import java.io.IOException;
import myau.platform.Keyboard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.audio.SoundCategory;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;

public class GuiScreenOptionsSounds extends GuiScreen
{
    private final GuiScreen field_146505_f;

    /** Reference to the GameSettings object. */
    private final GameSettings game_settings_4;
    protected String field_146507_a = "Options";
    private String field_146508_h;
    private int focusedButton = -1;

    public GuiScreenOptionsSounds(GuiScreen p_i45025_1_, GameSettings p_i45025_2_)
    {
        this.field_146505_f = p_i45025_1_;
        this.game_settings_4 = p_i45025_2_;
    }

    /**
     * Adds the buttons (and other controls) to the screen in question. Called when the GUI is displayed and when the
     * window resizes, the buttonList is cleared beforehand.
     */
    public void initGui()
    {
        int i = 0;
        this.field_146507_a = I18n.format("options.sounds.title", new Object[0]);
        this.field_146508_h = I18n.format("options.off", new Object[0]);
        this.buttonList.add(new GuiScreenOptionsSounds.Button(SoundCategory.MASTER.getCategoryId(), this.width / 2 - 155 + i % 2 * 160, this.height / 6 - 12 + 24 * (i >> 1), SoundCategory.MASTER, true));
        i = i + 2;

        for (SoundCategory soundcategory : SoundCategory.values())
        {
            if (soundcategory != SoundCategory.MASTER)
            {
                this.buttonList.add(new GuiScreenOptionsSounds.Button(soundcategory.getCategoryId(), this.width / 2 - 155 + i % 2 * 160, this.height / 6 - 12 + 24 * (i >> 1), soundcategory, false));
                ++i;
            }
        }

        if (myau.Myau.ready())
        {
            this.buttonList.add(new GuiSlider(new GuiPageButtonList.GuiResponder() {
                public void func_175321_a(int id, boolean value) {}
                public void func_175319_a(int id, String value) {}
                public void onTick(int id, float value) {
                    myau.Myau.settings().uiSoundVolume.setValue(Math.round(value));
                }
            }, 201, this.width / 2 - 155 + i % 2 * 160, this.height / 6 - 12 + 24 * (i >> 1),
                    "Client Effects", 0, 100, myau.Myau.settings().uiSoundVolume.getValue(),
                    (id, name, value) -> name + ": " + (value == 0 ? this.field_146508_h : Math.round(value) + "%")));
        }

        this.buttonList.add(new GuiButton(200, this.width / 2 - 100, this.height / 6 + 168, I18n.format("gui.done", new Object[0])));
    }

    /**
     * Called by the controls from the buttonList when activated. (Mouse pressed for buttons)
     */
    protected void actionPerformed(GuiButton button) throws IOException
    {
        if (button.enabled)
        {
            if (button.id == 200)
            {
                this.mc.gameSettings.saveOptions();
                this.mc.displayGuiScreen(this.field_146505_f);
            }
        }
    }

    /**
     * Draws the screen and all the components in it. Args : mouseX, mouseY, renderPartialTicks
     */
    public void drawScreen(int mouseX, int mouseY, float partialTicks)
    {
        this.drawDefaultBackground();
        this.drawCenteredString(this.fontRendererObj, this.field_146507_a, this.width / 2, 15, 16777215);
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (this.focusedButton >= 0 && this.focusedButton < this.buttonList.size())
        {
            GuiButton button = this.buttonList.get(this.focusedButton);
            int x = button.xPosition - 2, y = button.yPosition - 2;
            int right = button.xPosition + button.width + 2, bottom = button.yPosition + button.height + 2;
            drawRect(x, y, right, y + 1, 0xffffffff);
            drawRect(x, bottom - 1, right, bottom, 0xffffffff);
            drawRect(x, y, x + 1, bottom, 0xffffffff);
            drawRect(right - 1, y, right, bottom, 0xffffffff);
        }
    }

    protected void keyTyped(char typedChar, int keyCode) throws IOException
    {
        if (keyCode == Keyboard.KEY_TAB && !this.buttonList.isEmpty())
        {
            boolean backwards = isShiftKeyDown();
            int direction = backwards ? -1 : 1;
            int index = this.focusedButton < 0 ? (backwards ? 0 : -1) : this.focusedButton;
            for (int i = 0; i < this.buttonList.size(); i++)
            {
                index = Math.floorMod(index + direction, this.buttonList.size());
                GuiButton button = this.buttonList.get(index);
                if (button.enabled && button.visible) { this.focusedButton = index; break; }
            }
            return;
        }
        if (this.focusedButton >= 0 && this.focusedButton < this.buttonList.size())
        {
            GuiButton button = this.buttonList.get(this.focusedButton);
            if (button.enabled && button.visible)
            {
                if (keyCode == Keyboard.KEY_LEFT || keyCode == Keyboard.KEY_RIGHT
                        || keyCode == Keyboard.KEY_HOME || keyCode == Keyboard.KEY_END)
                {
                    if (button instanceof GuiSlider slider)
                    {
                        float value = slider.func_175220_c() + (keyCode == Keyboard.KEY_LEFT ? -1 : 1);
                        if (keyCode == Keyboard.KEY_HOME) value = 0;
                        if (keyCode == Keyboard.KEY_END) value = 100;
                        slider.func_175218_a(MathHelper.clamp_float(value, 0, 100), true);
                    }
                    else if (button instanceof Button slider)
                    {
                        float value = this.game_settings_4.getSoundLevel(slider.field_146153_r)
                                + (keyCode == Keyboard.KEY_LEFT ? -0.05F : 0.05F);
                        if (keyCode == Keyboard.KEY_HOME) value = 0;
                        if (keyCode == Keyboard.KEY_END) value = 1;
                        slider.field_146156_o = MathHelper.clamp_float(value, 0, 1);
                        this.game_settings_4.setSoundLevel(slider.field_146153_r, slider.field_146156_o);
                        this.game_settings_4.saveOptions();
                        slider.displayString = slider.field_146152_s + ": " + this.getSoundVolume(slider.field_146153_r);
                    }
                    return;
                }
                if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_SPACE)
                {
                    this.actionPerformed(button);
                    return;
                }
            }
        }
        super.keyTyped(typedChar, keyCode);
    }

    protected String getSoundVolume(SoundCategory p_146504_1_)
    {
        float f = this.game_settings_4.getSoundLevel(p_146504_1_);
        return f == 0.0F ? this.field_146508_h : (int)(f * 100.0F) + "%";
    }

    class Button extends GuiButton
    {
        private final SoundCategory field_146153_r;
        private final String field_146152_s;
        public float field_146156_o = 1.0F;
        public boolean field_146155_p;

        public Button(int p_i45024_2_, int p_i45024_3_, int p_i45024_4_, SoundCategory p_i45024_5_, boolean p_i45024_6_)
        {
            super(p_i45024_2_, p_i45024_3_, p_i45024_4_, p_i45024_6_ ? 310 : 150, 20, "");
            this.field_146153_r = p_i45024_5_;
            this.field_146152_s = I18n.format("soundCategory." + p_i45024_5_.getCategoryName(), new Object[0]);
            this.displayString = this.field_146152_s + ": " + GuiScreenOptionsSounds.this.getSoundVolume(p_i45024_5_);
            this.field_146156_o = GuiScreenOptionsSounds.this.game_settings_4.getSoundLevel(p_i45024_5_);
        }

        protected int getHoverState(boolean mouseOver)
        {
            return 0;
        }

        protected void mouseDragged(Minecraft mc, int mouseX, int mouseY)
        {
            if (this.visible)
            {
                if (this.field_146155_p)
                {
                    this.field_146156_o = (float)(mouseX - (this.xPosition + 4)) / (float)(this.width - 8);
                    this.field_146156_o = MathHelper.clamp_float(this.field_146156_o, 0.0F, 1.0F);
                    mc.gameSettings.setSoundLevel(this.field_146153_r, this.field_146156_o);
                    mc.gameSettings.saveOptions();
                    this.displayString = this.field_146152_s + ": " + GuiScreenOptionsSounds.this.getSoundVolume(this.field_146153_r);
                }

                GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                this.drawTexturedModalRect(this.xPosition + (int)(this.field_146156_o * (float)(this.width - 8)), this.yPosition, 0, 66, 4, 20);
                this.drawTexturedModalRect(this.xPosition + (int)(this.field_146156_o * (float)(this.width - 8)) + 4, this.yPosition, 196, 66, 4, 20);
            }
        }

        public boolean mousePressed(Minecraft mc, int mouseX, int mouseY)
        {
            if (super.mousePressed(mc, mouseX, mouseY))
            {
                this.field_146156_o = (float)(mouseX - (this.xPosition + 4)) / (float)(this.width - 8);
                this.field_146156_o = MathHelper.clamp_float(this.field_146156_o, 0.0F, 1.0F);
                mc.gameSettings.setSoundLevel(this.field_146153_r, this.field_146156_o);
                mc.gameSettings.saveOptions();
                this.displayString = this.field_146152_s + ": " + GuiScreenOptionsSounds.this.getSoundVolume(this.field_146153_r);
                this.field_146155_p = true;
                return true;
            }
            else
            {
                return false;
            }
        }

        public void playPressSound(SoundHandler soundHandlerIn)
        {
        }

        public void mouseReleased(int mouseX, int mouseY)
        {
            if (this.field_146155_p)
            {
                if (this.field_146153_r == SoundCategory.MASTER)
                {
                    float f = 1.0F;
                }
                else
                {
                    GuiScreenOptionsSounds.this.game_settings_4.getSoundLevel(this.field_146153_r);
                }

                GuiScreenOptionsSounds.this.mc.getSoundHandler().playSound(PositionedSoundRecord.create(new ResourceLocation("gui.button.press"), 1.0F));
            }

            this.field_146155_p = false;
        }
    }
}
