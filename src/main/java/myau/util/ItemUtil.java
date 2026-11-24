package myau.util;

import com.google.common.collect.Multimap;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.init.Items;
import net.minecraft.item.ItemAppleGold;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemEgg;
import net.minecraft.item.ItemEnderPearl;
import net.minecraft.item.ItemEnchantedBook;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemMonsterPlacer;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSnowball;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemTool;
import net.minecraft.item.Item;
import net.minecraft.potion.PotionEffect;

public final class ItemUtil {
    private static final Set<Integer> SPECIAL_POTION_IDS =
            Set.of(1, 3, 5, 6, 8, 10, 11, 12, 14, 21, 22);
    public static boolean isCombatWeapon(ItemStack stack) {
        if (stack == null)
            return false;
        if (stack.getItem() instanceof ItemSword)
            return true;
        if (stack.getItem() instanceof ItemEnchantedBook)
            return false;
        if (EnchantmentHelper.getEnchantments(stack).containsKey(19))
            return true;
        if (stack.hasTagCompound() && stack.getTagCompound().hasKey("ExtraAttributes")) {
            long id = stack.getTagCompound().getCompoundTag("ExtraAttributes").getLong("UHCid");
            if (id == 50006L || id == 50009L)
                return true;
        }
        return stack.hasTagCompound() && stack.getTagCompound().hasKey("HideFlags")
                && stack.getItem() instanceof ItemSpade
                && ((ItemSpade) stack.getItem()).getToolMaterial() == Item.ToolMaterial.EMERALD;
    }

    public static boolean isTool(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemTool;
    }
    public static boolean isBlock(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemBlock;
    }

    /** Building blocks that inventory and looting modules treat as supplies. */
    public static boolean isSupplyBlock(ItemStack stack) {
        return stack != null && stack.stackSize >= 1 && stack.getItem() instanceof ItemBlock itemBlock
                && !BlockUtil.isInteractable(itemBlock.getBlock())
                && BlockUtil.isSolid(itemBlock.getBlock());
    }

    public static boolean isProjectile(ItemStack stack) {
        return stack != null && stack.stackSize >= 1
                && (stack.getItem() instanceof ItemEgg || stack.getItem() instanceof ItemSnowball);
    }
    public static boolean isBow(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemBow;
    }

    public static float getToolEfficiency(ItemStack itemStack, Block block) {
        float efficiency = 1.0f;
        if (itemStack != null) {
            efficiency = itemStack.canHarvestBlock(block) || !(itemStack.getItem() instanceof ItemPickaxe)
                    ? itemStack.getStrVsBlock(block)
                    : 1.0f;
            if (itemStack.getItem() instanceof ItemTool) {
                int enchantLevel;
                if (efficiency > 1.0f
                        && (enchantLevel = EnchantmentHelper.getEnchantmentLevel(
                                    Enchantment.efficiency.effectId, itemStack))
                                > 0) {
                    efficiency += (float) (enchantLevel * enchantLevel + 1);
                }
            }
        }
        return efficiency;
    }

    public static int findInventorySlot(ItemStack[] inventory, int currentSlot, Block block) {
        ItemStack currentItem = inventory[currentSlot];
        int bestSlot = currentSlot;
        float bestStrength = getToolEfficiency(currentItem, block);
        for (int i = 0; i < 9; ++i) {
            ItemStack itemStack = inventory[i];
            if (itemStack == null)
                continue;
            float strength = getToolEfficiency(itemStack, block);
            if (!(strength > bestStrength))
                continue;
            bestSlot = i;
            bestStrength = strength;
        }
        return bestSlot;
    }

    /** Items outside the non-combat consumables that a looting filter may skip. */
    public static boolean isNotSpecialItem(ItemStack itemStack) {
        if (itemStack == null) {
            return false;
        }
        Item item = itemStack.getItem();
        if (item instanceof ItemPotion potion) {
            return potion.getEffects(itemStack).stream()
                    .map(PotionEffect::getPotionID)
                    .noneMatch(SPECIAL_POTION_IDS::contains);
        }
        if (item instanceof ItemEnderPearl) return false;
        if (item instanceof ItemFood && item != Items.spider_eye) return false;
        if (item instanceof ItemMonsterPlacer) return false;
        return item != Items.nether_star;
    }

    public static double getAttackBonus(ItemStack itemStack) {
        if (itemStack == null) {
            return 0.0;
        }
        double attackBonus = 0.0;
        Multimap<String, AttributeModifier> modifiers = itemStack.getAttributeModifiers();
        for (String attributeName : modifiers.keySet()) {
            if (!attributeName.equals("generic.attackDamage")) continue;
            for (AttributeModifier modifier : modifiers.get(attributeName)) {
                attackBonus += modifier.getAmount();
                break;
            }
            break;
        }
        if (itemStack.isItemEnchanted()) {
            attackBonus += EnchantmentHelper.getEnchantmentLevel(Enchantment.fireAspect.effectId, itemStack);
            attackBonus += EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, itemStack) * 1.25;
        }
        return attackBonus;
    }

    public static float getToolEfficiency(ItemStack itemStack) {
        float efficiency = 1.0f;
        if (itemStack != null && itemStack.getItem() instanceof ItemTool tool) {
            efficiency = tool.getToolMaterial().getEfficiencyOnProperMaterial();
            int enchantLevel;
            if (efficiency > 1.0f
                    && (enchantLevel = EnchantmentHelper.getEnchantmentLevel(
                                Enchantment.efficiency.effectId, itemStack))
                            > 0) {
                efficiency += (float) (enchantLevel * enchantLevel + 1);
            }
        }
        return efficiency;
    }

    public static double getArmorProtection(ItemStack itemStack) {
        double protection = 0.0;
        if (itemStack != null && itemStack.getItem() instanceof ItemArmor armor) {
            protection = armor.damageReduceAmount;
            if (itemStack.isItemEnchanted()) {
                protection += EnchantmentHelper.getEnchantmentLevel(
                                Enchantment.protection.effectId, itemStack)
                        * 0.8;
                protection += EnchantmentHelper.getEnchantmentLevel(
                                Enchantment.featherFalling.effectId, itemStack)
                        * 0.05;
                protection += EnchantmentHelper.getEnchantmentLevel(
                                Enchantment.projectileProtection.effectId, itemStack)
                        * 0.01;
            }
        }
        return protection;
    }

    public static double getBowAttackBonus(ItemStack itemStack) {
        double attackBonus = 0.0;
        if (itemStack != null && itemStack.getItem() instanceof ItemBow) {
            attackBonus = 2;
            if (itemStack.isItemEnchanted()) {
                int power = EnchantmentHelper.getEnchantmentLevel(Enchantment.power.effectId, itemStack);
                if (power > 0) {
                    attackBonus += (power + 1) * 0.25;
                }
                attackBonus += EnchantmentHelper.getEnchantmentLevel(Enchantment.flame.effectId, itemStack) * 0.25;
                attackBonus += EnchantmentHelper.getEnchantmentLevel(Enchantment.infinity.effectId, itemStack) * 0.05;
            }
        }
        return attackBonus;
    }

    public static int findSwordInInventorySlot(int startSlot, boolean checkDurability) {
        int bestSlot = -1;
        double bestAttackBonus = 0.0;
        if (startSlot < 0) return bestSlot;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return bestSlot;
        for (int i = 0; i < 36; ++i) {
            int currentSlot = (startSlot + i) % 36;
            ItemStack itemStack = minecraft.thePlayer.inventory.getStackInSlot(currentSlot);
            if (itemStack == null || !(itemStack.getItem() instanceof ItemSword)) continue;
            if (checkDurability && itemStack.isItemDamaged()
                    && itemStack.getMaxDamage() - itemStack.getItemDamage() < 30) {
                continue;
            }
            double attackBonus = getAttackBonus(itemStack);
            if (attackBonus > bestAttackBonus) {
                bestSlot = currentSlot;
                bestAttackBonus = attackBonus;
            }
        }
        return bestSlot;
    }

    public static int findBowInventorySlot(int startSlot, boolean checkDurability) {
        int bestSlot = -1;
        double bestAttackBonus = 0.0;
        if (startSlot < 0) return bestSlot;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return bestSlot;
        for (int i = 0; i < 36; ++i) {
            int currentSlot = (startSlot + i) % 36;
            ItemStack itemStack = minecraft.thePlayer.inventory.getStackInSlot(currentSlot);
            if (itemStack == null || !(itemStack.getItem() instanceof ItemBow)) continue;
            if (checkDurability && itemStack.isItemDamaged()
                    && itemStack.getMaxDamage() - itemStack.getItemDamage() < 30) {
                continue;
            }
            double attackBonus = getBowAttackBonus(itemStack);
            if (attackBonus > bestAttackBonus) {
                bestSlot = currentSlot;
                bestAttackBonus = attackBonus;
            }
        }
        return bestSlot;
    }

    public static int findInventorySlot(String toolClass, int startSlot, boolean checkDurability) {
        int bestSlot = -1;
        float bestEfficiency = 1.0f;
        if (startSlot < 0) return bestSlot;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return bestSlot;
        for (int i = 0; i < 36; ++i) {
            int currentSlot = (startSlot + i) % 36;
            ItemStack itemStack = minecraft.thePlayer.inventory.getStackInSlot(currentSlot);
            if (itemStack == null || !matchesToolClass(itemStack.getItem(), toolClass)) continue;
            if (checkDurability && itemStack.isItemDamaged()
                    && itemStack.getMaxDamage() - itemStack.getItemDamage() < 30) {
                continue;
            }
            float efficiency = getToolEfficiency(itemStack);
            if (efficiency > bestEfficiency) {
                bestSlot = currentSlot;
                bestEfficiency = efficiency;
            }
        }
        return bestSlot;
    }

    private static boolean matchesToolClass(Item item, String toolClass) {
        return switch (toolClass) {
            case "pickaxe" -> item instanceof ItemPickaxe;
            case "shovel" -> item instanceof ItemSpade;
            case "axe" -> item instanceof ItemAxe;
            default -> false;
        };
    }

    public static int findArmorInventorySlot(int armorType, boolean checkDurability) {
        int bestSlot = -1;
        double bestProtection = 0.0;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return bestSlot;
        for (int i = 0; i < 40; ++i) {
            ItemStack itemStack = minecraft.thePlayer.inventory.getStackInSlot(i);
            if (itemStack == null || !(itemStack.getItem() instanceof ItemArmor armor)) continue;
            if (armor.armorType != armorType) continue;
            if (checkDurability && itemStack.isItemDamaged()
                    && itemStack.getMaxDamage() - itemStack.getItemDamage() < 30) {
                continue;
            }
            double protection = getArmorProtection(itemStack);
            if (protection >= bestProtection) {
                bestSlot = i;
                bestProtection = protection;
            }
        }
        return bestSlot;
    }

    /** Starting at startSlot, the fullest matching stack in the 36-slot inventory. */
    public static int findInventorySlot(int startSlot, ItemType itemType) {
        int bestSlot = -1;
        int maxStackSize = 0;
        if (startSlot < 0) startSlot = 0;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return bestSlot;
        for (int i = 0; i < 36; ++i) {
            int currentSlot = (startSlot + i) % 36;
            ItemStack itemStack = minecraft.thePlayer.inventory.getStackInSlot(currentSlot);
            if (itemStack == null || !itemType.contains(itemStack)) continue;
            if (maxStackSize >= itemStack.stackSize) continue;
            bestSlot = currentSlot;
            maxStackSize = itemStack.stackSize;
        }
        return bestSlot;
    }

    /** Total number of matching items across the 36-slot inventory. */
    public static int findInventorySlot(ItemType itemType) {
        int stackSize = 0;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return stackSize;
        for (int i = 0; i < 36; ++i) {
            ItemStack itemStack = minecraft.thePlayer.inventory.getStackInSlot(i);
            if (itemStack == null || !itemType.contains(itemStack)) continue;
            stackSize += itemStack.stackSize;
        }
        return stackSize;
    }

    public enum ItemType {
        Block {
            public boolean contains(ItemStack itemStack) {
                return isSupplyBlock(itemStack);
            }
        },
        Projectile {
            public boolean contains(ItemStack itemStack) {
                return isProjectile(itemStack);
            }
        },
        FishRod {
            public boolean contains(ItemStack itemStack) {
                return itemStack.getItem() instanceof ItemFishingRod;
            }
        },
        GoldApple {
            public boolean contains(ItemStack itemStack) {
                return itemStack.getItem() instanceof ItemAppleGold;
            }
        },
        Arrow {
            public boolean contains(ItemStack itemStack) {
                return itemStack.getItem() == Items.arrow;
            }
        };

        public abstract boolean contains(ItemStack itemStack);
    }
}
