package myau.module.modules.movement;

import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.InputResetEvent;
import myau.events.TickEvent;
import myau.module.Module;
import myau.Myau;
import myau.property.properties.BooleanProperty;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.potion.Potion;

public final class Sprint extends Module {

    public final BooleanProperty omnidirectional = new BooleanProperty("omnidirectional", false);
    public final BooleanProperty alwaysSprint = new BooleanProperty("always-sprint", false);
    public final BooleanProperty disableWhenInvisible = new BooleanProperty("disable-when-invisible", false);
    public final BooleanProperty allowSprintWhileInteracting = new BooleanProperty("allow-sprint-while-interacting", false);
    public final BooleanProperty sprintWhileColliding = new BooleanProperty("sprint-while-colliding", false);

    public Sprint() {
        super("Sprint", true);
    }

    /** True when the invisibility potion suppresses all sprinting. Cosmetic entity invisibility is ignored. */
    public boolean suppressesSprintFor(EntityPlayerSP player) {
        return isOperational() && disableWhenInvisible.getValue() && player != null
                && player.isPotionActive(Potion.invisibility);
    }

    /** Movement requirement only; hunger, blindness, item-use and collision stay with vanilla checks. */
    public boolean movementAllowsSprintFor(EntityPlayerSP player, float moveForward, float moveStrafe) {
        if (!isOperational() || player == null) {
            return moveForward >= 0.8F;
        }
        var minecraft = Minecraft.getMinecraft();
        if (minecraft != null && !Myau.gameplayAllowed(this)) {
            return false;
        }
        boolean allowInteract = this.allowSprintWhileInteracting.getValue() && player.isUsingItem() && !player.isRiding();
        if (alwaysSprint.getValue() && moveForward == 0.0F && moveStrafe == 0.0F) {
            if (player.movementInput != null && player.movementInput.sneak) {
                return false;
            }
            if (player.isUsingItem() && !player.isRiding() && !allowInteract) {
                return false;
            }
            return true;
        }
        if (allowInteract) {
            // Using an item scales movement input to 0.2F; keep sprinting across that slowdown.
            if (omnidirectional.getValue()) {
                return Math.abs(moveForward) >= 0.16F || Math.abs(moveStrafe) >= 0.16F;
            }
            return moveForward >= 0.16F;
        }
        if (omnidirectional.getValue()) {
            return Math.abs(moveForward) >= 0.8F || Math.abs(moveStrafe) >= 0.8F;
        }
        return moveForward >= 0.8F;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (event.getType() != EventType.PRE) {
            return;
        }

        var minecraft = Minecraft.getMinecraft();
        if (minecraft == null || !isOperational() || minecraft.thePlayer == null || minecraft.theWorld == null
                || !Myau.gameplayAllowed(this)) {
            onDisabled();
            return;
        }
        if (suppressesSprintFor(minecraft.thePlayer)) {
            onDisabled();
            return;
        }

        Myau.inputs().hold(this, minecraft.gameSettings.keyBindSprint);
    }

    @EventTarget
    public void onInputReset(InputResetEvent event) {
        if (Myau.inputs() != null) Myau.inputs().releaseOwner(this);
    }

    @Override
    public void onDisabled() {
        if (Myau.inputs() != null) Myau.inputs().releaseOwner(this);
    }
}
