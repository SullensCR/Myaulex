package net.minecraft.client.renderer.entity.layers;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;

public class LayerHeldItem implements LayerRenderer<EntityLivingBase>
{
    private final RendererLivingEntity<?> livingEntityRenderer;

    public LayerHeldItem(RendererLivingEntity<?> livingEntityRendererIn)
    {
        this.livingEntityRenderer = livingEntityRendererIn;
    }

    public void doRenderLayer(EntityLivingBase entitylivingbaseIn, float p_177141_2_, float p_177141_3_, float partialTicks, float p_177141_5_, float p_177141_6_, float p_177141_7_, float scale)
    {
        ItemStack itemstack = entitylivingbaseIn instanceof EntityPlayer player
                ? myau.Myau.renderHeldItem(player) : entitylivingbaseIn.getHeldItem();

        if (itemstack != null)
        {
            GlStateManager.pushMatrix();

            if (this.livingEntityRenderer.getMainModel().isChild)
            {
                float f = 0.5F;
                GlStateManager.translate(0.0F, 0.625F, 0.0F);
                GlStateManager.rotate(-20.0F, -1.0F, 0.0F, 0.0F);
                GlStateManager.scale(f, f, f);
            }

            ((ModelBiped)this.livingEntityRenderer.getMainModel()).postRenderArm(0.0625F);
            GlStateManager.translate(-0.0625F, 0.4375F, 0.0625F);

            if (entitylivingbaseIn instanceof EntityPlayer && ((EntityPlayer)entitylivingbaseIn).fishEntity != null)
            {
                itemstack = new ItemStack(Items.fishing_rod, 0);
            }

            Item item = itemstack.getItem();
            Minecraft minecraft = Minecraft.getMinecraft();

            if (item instanceof ItemBlock && Block.getBlockFromItem(item).getRenderType() == 2)
            {
                GlStateManager.translate(0.0F, 0.1875F, -0.3125F);
                GlStateManager.rotate(20.0F, 1.0F, 0.0F, 0.0F);
                GlStateManager.rotate(45.0F, 0.0F, 1.0F, 0.0F);
                float f1 = 0.375F;
                GlStateManager.scale(-f1, -f1, f1);
            }

            if (entitylivingbaseIn.isSneaking())
            {
                GlStateManager.translate(0.0F, 0.203125F, 0.0F);
            }

            boolean legacyBlockingSword = entitylivingbaseIn instanceof EntityPlayer
                    && item instanceof ItemSword && (((EntityPlayer)entitylivingbaseIn).isBlocking()
                            || myau.Myau.forceVisualBlock(entitylivingbaseIn, itemstack));
            if (legacyBlockingSword)
            {
                this.transformLegacyBlockingSword();
                // The legacy negative Y scale reverses winding; RenderItem restores back-face culling.
                GlStateManager.cullFace(1028);
            }

            minecraft.getItemRenderer().renderItem(entitylivingbaseIn, itemstack, legacyBlockingSword
                    ? ItemCameraTransforms.TransformType.NONE : ItemCameraTransforms.TransformType.THIRD_PERSON);
            GlStateManager.popMatrix();
        }
    }

    private void transformLegacyBlockingSword()
    {
        // 1.7.10 RenderPlayer full-3D blocking branch, followed by ItemRenderer's icon transform.
        GlStateManager.translate(0.05F, 0.0F, -0.1F);
        GlStateManager.rotate(-50.0F, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(-10.0F, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate(-60.0F, 0.0F, 0.0F, 1.0F);
        GlStateManager.translate(0.0F, 0.1875F, 0.0F);
        GlStateManager.scale(0.625F, -0.625F, 0.625F);
        GlStateManager.rotate(-100.0F, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate(45.0F, 0.0F, 1.0F, 0.0F);
        GlStateManager.translate(0.0F, -0.3F, 0.0F);
        GlStateManager.scale(1.5F, 1.5F, 1.5F);
        GlStateManager.rotate(50.0F, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(335.0F, 0.0F, 0.0F, 1.0F);
        GlStateManager.translate(-0.9375F, -0.0625F, 0.0F);
        // Convert 1.8's centered generated mesh to 1.7's [0,1] icon with depth [-1/16,0].
        GlStateManager.translate(0.5F, 0.5F, -0.03125F);
        // 1.7's icon U runs right-to-left; turn the centered 1.8 mesh to match.
        GlStateManager.rotate(180.0F, 0.0F, 1.0F, 0.0F);
    }

    public boolean shouldCombineTextures()
    {
        return false;
    }
}
