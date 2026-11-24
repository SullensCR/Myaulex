package myau.argentum.render.entity.instancing;


import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import net.minecraft.client.renderer.entity.layers.LayerCape;
import net.minecraft.client.renderer.entity.layers.LayerCreeperCharge;
import net.minecraft.client.renderer.entity.layers.LayerDeadmau5Head;
import net.minecraft.client.renderer.entity.layers.LayerHeldItem;
import net.minecraft.client.renderer.entity.layers.LayerEnderDragonEyes;
import net.minecraft.client.renderer.entity.layers.LayerEndermanEyes;
import net.minecraft.client.renderer.entity.layers.LayerHeldBlock;
import net.minecraft.client.renderer.entity.layers.LayerIronGolemFlower;
import net.minecraft.client.renderer.entity.layers.LayerSpiderEyes;
import net.minecraft.client.renderer.entity.layers.LayerSaddle;
import net.minecraft.client.renderer.entity.layers.LayerMooshroomMushroom;
import net.minecraft.client.renderer.entity.layers.LayerSheepWool;
import net.minecraft.client.renderer.entity.layers.LayerSlimeGel;
import net.minecraft.client.renderer.entity.layers.LayerSnowmanHead;
import net.minecraft.client.renderer.entity.layers.LayerArrow;
import net.minecraft.client.renderer.entity.layers.LayerHeldItemWitch;
import net.minecraft.client.renderer.entity.layers.LayerCustomHead;
import net.minecraft.client.renderer.entity.layers.LayerWolfCollar;
import net.minecraft.client.renderer.entity.layers.LayerWitherAura;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;

final class EntityLayerSupport {
    private EntityLayerSupport() {
    }

    static InstanceRenderPass pass(Object layer, EntityLivingBase entity) {
        if (layer instanceof LayerEnderDragonEyes
                || layer instanceof LayerEndermanEyes
                || layer instanceof LayerSpiderEyes) {
            return InstanceRenderPass.EMISSIVE;
        }
        if (layer instanceof LayerCreeperCharge) {
            return InstanceRenderPass.CREEPER_CHARGE;
        }
        if (layer instanceof LayerWitherAura) {
            return InstanceRenderPass.WITHER_CHARGE;
        }
        if (layer instanceof LayerSlimeGel) {
            return InstanceRenderPass.TRANSLUCENT;
        }
        if (layer instanceof LayerMooshroomMushroom) {
            return InstanceRenderPass.CULL_FRONT;
        }
        if (layer instanceof LayerArrow) {
            return InstanceRenderPass.NO_CULL;
        }
        if (layer instanceof LayerArmorBase) {
            return InstanceRenderPass.NORMAL;
        }
        return layer instanceof LayerCape
                || layer instanceof LayerDeadmau5Head
                || layer instanceof LayerHeldBlock
                || layer instanceof LayerIronGolemFlower
                || layer instanceof LayerSaddle
                || layer instanceof LayerSheepWool
                || layer instanceof LayerSnowmanHead
                || layer instanceof LayerWolfCollar
                || layer instanceof LayerCustomHead
                || layer instanceof LayerHeldItem && supportsHeldItem(entity)
                || layer instanceof LayerHeldItemWitch && supportsHeldItem(entity)
                ? InstanceRenderPass.NORMAL : null;
    }

    private static boolean supportsHeldItem(EntityLivingBase entity) {
        ItemStack item = entity.getHeldItem();
        return item != null;
    }
}
