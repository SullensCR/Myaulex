package myau.module.modules.movement;

import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.ModeProperty;
import myau.property.properties.PercentProperty;
import net.minecraft.client.Minecraft;

public final class KeepSprint extends Module {
    public final ModeProperty mode = new ModeProperty("mode", 0, new String[]{"DEFAULT", "Experimental"});
    public final PercentProperty slowdown = new PercentProperty("slowdown", 0);
    public final BooleanProperty groundOnly = new BooleanProperty("ground-only", false);
    public final BooleanProperty reachOnly = new BooleanProperty("reach-only", false);

    public KeepSprint() {
        super("Keep Sprint", false);
    }

    public boolean shouldKeepSprint() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer == null || minecraft.theWorld == null) {
            return false;
        }
        if (groundOnly.getValue() && !minecraft.thePlayer.onGround) {
            return false;
        }
        return !reachOnly.getValue() || (minecraft.objectMouseOver != null
                && minecraft.objectMouseOver.hitVec != null && minecraft.getRenderViewEntity() != null
                && minecraft.objectMouseOver.hitVec.distanceTo(
                minecraft.getRenderViewEntity().getPositionEyes(1.0F)) > 3.0);
    }

    public double getMotionMultiplier(double vanillaMultiplier) {
        if (mode.getValue() == 1) {
            return vanillaMultiplier;
        }
        return vanillaMultiplier + (1.0 - vanillaMultiplier)
                * (1.0 - slowdown.getValue().doubleValue() / 100.0);
    }

    @Override
    public String[] getSuffix() {
        return new String[]{mode.getModeString()};
    }
}
