package myau.module.modules.player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.UpdateEvent;
import myau.events.WindowClickEvent;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.IntProperty;
import myau.util.ItemUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldSettings.GameType;
import org.apache.commons.lang3.RandomUtils;

/** Equips armor and arranges tools, blocks and consumables into preferred hotbar slots. */
public final class InventoryManager extends Module {
    public final IntProperty minDelay = new IntProperty("min-delay", 1, 0, 20);
    public final IntProperty maxDelay = new IntProperty("max-delay", 2, 0, 20);
    public final IntProperty openDelay = new IntProperty("open-delay", 1, 0, 20);
    public final BooleanProperty autoArmor = new BooleanProperty("auto-armor", true);
    public final IntProperty autoArmorInterval = new IntProperty(
            "auto-armor-interval", 0, 0, 100, this.autoArmor::getValue);
    public final BooleanProperty dropTrash = new BooleanProperty("drop-trash", false);
    public final BooleanProperty checkDurability = new BooleanProperty("check-durability", true);
    public final IntProperty swordSlot = new IntProperty("sword-slot", 1, 0, 9);
    public final IntProperty pickaxeSlot = new IntProperty("pickaxe-slot", 3, 0, 9);
    public final IntProperty shovelSlot = new IntProperty("shovel-slot", 4, 0, 9);
    public final IntProperty axeSlot = new IntProperty("axe-slot", 5, 0, 9);
    public final IntProperty blocksSlot = new IntProperty("blocks-slot", 2, 0, 9);
    public final IntProperty blocks = new IntProperty("blocks", 128, 64, 2304);
    public final IntProperty projectileSlot = new IntProperty("projectile-slot", 7, 0, 9);
    public final IntProperty projectiles = new IntProperty("projectiles", 64, 16, 2304);
    public final IntProperty goldAppleSlot = new IntProperty("gold-apple-slot", 9, 0, 9);
    public final IntProperty arrow = new IntProperty("arrow", 256, 0, 2304);
    public final IntProperty bowSlot = new IntProperty("bow-slot", 8, 0, 9);

    private int actionDelay;
    private int openWait;
    private boolean inventoryOpen;
    private long autoArmorReadyAt;

    public InventoryManager() {
        super("InventoryManager", false);
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (event.getType() != EventType.PRE) {
            return;
        }
        if (actionDelay > 0) {
            actionDelay--;
        }
        if (openWait > 0) {
            openWait--;
        }

        Minecraft minecraft = Minecraft.getMinecraft();
        if (!isOperational() || minecraft == null || minecraft.thePlayer == null
                || minecraft.theWorld == null) {
            resetState();
            return;
        }
        if (!(minecraft.currentScreen instanceof GuiInventory screen)
                || !(screen.inventorySlots instanceof ContainerPlayer)) {
            inventoryOpen = false;
            return;
        }
        if (!inventoryOpen) {
            inventoryOpen = true;
            openWait = openDelay.getValue() + 1;
            autoArmorReadyAt = System.currentTimeMillis();
        }
        if (openWait > 0 || actionDelay > 0 || !isValidGameMode(minecraft)) {
            return;
        }

        ArrayList<Integer> equippedArmorSlots = new ArrayList<>(Arrays.asList(-1, -1, -1, -1));
        ArrayList<Integer> inventoryArmorSlots = new ArrayList<>(Arrays.asList(-1, -1, -1, -1));
        for (int i = 0; i < 4; i++) {
            equippedArmorSlots.set(i, ItemUtil.findArmorInventorySlot(i, true));
            inventoryArmorSlots.set(i, ItemUtil.findArmorInventorySlot(i, false));
        }
        int preferredSwordHotbarSlot = swordSlot.getValue() - 1;
        int inventorySwordSlot = ItemUtil.findSwordInInventorySlot(
                preferredSwordHotbarSlot, checkDurability.getValue());
        if (inventorySwordSlot == -1) {
            inventorySwordSlot = ItemUtil.findSwordInInventorySlot(preferredSwordHotbarSlot, false);
        }
        int preferredPickaxeHotbarSlot = pickaxeSlot.getValue() - 1;
        int inventoryPickaxeSlot = ItemUtil.findInventorySlot(
                "pickaxe", preferredPickaxeHotbarSlot, checkDurability.getValue());
        if (inventoryPickaxeSlot == -1) {
            inventoryPickaxeSlot = ItemUtil.findInventorySlot("pickaxe", preferredPickaxeHotbarSlot, false);
        }
        int preferredShovelHotbarSlot = shovelSlot.getValue() - 1;
        int inventoryShovelSlot = ItemUtil.findInventorySlot(
                "shovel", preferredShovelHotbarSlot, checkDurability.getValue());
        if (inventoryShovelSlot == -1) {
            inventoryShovelSlot = ItemUtil.findInventorySlot("shovel", preferredShovelHotbarSlot, false);
        }
        int preferredAxeHotbarSlot = axeSlot.getValue() - 1;
        int inventoryAxeSlot = ItemUtil.findInventorySlot(
                "axe", preferredAxeHotbarSlot, checkDurability.getValue());
        if (inventoryAxeSlot == -1) {
            inventoryAxeSlot = ItemUtil.findInventorySlot("axe", preferredAxeHotbarSlot, false);
        }
        int preferredBlocksHotbarSlot = blocksSlot.getValue() - 1;
        int inventoryBlocksSlot = ItemUtil.findInventorySlot(
                preferredBlocksHotbarSlot, ItemUtil.ItemType.Block);
        int preferredProjectileHotbarSlot = projectileSlot.getValue() - 1;
        int inventoryProjectileSlot = ItemUtil.findInventorySlot(
                preferredProjectileHotbarSlot, ItemUtil.ItemType.Projectile);
        if (inventoryProjectileSlot == -1) {
            inventoryProjectileSlot = ItemUtil.findInventorySlot(
                    preferredProjectileHotbarSlot, ItemUtil.ItemType.FishRod);
        }
        int preferredGoldAppleHotbarSlot = goldAppleSlot.getValue() - 1;
        int inventoryGoldAppleSlot = ItemUtil.findInventorySlot(
                preferredGoldAppleHotbarSlot, ItemUtil.ItemType.GoldApple);
        int preferredBowHotbarSlot = bowSlot.getValue() - 1;
        int inventoryBowSlot = ItemUtil.findBowInventorySlot(
                preferredBowHotbarSlot, checkDurability.getValue());
        if (inventoryBowSlot == -1) {
            inventoryBowSlot = ItemUtil.findBowInventorySlot(preferredBowHotbarSlot, false);
        }

        if (autoArmor.getValue() && System.currentTimeMillis()
                >= autoArmorReadyAt + autoArmorInterval.getValue() * 50L) {
            for (int i = 0; i < 4; i++) {
                int equippedSlot = equippedArmorSlots.get(i);
                int inventorySlot = inventoryArmorSlots.get(i);
                if (equippedSlot == -1 && inventorySlot == -1) {
                    continue;
                }
                int playerArmorSlot = 39 - i;
                if (equippedSlot == playerArmorSlot || inventorySlot == playerArmorSlot) {
                    continue;
                }
                if (minecraft.thePlayer.inventory.getStackInSlot(playerArmorSlot) != null) {
                    if (minecraft.thePlayer.inventory.getFirstEmptyStack() != -1) {
                        clickSlot(minecraft, convertSlotIndex(playerArmorSlot), 0, 1);
                    } else {
                        clickSlot(minecraft, convertSlotIndex(playerArmorSlot), 1, 4);
                    }
                } else {
                    int armorToEquipSlot = equippedSlot != -1 ? equippedSlot : inventorySlot;
                    clickSlot(minecraft, convertSlotIndex(armorToEquipSlot), 0, 1);
                    autoArmorReadyAt = System.currentTimeMillis();
                }
                return;
            }
        }

        LinkedHashSet<Integer> usedHotbarSlots = new LinkedHashSet<>();
        if (preferredSwordHotbarSlot >= 0 && preferredSwordHotbarSlot <= 8 && inventorySwordSlot != -1) {
            usedHotbarSlots.add(preferredSwordHotbarSlot);
            if (inventorySwordSlot != preferredSwordHotbarSlot) {
                clickSlot(minecraft, convertSlotIndex(inventorySwordSlot), preferredSwordHotbarSlot, 2);
                return;
            }
        }
        if (preferredPickaxeHotbarSlot >= 0 && preferredPickaxeHotbarSlot <= 8
                && !usedHotbarSlots.contains(preferredPickaxeHotbarSlot) && inventoryPickaxeSlot != -1) {
            usedHotbarSlots.add(preferredPickaxeHotbarSlot);
            if (inventoryPickaxeSlot != preferredPickaxeHotbarSlot) {
                clickSlot(minecraft, convertSlotIndex(inventoryPickaxeSlot), preferredPickaxeHotbarSlot, 2);
                return;
            }
        }
        if (preferredShovelHotbarSlot >= 0 && preferredShovelHotbarSlot <= 8
                && !usedHotbarSlots.contains(preferredShovelHotbarSlot) && inventoryShovelSlot != -1) {
            usedHotbarSlots.add(preferredShovelHotbarSlot);
            if (inventoryShovelSlot != preferredShovelHotbarSlot) {
                clickSlot(minecraft, convertSlotIndex(inventoryShovelSlot), preferredShovelHotbarSlot, 2);
                return;
            }
        }
        if (preferredAxeHotbarSlot >= 0 && preferredAxeHotbarSlot <= 8
                && !usedHotbarSlots.contains(preferredAxeHotbarSlot) && inventoryAxeSlot != -1) {
            usedHotbarSlots.add(preferredAxeHotbarSlot);
            if (inventoryAxeSlot != preferredAxeHotbarSlot) {
                clickSlot(minecraft, convertSlotIndex(inventoryAxeSlot), preferredAxeHotbarSlot, 2);
                return;
            }
        }
        if (preferredBlocksHotbarSlot >= 0 && preferredBlocksHotbarSlot <= 8
                && !usedHotbarSlots.contains(preferredBlocksHotbarSlot) && inventoryBlocksSlot != -1) {
            usedHotbarSlots.add(preferredBlocksHotbarSlot);
            if (inventoryBlocksSlot != preferredBlocksHotbarSlot) {
                clickSlot(minecraft, convertSlotIndex(inventoryBlocksSlot), preferredBlocksHotbarSlot, 2);
                return;
            }
        }
        if (preferredProjectileHotbarSlot >= 0 && preferredProjectileHotbarSlot <= 8
                && !usedHotbarSlots.contains(preferredProjectileHotbarSlot) && inventoryProjectileSlot != -1) {
            usedHotbarSlots.add(preferredProjectileHotbarSlot);
            if (inventoryProjectileSlot != preferredProjectileHotbarSlot) {
                clickSlot(minecraft, convertSlotIndex(inventoryProjectileSlot), preferredProjectileHotbarSlot, 2);
                return;
            }
        }
        if (preferredGoldAppleHotbarSlot >= 0 && preferredGoldAppleHotbarSlot <= 8
                && !usedHotbarSlots.contains(preferredGoldAppleHotbarSlot) && inventoryGoldAppleSlot != -1) {
            usedHotbarSlots.add(preferredGoldAppleHotbarSlot);
            if (inventoryGoldAppleSlot != preferredGoldAppleHotbarSlot) {
                clickSlot(minecraft, convertSlotIndex(inventoryGoldAppleSlot), preferredGoldAppleHotbarSlot, 2);
                return;
            }
        }
        if (preferredBowHotbarSlot >= 0 && preferredBowHotbarSlot <= 8
                && !usedHotbarSlots.contains(preferredBowHotbarSlot) && inventoryBowSlot != -1) {
            usedHotbarSlots.add(preferredBowHotbarSlot);
            if (inventoryBowSlot != preferredBowHotbarSlot) {
                clickSlot(minecraft, convertSlotIndex(inventoryBowSlot), preferredBowHotbarSlot, 2);
                return;
            }
        }

        if (dropTrash.getValue()) {
            int currentBlockCount = getStackSize(minecraft, inventoryBlocksSlot);
            int currentProjectileCount = getStackSize(minecraft, inventoryProjectileSlot);
            for (int i = 0; i < 36; i++) {
                if (equippedArmorSlots.contains(i)
                        || inventoryArmorSlots.contains(i)
                        || inventorySwordSlot == i
                        || inventoryPickaxeSlot == i
                        || inventoryShovelSlot == i
                        || inventoryAxeSlot == i
                        || inventoryBlocksSlot == i
                        || inventoryProjectileSlot == i
                        || inventoryGoldAppleSlot == i
                        || inventoryBowSlot == i) {
                    continue;
                }
                ItemStack stack = minecraft.thePlayer.inventory.getStackInSlot(i);
                if (stack == null) {
                    continue;
                }
                boolean isBlock = ItemUtil.isSupplyBlock(stack);
                boolean isProjectile = ItemUtil.isProjectile(stack);
                if (isBlock) {
                    currentBlockCount += stack.stackSize;
                }
                if (isProjectile) {
                    currentProjectileCount += stack.stackSize;
                }
                if (isBlock ? currentBlockCount > blocks.getValue()
                        : isProjectile ? currentProjectileCount > projectiles.getValue()
                                : ItemUtil.isNotSpecialItem(stack)) {
                    clickSlot(minecraft, convertSlotIndex(i), 1, 4);
                    return;
                }
            }
        }
    }

    private boolean isValidGameMode(Minecraft minecraft) {
        if (minecraft.playerController == null) {
            return false;
        }
        GameType gameType = minecraft.playerController.getCurrentGameType();
        return gameType == GameType.SURVIVAL || gameType == GameType.ADVENTURE;
    }

    /** Maps player inventory indices to the container slot ids used by GuiInventory clicks. */
    private static int convertSlotIndex(int slot) {
        if (slot >= 36) {
            return 8 - (slot - 36);
        }
        return slot <= 8 ? slot + 36 : slot;
    }

    private static void clickSlot(Minecraft minecraft, int slotId, int mouseButton, int mode) {
        minecraft.playerController.windowClick(
                minecraft.thePlayer.inventoryContainer.windowId, slotId, mouseButton, mode, minecraft.thePlayer);
    }

    private static int getStackSize(Minecraft minecraft, int slot) {
        if (slot == -1) {
            return 0;
        }
        ItemStack stack = minecraft.thePlayer.inventory.getStackInSlot(slot);
        return stack != null ? stack.stackSize : 0;
    }

    @EventTarget
    public void onWindowClick(WindowClickEvent event) {
        if (isOperational()) {
            actionDelay = RandomUtils.nextInt(minDelay.getValue() + 1, maxDelay.getValue() + 2);
        }
    }

    @Override
    public void verifyValue(String mode) {
        switch (mode) {
            case "min-delay" -> {
                if (minDelay.getValue() > maxDelay.getValue()) {
                    maxDelay.setValue(minDelay.getValue());
                }
            }
            case "max-delay" -> {
                if (minDelay.getValue() > maxDelay.getValue()) {
                    minDelay.setValue(maxDelay.getValue());
                }
            }
            default -> {
            }
        }
    }

    @Override
    public void onDisabled() {
        resetState();
    }

    @Override
    public void resetSession() {
        super.resetSession();
        resetState();
    }

    private void resetState() {
        actionDelay = 0;
        openWait = 0;
        inventoryOpen = false;
        autoArmorReadyAt = 0L;
    }
}
