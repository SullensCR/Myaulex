package myau.render.item;

import myau.Myau;
import myau.config.ClientSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

/**
 * Cosmetic item-model and swing presentation resolved from Client settings. Every
 * value changes rendered progress only: attack cadence, network events and the
 * vanilla entity swing timers keep their gameplay meaning.
 */
public final class ItemModelView {
    private ItemModelView() {}

    public static String useAnimation() {
        ClientSettings settings = settings();
        return settings == null ? ClientSettings.ITEM_USE_ANIMATION_MODES[0] : settings.itemUseAnimation.getModeString();
    }

    public static String swingAnimation() {
        ClientSettings settings = settings();
        return settings == null ? ClientSettings.SWING_ANIMATION_MODES[0] : settings.swingAnimation.getModeString();
    }

    public static float swingSpeed() {
        ClientSettings settings = settings();
        return speed(settings == null ? 100 : settings.swingSpeed.getValue());
    }

    public static String eatAnimation() {
        ClientSettings settings = settings();
        return settings == null ? ClientSettings.EAT_ANIMATION_MODES[0] : settings.eatAnimation.getModeString();
    }

    public static float scale() {
        ClientSettings settings = settings();
        return (settings == null ? 100 : settings.modelScale.getValue()) / 100.0F;
    }

    public static int rotationX() {
        ClientSettings settings = settings();
        return settings == null ? 0 : settings.modelRotationX.getValue();
    }

    public static int rotationY() {
        ClientSettings settings = settings();
        return settings == null ? 0 : settings.modelRotationY.getValue();
    }

    public static int rotationZ() {
        ClientSettings settings = settings();
        return settings == null ? 0 : settings.modelRotationZ.getValue();
    }

    /** Render-path amplitude presets shared by the ordinary swing and the eating bob. */
    public static float amplitude(String preset) {
        if ("SUBTLE".equals(preset)) return 0.5F;
        if ("WIDE".equals(preset)) return 1.5F;
        return 1.0F;
    }

    /** First-person ordinary swing: vanilla swing progress, unchanged by client playback. */
    public static float swingProgress(EntityLivingBase player, float progress) {
        return progress;
    }

    /**
     * Third-person model swings. Every real swing of a player plays its own arc; the local
     * third-person toggle and the remote-player toggle only decide whose playback uses the
     * Swing Speed value, and neither changes vanilla swing state.
     */
    public static float entitySwing(EntityLivingBase entity, float progress) {
        if (!(entity instanceof EntityPlayer)) return progress;
        ClientSettings settings = settings();
        if (settings == null) return progress;
        Minecraft minecraft = Minecraft.getMinecraft();
        boolean local = minecraft != null && entity == minecraft.thePlayer;
        boolean applies = local ? settings.swingSpeedThirdPerson.getValue()
                : settings.swingSpeedOtherPlayers.getValue();
        return progress;
    }

    private static float speed(int percent) {
        return Math.max(0.25F, Math.min(2.0F, percent / 100.0F));
    }

    private static ClientSettings settings() {
        return Myau.ready() ? Myau.settings() : null;
    }
}
