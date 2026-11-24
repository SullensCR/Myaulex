package myau.management;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/** Client-thread block replenishment observations; slot ownership stays in HotbarManager. */
public final class PlacementManager {
    public record Capture(EntityPlayerSP player, WorldClient world, int slot, int type, int count) {}
    private final HotbarManager hotbar;
    private int preferred, inactivity, repetitions, lastSlot = -1;
    private boolean afterCurrent;
    private Capture pending;
    private Object selectionOwner, restorationOwner, blockedOwner;
    private long selectedRevision;
    private EntityPlayerSP restorationPlayer;
    private WorldClient restorationWorld;
    private final SlotOwnership restoration = new SlotOwnership();

    public PlacementManager(HotbarManager hotbar) { this.hotbar = hotbar; }

    /** Executes through vanilla controller and the normal packet path, rechecking after callbacks. */
    public boolean place(Object owner, net.minecraft.util.MovingObjectPosition hit,
                         java.util.function.BooleanSupplier allowed) {
        Minecraft mc = Minecraft.getMinecraft();
        if (hit == null || hit.typeOfHit != net.minecraft.util.MovingObjectPosition.MovingObjectType.BLOCK
                || mc.thePlayer == null || mc.theWorld == null || mc.playerController == null) return false;
        var player = mc.thePlayer;
        var world = mc.theWorld;
        var stack = player.getHeldItem();
        int slot = player.inventory.currentItem;
        long revision = hotbar.selectionRevision();
        java.util.function.BooleanSupplier valid = () -> allowed.getAsBoolean()
                && mc.thePlayer == player && mc.theWorld == world && !player.isDead
                && player.inventory.currentItem == slot && player.getHeldItem() == stack
                && hotbar.selectionRevision() == revision && isBlock(stack) && stack.stackSize > 0;
        if (!valid.getAsBoolean() || !myau.Myau.combatActions().claimUse(owner)) return false;
        boolean[] placed = {false};
        myau.Myau.combatActions().runInput(owner, false, valid, () -> {
            if (valid.getAsBoolean()) placed[0] = mc.playerController.onPlayerRightClick(
                    player, world, stack, hit.getBlockPos(), hit.sideHit, hit.hitVec);
        });
        return placed[0] && mc.thePlayer == player && mc.theWorld == world && allowed.getAsBoolean();
    }

    public void rayReset() {
        if (selectionOwner != null) hotbar.releaseOwner(selectionOwner);
        selectionOwner = null;
        preferred = 0;
        afterCurrent = false;
        if (inactivity < 21) inactivity++;
    }

    public Capture capture() {
        Minecraft mc = Minecraft.getMinecraft();
        if (pending != null || mc.thePlayer == null || mc.theWorld == null) return null;
        int slot = mc.thePlayer.inventory.currentItem;
        ItemStack stack = mc.thePlayer.getHeldItem();
        if (!isBlock(stack)) return null;
        blockedOwner = null;
        if (inactivity > 20 || lastSlot != slot) repetitions = stack.stackSize;
        inactivity = 0;
        lastSlot = slot;
        pending = new Capture(mc.thePlayer, mc.theWorld, slot, type(stack), stack.stackSize);
        return pending;
    }

    public void consume(Capture capture) {
        if (capture == null || capture != pending) return;
        pending = null;
        Minecraft mc = Minecraft.getMinecraft();
        if (capture.player != mc.thePlayer || capture.world != mc.theWorld
                || capture.slot != mc.thePlayer.inventory.currentItem) return;
        ItemStack stack = mc.thePlayer.getHeldItem();
        boolean depleted = stack == null || type(stack) == 0;
        if (!depleted && stack.stackSize < capture.count) depleted = --repetitions == 0;
        if (depleted) { preferred = capture.type; afterCurrent = true; }
    }

    public boolean select(Object owner, boolean force) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null || owner == blockedOwner || !force && preferred == 0) return false;
        int current = mc.thePlayer.inventory.currentItem;
        if (restorationOwner == owner && (restoration.changed(current) || hotbar.selectionRevision() != selectedRevision)) {
            manualSelection();
            return false;
        }
        int[] ids = new int[9];
        for (int slot = 0; slot < 9; slot++) ids[slot] = type(mc.thePlayer.inventory.mainInventory[slot]);
        int chosen = choose(ids, current, preferred, afterCurrent);
        if (chosen < 0 || !hotbar.select(owner, chosen, false)) return false;
        if (restorationOwner != owner) {
            restoration.clear();
            restorationOwner = owner;
            restorationPlayer = mc.thePlayer;
            restorationWorld = mc.theWorld;
        }
        restoration.select(current, chosen);
        selectionOwner = owner;
        selectedRevision = hotbar.selectionRevision();
        return true;
    }

    public void manualSelection() {
        if (restorationOwner != null) blockedOwner = restorationOwner;
        if (selectionOwner != null) hotbar.releaseOwner(selectionOwner);
        selectionOwner = restorationOwner = null;
        restorationPlayer = null;
        restorationWorld = null;
        restoration.clear();
    }

    public void releaseOwner(Object owner) {
        if (owner == null) return;
        hotbar.releaseOwner(owner);
        if (selectionOwner == owner) selectionOwner = null;
        if (blockedOwner == owner) blockedOwner = null;
        if (restorationOwner != owner) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == restorationPlayer && mc.theWorld == restorationWorld
                && hotbar.selectionRevision() == selectedRevision) {
            int current = mc.thePlayer.inventory.currentItem;
            int previous = restoration.restore(current, true);
            if (previous != current && hotbar.select(owner, previous, false)) hotbar.releaseOwner(owner);
        }
        restorationOwner = null;
        restorationPlayer = null;
        restorationWorld = null;
        restoration.clear();
    }

    public void reset() {
        preferred = inactivity = repetitions = 0;
        pending = null;
        selectionOwner = restorationOwner = blockedOwner = null;
        restorationPlayer = null;
        restorationWorld = null;
        restoration.clear();
        afterCurrent = false;
        lastSlot = -1;
    }

    public static int choose(int[] ids, int current, int preferred, boolean afterCurrent) {
        int first = current + (afterCurrent ? 1 : 0), chosen = -1, best = -1;
        for (int n = 0; n < 9; n++) {
            int slot = (first + n) % 9, id = ids[slot];
            if (id == 0) continue;
            if (preferred != 0 && id == preferred) return slot;
            int score = bridgeRank(id);
            if (score > best) { best = score; chosen = slot; }
        }
        return chosen;
    }

    private static int bridgeRank(int id) {
        return switch (id) {
            case 1, 2, 3, 35, 45 -> 2;
            case 5, 17, 20, 24, 87 -> 1;
            default -> {
                int offset = id - 121;
                yield Integer.compareUnsigned(offset, 41) <= 0 && (2473901162497L >>> (offset & 63) & 1L) != 0 ? 1 : -1;
            }
        };
    }

    private static int type(ItemStack stack) { return stack == null ? 0 : Item.getIdFromItem(stack.getItem()); }
    public static boolean isBlock(ItemStack stack) {
        if (stack == null) return false;
        Block block = Block.getBlockFromItem(stack.getItem());
        return block != null && Block.getIdFromBlock(block) != 0;
    }
}
