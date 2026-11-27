package myau.module.modules.movement;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.PlayerActionEvent;
import myau.events.UpdateEvent;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.ModeProperty;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.EnumAction;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;

public final class NoSlow extends Module {
    public final ModeProperty mode = new ModeProperty("mode", 0, new String[]{"Vanilla", "Grim", "Rewound"});
    public final BooleanProperty lastTickSlowdown = new BooleanProperty("last-tick-slowdown", false, () -> mode.getValue() == 1);
    public final BooleanProperty sword = new BooleanProperty("sword", true);
    public final BooleanProperty bow = new BooleanProperty("bow", true);
    public final BooleanProperty consumables = new BooleanProperty("consumables", true);
    private boolean grimSlowdownTick;
    private EntityPlayerSP releasedPlayer;
    private ItemStack releasedStack;
    private int releasedSlot;

    public NoSlow() {
        super("NoSlow", false);
        lastTickSlowdown.childOf(mode);
    }

    @Override public String[] getSuffix() { return new String[]{mode.getModeString()}; }
    @Override public void onDisabled() { clearRelease(); grimSlowdownTick = false; }
    @Override public void resetSession() { super.resetSession(); clearRelease(); grimSlowdownTick = false; }

    private void clearRelease() {
        releasedPlayer = null;
        releasedStack = null;
    }

    private boolean applies(EntityPlayerSP player) {
        if (!isOperational() || player == null || player.isDead || player.isRiding()
                || !Myau.gameplayAllowed(this) || !player.isUsingItem()) return false;
        ItemStack stack = player.getItemInUse();
        if (stack == null) return false;
        if (stack.getItem() instanceof ItemSword) return sword.getValue();
        if (stack.getItem() instanceof ItemBow) return bow.getValue();
        EnumAction action = stack.getItemUseAction();
        return consumables.getValue() && (action == EnumAction.EAT || action == EnumAction.DRINK);
    }

    public boolean removesSlowdown(EntityPlayerSP player) {
        return applies(player) && !grimLastTick(player);
    }

    private boolean grimLastTick(EntityPlayerSP player) {
        if (mode.getValue() != 1 || !lastTickSlowdown.getValue() || player == null) return false;
        ItemStack stack = player.getItemInUse();
        if (stack == null) return false;
        EnumAction action = stack.getItemUseAction();
        int remaining = player.getItemInUseCount();
        return (action == EnumAction.EAT || action == EnumAction.DRINK) && remaining > 0 && remaining <= 3;
    }

    public void updateGrimMovement(EntityPlayerSP player) {
        if (mode.getValue() != 1 || !applies(player) || grimLastTick(player)) {
            grimSlowdownTick = false;
            return;
        }
        grimSlowdownTick = !grimSlowdownTick;
        if (grimSlowdownTick) {
            player.movementInput.moveForward *= 0.2F;
            player.movementInput.moveStrafe *= 0.2F;
        }
    }

    private boolean canRewind(EntityPlayerSP player) {
        return mode.getValue() == 2 && applies(player) && Myau.isCurrentPlayerUpdate(player)
                && player.isBlocking() && !player.isSneaking() && !player.isCollidedHorizontally
                && (player.movementInput.moveForward != 0 || player.movementInput.moveStrafe != 0)
                && !player.worldObj.getCollidingBoundingBoxes(player,
                    player.getEntityBoundingBox().offset(0, -0.42, 0)).isEmpty()
                && !Myau.packets().playerState.conflictsWith(this);
    }

    @EventTarget public void onAction(PlayerActionEvent event) {
        clearRelease();
        var player = Minecraft.getMinecraft().thePlayer;
        if (!canRewind(player) || !Myau.combatActions().claimUse(this)) return;
        releasedPlayer = player;
        releasedStack = player.getHeldItem();
        releasedSlot = player.inventory.currentItem;
        Myau.packets().playerState.sendOwned(this, new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN),
                player.sendQueue::addToSendQueue);
    }

    @EventTarget public void onUpdate(UpdateEvent event) {
        if (event.getType() != EventType.POST) return;
        var player = Minecraft.getMinecraft().thePlayer;
        try {
            // Sigma NCP reuses the sword after the walking packet, retaining local blocking throughout.
            if (player != null && player == releasedPlayer && mode.getValue() == 2
                    && applies(player) && Myau.isCurrentPlayerUpdate(player) && player.isBlocking()
                    && !Myau.packets().playerState.conflictsWith(this)
                    && Myau.combatActions().ownsUse(this) && player.inventory.currentItem == releasedSlot
                    && player.getHeldItem() == releasedStack && player.getItemInUse() == releasedStack) {
                Myau.packets().playerState.sendOwned(this, new C08PacketPlayerBlockPlacement(releasedStack),
                        player.sendQueue::addToSendQueue);
            }
        } finally {
            clearRelease();
        }
    }
}
