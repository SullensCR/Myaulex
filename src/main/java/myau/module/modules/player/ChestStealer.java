package myau.module.modules.player;

import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.UpdateEvent;
import myau.events.WindowClickEvent;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.IntProperty;
import myau.util.ChatUtil;
import myau.util.ItemUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.resources.I18n;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemEgg;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemSnowball;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.world.WorldSettings.GameType;
import org.apache.commons.lang3.RandomUtils;

/** Shift-clicks wanted chest contents into the player inventory with V1's pacing. */
public final class ChestStealer extends Module {
    public final IntProperty minDelay = new IntProperty("min-delay", 1, 0, 20);
    public final IntProperty maxDelay = new IntProperty("max-delay", 2, 0, 20);
    public final IntProperty openDelay = new IntProperty("open-delay", 1, 0, 20);
    public final BooleanProperty autoClose = new BooleanProperty("auto-close", false);
    public final BooleanProperty nameCheck = new BooleanProperty("name-check", true);
    public final BooleanProperty skipTrash = new BooleanProperty("skip-trash", true);
    public final BooleanProperty moreArmor = new BooleanProperty("more-armor", false);
    public final BooleanProperty moreSword = new BooleanProperty("more-sword", false);

    private int clickDelay;
    private int openWait;
    private boolean inChest;
    private boolean warnedFull;

    public ChestStealer() {
        super("ChestStealer", false);
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (event.getType() != EventType.PRE) {
            return;
        }
        if (clickDelay > 0) {
            clickDelay--;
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
        if (!(minecraft.currentScreen instanceof GuiChest chestScreen)) {
            inChest = false;
            return;
        }
        Container container = chestScreen.inventorySlots;
        if (!(container instanceof ContainerChest chestContainer)) {
            inChest = false;
            return;
        }
        if (!inChest) {
            inChest = true;
            warnedFull = false;
            openWait = openDelay.getValue() + 1;
        }
        if (openWait > 0 || clickDelay > 0 || !isValidGameMode(minecraft)) {
            return;
        }

        IInventory inventory = chestContainer.getLowerChestInventory();
        if (nameCheck.getValue()) {
            String inventoryName = inventory.getName();
            if (!inventoryName.equals(I18n.format("container.chest"))
                    && !inventoryName.equals(I18n.format("container.chestDouble"))) {
                return;
            }
        }

        if (minecraft.thePlayer.inventory.getFirstEmptyStack() == -1) {
            if (!warnedFull) {
                ChatUtil.sendFormatted(getName() + ": &cYour inventory is full!&r");
                warnedFull = true;
            }
            if (autoClose.getValue()) {
                minecraft.thePlayer.closeScreen();
            }
            return;
        }

        if (skipTrash.getValue() && stealUpgrade(minecraft, container, inventory)) {
            return;
        }
        for (int i = 0; i < inventory.getSizeInventory(); i++) {
            if (!container.getSlot(i).getHasStack()) {
                continue;
            }
            ItemStack stack = container.getSlot(i).getStack();
            if (!skipTrash.getValue() || !ItemUtil.isNotSpecialItem(stack) || isMoreArmor(stack)
                    || isMoreSword(stack) || isWantedSupply(minecraft, stack)) {
                shiftClick(minecraft, container, i);
                return;
            }
        }
        if (autoClose.getValue()) {
            minecraft.thePlayer.closeScreen();
        }
    }

    /**
     * V1's first skip-trash pass: replace worn gear only when the chest holds a
     * better sword, armor piece, tool or bow.
     *
     * @return true when one better item was clicked
     */
    private boolean stealUpgrade(Minecraft minecraft, Container container, IInventory inventory) {
        int bestSword = -1;
        double bestDamage = 0.0;
        int[] bestArmorSlots = new int[]{-1, -1, -1, -1};
        double[] bestArmorProtection = new double[]{0.0, 0.0, 0.0, 0.0};
        int bestPickaxeSlot = -1;
        float bestPickaxeEfficiency = 1.0F;
        int bestShovelSlot = -1;
        float bestShovelEfficiency = 1.0F;
        int bestAxeSlot = -1;
        float bestAxeEfficiency = 1.0F;
        int bestBow = -1;
        double bestBowDamage = 0.0;

        for (int i = 0; i < inventory.getSizeInventory(); i++) {
            if (!container.getSlot(i).getHasStack()) {
                continue;
            }
            ItemStack stack = container.getSlot(i).getStack();
            Item item = stack.getItem();
            if (item instanceof ItemSword) {
                double damage = ItemUtil.getAttackBonus(stack);
                if (bestSword == -1 || damage > bestDamage) {
                    bestSword = i;
                    bestDamage = damage;
                }
            } else if (item instanceof ItemArmor armor) {
                int armorType = armor.armorType;
                double protection = ItemUtil.getArmorProtection(stack);
                if (bestArmorSlots[armorType] == -1 || protection > bestArmorProtection[armorType]) {
                    bestArmorSlots[armorType] = i;
                    bestArmorProtection[armorType] = protection;
                }
            } else if (item instanceof ItemPickaxe) {
                float efficiency = ItemUtil.getToolEfficiency(stack);
                if (bestPickaxeSlot == -1 || efficiency > bestPickaxeEfficiency) {
                    bestPickaxeSlot = i;
                    bestPickaxeEfficiency = efficiency;
                }
            } else if (item instanceof ItemSpade) {
                float efficiency = ItemUtil.getToolEfficiency(stack);
                if (bestShovelSlot == -1 || efficiency > bestShovelEfficiency) {
                    bestShovelSlot = i;
                    bestShovelEfficiency = efficiency;
                }
            } else if (item instanceof ItemAxe) {
                float efficiency = ItemUtil.getToolEfficiency(stack);
                if (bestAxeSlot == -1 || efficiency > bestAxeEfficiency) {
                    bestAxeSlot = i;
                    bestAxeEfficiency = efficiency;
                }
            } else if (item instanceof ItemBow) {
                double damage = ItemUtil.getBowAttackBonus(stack);
                if (bestBow == -1 || damage > bestBowDamage) {
                    bestBow = i;
                    bestBowDamage = damage;
                }
            }
        }

        int swordInInventorySlot = ItemUtil.findSwordInInventorySlot(0, true);
        double damage = swordInInventorySlot != -1
                ? ItemUtil.getAttackBonus(minecraft.thePlayer.inventory.getStackInSlot(swordInInventorySlot))
                : 0.0;
        if (bestDamage > damage) {
            shiftClick(minecraft, container, bestSword);
            return true;
        }
        for (int i = 0; i < 4; i++) {
            int slot = ItemUtil.findArmorInventorySlot(i, true);
            double protection = slot != -1
                    ? ItemUtil.getArmorProtection(minecraft.thePlayer.inventory.getStackInSlot(slot))
                    : 0.0;
            if (bestArmorProtection[i] > protection) {
                shiftClick(minecraft, container, bestArmorSlots[i]);
                return true;
            }
        }
        int pickaxeSlot = ItemUtil.findInventorySlot("pickaxe", 0, true);
        float pickaxeEfficiency = pickaxeSlot != -1
                ? ItemUtil.getToolEfficiency(minecraft.thePlayer.inventory.getStackInSlot(pickaxeSlot))
                : 1.0F;
        if (bestPickaxeEfficiency > pickaxeEfficiency) {
            shiftClick(minecraft, container, bestPickaxeSlot);
            return true;
        }
        int shovelSlot = ItemUtil.findInventorySlot("shovel", 0, true);
        float shovelEfficiency = shovelSlot != -1
                ? ItemUtil.getToolEfficiency(minecraft.thePlayer.inventory.getStackInSlot(shovelSlot))
                : 1.0F;
        if (bestShovelEfficiency > shovelEfficiency) {
            shiftClick(minecraft, container, bestShovelSlot);
            return true;
        }
        int axeSlot = ItemUtil.findInventorySlot("axe", 0, true);
        float axeEfficiency = axeSlot != -1
                ? ItemUtil.getToolEfficiency(minecraft.thePlayer.inventory.getStackInSlot(axeSlot))
                : 1.0F;
        if (bestAxeEfficiency > axeEfficiency) {
            shiftClick(minecraft, container, bestAxeSlot);
            return true;
        }
        int bowSlot = ItemUtil.findBowInventorySlot(0, true);
        double bowDamage = bowSlot != -1
                ? ItemUtil.getBowAttackBonus(minecraft.thePlayer.inventory.getStackInSlot(bowSlot))
                : 0.0;
        if (bestBowDamage > bowDamage) {
            shiftClick(minecraft, container, bestBow);
            return true;
        }
        return false;
    }

    private boolean isValidGameMode(Minecraft minecraft) {
        if (minecraft.playerController == null) {
            return false;
        }
        GameType gameType = minecraft.playerController.getCurrentGameType();
        return gameType == GameType.SURVIVAL || gameType == GameType.ADVENTURE;
    }

    private boolean isMoreArmor(ItemStack stack) {
        if (stack == null || !moreArmor.getValue() || !(stack.getItem() instanceof ItemArmor armor)) {
            return false;
        }
        ItemArmor.ArmorMaterial material = armor.getArmorMaterial();
        return material == ItemArmor.ArmorMaterial.DIAMOND
                || material == ItemArmor.ArmorMaterial.IRON && stack.isItemEnchanted();
    }

    private boolean isMoreSword(ItemStack stack) {
        if (stack == null || !moreSword.getValue() || !(stack.getItem() instanceof ItemSword sword)) {
            return false;
        }
        if (sword.getToolMaterial() == Item.ToolMaterial.EMERALD) {
            return true;
        }
        if (EnchantmentHelper.getEnchantmentLevel(Enchantment.fireAspect.effectId, stack) != 0) {
            return true;
        }
        return sword.getToolMaterial() == Item.ToolMaterial.IRON && stack.isItemEnchanted();
    }

    /**
     * V1 kept blocks, projectiles and arrows while no inventory manager supplied
     * them. V2 has no such manager, so those supplies are always wanted.
     */
    private boolean isWantedSupply(Minecraft minecraft, ItemStack stack) {
        if (stack == null) {
            return false;
        }
        if (ItemUtil.isSupplyBlock(stack)) {
            return true;
        }
        if (stack.getItem() instanceof ItemEgg || stack.getItem() instanceof ItemSnowball) {
            return true;
        }
        if (stack.getItem() instanceof ItemFishingRod) {
            return projectileCount(minecraft) == 0;
        }
        return stack.getItem() == Items.arrow;
    }

    private static int projectileCount(Minecraft minecraft) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = minecraft.thePlayer.inventory.getStackInSlot(i);
            if (stack == null) {
                continue;
            }
            if (stack.getItem() instanceof ItemEgg || stack.getItem() instanceof ItemSnowball) {
                count += stack.stackSize;
            }
        }
        return count;
    }

    private static void shiftClick(Minecraft minecraft, Container container, int slotId) {
        minecraft.playerController.windowClick(container.windowId, slotId, 0, 1, minecraft.thePlayer);
    }

    @EventTarget
    public void onWindowClick(WindowClickEvent event) {
        if (isOperational()) {
            clickDelay = RandomUtils.nextInt(minDelay.getValue() + 1, maxDelay.getValue() + 2);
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
        clickDelay = 0;
        openWait = 0;
        inChest = false;
        warnedFull = false;
    }
}
