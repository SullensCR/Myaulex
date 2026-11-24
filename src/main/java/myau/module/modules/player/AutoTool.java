package myau.module.modules.player;

import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.TickEvent;
import myau.Myau;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.IntProperty;
import myau.util.ItemUtil;
import myau.util.KeyBindUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MovingObjectPosition.MovingObjectType;

public final class AutoTool extends Module {
    public final IntProperty switchDelay = new IntProperty("delay", 0, 0, 5);
    public final BooleanProperty switchBack = new BooleanProperty("switch-back", true);
    public final BooleanProperty sneakOnly = new BooleanProperty("sneak-only", true);

    private int ticks;

    public AutoTool() {
        super("AutoTool", false);
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (event.getType() != EventType.PRE) {
            return;
        }

        Minecraft minecraft = Minecraft.getMinecraft();
        if (!isOperational() || minecraft.thePlayer == null || minecraft.theWorld == null
                || !Myau.gameplayAllowed(this)) {
            onDisabled();
            return;
        }

        var player = minecraft.thePlayer;

        boolean miningBlock = minecraft.objectMouseOver != null
                && minecraft.objectMouseOver.typeOfHit == MovingObjectType.BLOCK
                && minecraft.gameSettings.keyBindAttack.isKeyDown()
                && !player.isUsingItem();
        if (!miningBlock) {
            onDisabled();
            return;
        }

        boolean waitingForDelay = ticks++ < switchDelay.getValue();
        boolean needsSneak = sneakOnly.getValue()
                && !KeyBindUtil.isKeyDown(minecraft.gameSettings.keyBindSneak.getKeyCode());
        if (waitingForDelay || needsSneak) {
            return;
        }

        int currentSlot = player.inventory.currentItem;
        int bestSlot = ItemUtil.findInventorySlot(player.inventory.mainInventory, currentSlot,
                minecraft.theWorld.getBlockState(minecraft.objectMouseOver.getBlockPos()).getBlock());
        Myau.hotbar().select(this, bestSlot, switchBack.getValue());
    }

    @Override
    public void onDisabled() {
        if (Myau.hotbar() != null) Myau.hotbar().releaseOwner(this);
        ticks = 0;
    }
}
