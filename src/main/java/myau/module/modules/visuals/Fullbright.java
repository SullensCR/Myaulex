package myau.module.modules.visuals;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.TickEvent;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import net.minecraft.client.Minecraft;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;

/** Client-side visual spoofing: night vision potion effect + maximum gamma. */
public final class Fullbright extends Module {
    public final BooleanProperty nightVision = new BooleanProperty("night-vision", true);
    public final FloatProperty gamma = new FloatProperty("gamma", 3.0F, 0.1F, 3.0F);

    private boolean nightVisionApplied;

    public Fullbright() { super("Fullbright", false); }

    @Override public void onEnabled() { reset(); }

    @Override public void onDisabled() { reset(); }

    @Override
    public void resetSession() {
        super.resetSession();
        reset();
    }

    private void reset() {
        nightVisionApplied = false;
        var mc = Minecraft.getMinecraft();
        if (mc.thePlayer != null) {
            mc.thePlayer.removePotionEffect(Potion.nightVision.id);
        }
        if (mc.gameSettings != null) {
            mc.gameSettings.gammaSetting = 1.0F;
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (event.getType() != EventType.PRE) return;
        if (!isOperational()) return;
        var mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) return;
        if (!Myau.gameplayAllowed(this)) return;
        if (mc.isGamePaused()) return;

        if (nightVision.getValue()) {
            if (!nightVisionApplied) {
                if (mc.thePlayer != null) {
                    mc.thePlayer.addPotionEffect(new PotionEffect(Potion.nightVision.id, Integer.MAX_VALUE, 0, false, false));
                    nightVisionApplied = true;
                }
            }
        } else {
            if (nightVisionApplied) {
                if (mc.thePlayer != null) {
                    mc.thePlayer.removePotionEffect(Potion.nightVision.id);
                }
                nightVisionApplied = false;
            }
        }

        if (mc.gameSettings != null) {
            mc.gameSettings.gammaSetting = gamma.getValue();
        }
    }
}