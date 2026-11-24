package myau.module.modules.utilities;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.TickEvent;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.util.BlockUtil;
import myau.util.RotationUtil;
import net.minecraft.block.Block;
import net.minecraft.block.BlockObsidian;
import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.MovingObjectPosition.MovingObjectType;

public final class FastPlace extends Module {
    private static final DecimalFormat DELAY_FORMAT =
            new DecimalFormat("0.0#", new DecimalFormatSymbols(Locale.US));

    public final FloatProperty delay = new FloatProperty("delay", 1.0F, 1.0F, 3.0F);
    public final BooleanProperty blocksOnly = new BooleanProperty("blocks-only", true);
    public final BooleanProperty placeFix = new BooleanProperty("place-fix", true);
    public final BooleanProperty skipObsidian = new BooleanProperty("skip-obsidian", true);
    public final BooleanProperty skipInteractable = new BooleanProperty("skip-interactable", true);

    private long delayMilliseconds;

    public FastPlace() {
        super("FastPlace", false);
    }

    private boolean canPlace() {
        Minecraft minecraft = Minecraft.getMinecraft();
        ItemStack stack = minecraft.thePlayer.getHeldItem();
        if (stack == null) {
            return !blocksOnly.getValue();
        }

        Item item = stack.getItem();
        if (item instanceof ItemFishingRod) {
            return false;
        }
        if (!(item instanceof ItemBlock itemBlock)) {
            return !blocksOnly.getValue();
        }

        Block block = itemBlock.getBlock();
        if (skipObsidian.getValue() && block instanceof BlockObsidian) {
            return false;
        }
        if (skipInteractable.getValue() && BlockUtil.isInteractable(block)) {
            return false;
        }
        if (!placeFix.getValue()) {
            return true;
        }

        MovingObjectPosition hit = RotationUtil.rayTrace(minecraft.thePlayer.rotationYaw,
                minecraft.thePlayer.rotationPitch, minecraft.playerController.getBlockReachDistance(), 1.0F);
        return hit != null && hit.typeOfHit == MovingObjectType.BLOCK
                && itemBlock.canPlaceBlockOnSide(minecraft.theWorld, hit.getBlockPos(), hit.sideHit,
                minecraft.thePlayer, stack);
    }

    @EventTarget
    public void onTick(TickEvent event) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (!isOperational() || event.getType() != EventType.PRE || minecraft.thePlayer == null
                || minecraft.theWorld == null || !Myau.gameplayAllowed(this)) {
            return;
        }

        // Non-block repeat use belongs to the shared No Use Delay setting; FastPlace keeps
        // its own block-placement behavior only.
        ItemStack held = minecraft.thePlayer.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemBlock)) {
            delayMilliseconds = 0L;
            return;
        }

        int rightClickDelay = minecraft.myauGetRightClickDelay();
        if (rightClickDelay == 4) {
            delayMilliseconds += (long) (50.0F * delay.getValue());
        }
        if (delayMilliseconds > 0L) {
            delayMilliseconds -= 50L;
        }
        if (delayMilliseconds <= 0L && rightClickDelay > 1 && canPlace()) {
            minecraft.myauSetRightClickDelay(0);
        }
    }

    @Override
    public void onDisabled() {
        delayMilliseconds = 0L;
    }

    @Override
    public String[] getSuffix() {
        return new String[]{DELAY_FORMAT.format(delay.getValue())};
    }
}
