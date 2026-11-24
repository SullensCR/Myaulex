package myau.module.modules.combat;

import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.ModeProperty;
import myau.property.properties.PercentProperty;
import net.minecraft.entity.Entity;

public final class Velocity extends Module {
    public final ModeProperty mode = new ModeProperty("mode", 0, new String[]{"MOTION", "REVERSE_MOTION"});
    public final PercentProperty vertical = new PercentProperty("vertical", 100);
    public final PercentProperty horizontal = new PercentProperty("horizontal", 100);
    public final BooleanProperty allowExplosionVelocity = new BooleanProperty("allow-explosion-velocity", true);

    public Velocity() {
        super("Velocity", false);
        mode.setModeDisplayName(0, "Motion");
        mode.setModeDisplayName(1, "Reverse Motion");
    }
    @Override public String[] getSuffix() { return new String[]{mode.getModeString()}; }

    public void apply(Entity player, double x, double y, double z) {
        double direction = mode.getValue() == 1 ? -1 : 1;
        double h = direction * horizontal.getValue() / 100D;
        double v = direction * vertical.getValue() / 100D;
        // A zero scale means "do not modify that motion component": keep the
        // player's current motion instead of overwriting it with zero.
        double newX = h == 0D ? player.motionX : x * h;
        double newY = v == 0D ? player.motionY : y * v;
        double newZ = h == 0D ? player.motionZ : z * h;
        player.setVelocity(newX, newY, newZ);
    }
}
