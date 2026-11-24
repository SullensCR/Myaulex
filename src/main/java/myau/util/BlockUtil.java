package myau.util;

import net.minecraft.util.BlockPos;

import net.minecraft.block.*;
import net.minecraft.block.material.Material;

public final class BlockUtil {
    public static boolean isInteractable(Block block) {
        if (block instanceof BlockContainer)
            return true;
        if (block instanceof BlockWorkbench)
            return true;
        if (block instanceof BlockAnvil)
            return true;
        if (block instanceof BlockBed)
            return true;
        if (block instanceof BlockDoor) {
            if (block.getMaterial() != Material.iron)
                return true;
        }
        if (block instanceof BlockTrapDoor)
            return true;
        if (block instanceof BlockFenceGate)
            return true;
        if (block instanceof BlockFence)
            return true;
        if (block instanceof BlockButton)
            return true;
        if (block instanceof BlockLever)
            return true;
        return block instanceof BlockJukebox;
    }
    public static boolean isReplaceable(BlockPos blockPos) {
        return BlockUtil.isReplaceable(net.minecraft.client.Minecraft.getMinecraft().theWorld.getBlockState(blockPos).getBlock());
    }

    public static boolean isReplaceable(Block block) {
        if (!block.getMaterial().isReplaceable()) return false;
        if (!(block instanceof BlockSnow)) return true;
        return !(block.getBlockBoundsMaxY() > 0.125);
    }

    /** Building blocks worth carrying, excluding partial, thin and interactive blocks. */
    public static boolean isSolid(Block block) {
        if (block instanceof BlockStairs) return false;
        if (block instanceof BlockSlab) return false;
        if (block instanceof BlockEndPortalFrame) return false;
        if (block instanceof BlockEndPortal) return false;
        if (block instanceof BlockVine) return false;
        if (block instanceof BlockPumpkin) return false;
        if (block instanceof BlockCactus) return false;
        if (block instanceof BlockBush) return false;
        if (block instanceof BlockFalling) return false;
        if (block instanceof BlockWeb) return false;
        if (block instanceof BlockPane) return false;
        if (block instanceof BlockCarpet) return false;
        if (block instanceof BlockSnow) return false;
        if (block instanceof BlockFence) return false;
        if (block instanceof BlockFenceGate) return false;
        if (block instanceof BlockWall) return false;
        if (block instanceof BlockLadder) return false;
        if (block instanceof BlockTorch) return false;
        if (block instanceof BlockRedstoneWire) return false;
        if (block instanceof BlockRedstoneDiode) return false;
        if (block instanceof BlockBasePressurePlate) return false;
        if (block instanceof BlockTripWire) return false;
        if (block instanceof BlockTripWireHook) return false;
        if (block instanceof BlockRailBase) return false;
        if (block instanceof BlockSlime) return false;
        return !(block instanceof BlockTNT);
    }

    public static boolean isInteractable(BlockPos blockPos) {
        return BlockUtil.isInteractable(net.minecraft.client.Minecraft.getMinecraft().theWorld.getBlockState(blockPos).getBlock());
    }

}
