package myau.argentum.render.entity.instancing;

import myau.argentum.render.terrain.ArgentumWorldRenderer;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnchantmentTableRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.util.ResourceLocation;
import org.embeddedt.embeddium.impl.gl.device.CommandList;
import org.lwjgl.opengl.GL11;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import myau.argentum.api.render.instancing.InstanceDrawTarget;
import org.joml.Vector4f;

import java.util.ArrayDeque;

public final class EntityInstancing {
    private final ModelInstancer backend;
    private final ArrayDeque<EntityCapture> captures = new ArrayDeque<>();
    private final DeferredNameTags nameTags = new DeferredNameTags();
    private final Matrix4f arrowMatrix = new Matrix4f();
    private final Vector4f arrowColor = new Vector4f(1.0F);
    private final Vector4f arrowOverlayColor = new Vector4f(0.0F);

    private EntityCapture activeCapture;
    private int entityCount;
    private int playerCount;
    private int instanceCount;
    private int drawCount;
    private int textureCount;
    private String inactiveReason = "waiting";

    public EntityInstancing(ModelInstancer backend) {
        this.backend = backend;
    }

    private boolean overlayPassDetected;
    private int layerDepth;
    private int displayEntityDepth;

    public boolean overlayPassDetected() {
        return this.overlayPassDetected;
    }

    public void noteOverlayPass() {
        this.overlayPassDetected = true;
    }

    private boolean itemLayerPassDetected;

    /** Whether some mod splits an item's layers across separate draws, learned the first time we see it happen. */
    boolean itemLayerPassDetected() {
        return this.itemLayerPassDetected;
    }

    void noteItemLayerPass() {
        this.itemLayerPassDetected = true;
    }

    public static EntityInstancing current() {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getMinecraft();
        ArgentumWorldRenderer renderer = client == null || client.renderGlobal == null ? null : client.renderGlobal.getArgentumTerrain();
        return renderer == null ? null : renderer.getEntityInstancing();
    }

    public boolean beginBatch(boolean enabled, InstanceDrawTarget target) {
        this.resetCaptures();
        this.nameTags.clear();
        this.entityCount = 0;
        this.playerCount = 0;
        this.instanceCount = 0;
        this.drawCount = 0;
        this.textureCount = 0;
        if (!enabled) {
            this.inactiveReason = "disabled by config";
            return false;
        }
        if (!this.backend.beginBatch(target)) {
            this.inactiveReason = "unsupported";
            return false;
        }
        return true;
    }


    // like beginBatch(), but keeps the frame's name tags and counts
    public boolean resumeBatch(boolean enabled, InstanceDrawTarget target) {
        this.resetCaptures();
        return enabled && this.backend.beginBatch(target);
    }

    public boolean isBatchActive() {
        return this.displayEntityDepth == 0 && this.backend.isBatchActive();
    }

    public boolean usesStandardAttributes() {
        return this.backend.usesStandardAttributes();
    }

    public boolean isShadowPass() {
        return this.backend.isShadowPass();
    }

    public void setShadowPass(boolean shadowPass) {
        this.backend.setShadowPass(shadowPass);
    }

    private int idOf(Entity entity) {
        return this.usesStandardAttributes() ? EntityList.getEntityID(entity) : 0;
    }

    public EntityCapture beginEntity(Entity entity, ModelBase model, ResourceLocation texture, boolean player, boolean preserveFixedFunction,
            int packedLight, float effectTime, float overlayRed, float overlayGreen, float overlayBlue,
            float overlayAlpha) {
        if (!this.isBatchActive() || model == null || texture == null || this.activeCapture != null) {
            return null;
        }
        EntityCapture capture = this.acquire();
        capture.beginEntity(model, texture, player, preserveFixedFunction, packedLight, effectTime,
                overlayRed, overlayGreen, overlayBlue, overlayAlpha, this.idOf(entity)
        );
        return capture;
    }

    public InstanceRenderPass passFor(TileEntitySpecialRenderer<?> renderer) {
        return renderer == null ? null : bePass(renderer);
    }

    public EntityCapture beginBlockEntity(TileEntity blockEntity, InstanceRenderPass pass, int packedLight) {
        if (!this.isBatchActive()) {
            return null;
        }
        EntityCapture capture = this.acquire();
        capture.beginBlockEntity(blockEntityPass(pass), packedLight, this.usesStandardAttributes()
                ? Block.getIdFromBlock(blockEntity.getBlockType()) << 4 | blockEntity.getBlockMetadata() & 15 : 0);
        return capture;
    }

    public EntityCapture beginItemEntity(EntityItem entity, IBakedModel model, int packedLight) {
        if (!this.isBatchActive() || entity.getEntityItem() == null || this.activeCapture != null
                || !this.backend.supportsItem(model, entity.getEntityItem())
                || this.itemLayerPassDetected && this.backend.isLayeredItem(model)) {
            return null;
        }
        EntityCapture capture = this.acquire();
        capture.beginItem(entity, packedLight, this.idOf(entity));
        return capture;
    }

    public void beginDisplayEntity() {
        this.displayEntityDepth++;
    }

    public void endDisplayEntity() {
        this.displayEntityDepth--;
    }

    public void beginLayerRender() {
        this.layerDepth++;
    }

    public void endLayerRender() {
        this.layerDepth--;
    }

    public boolean recordArrow(EntityArrow arrow, double x, double y, double z, float tickDelta,
            ResourceLocation texture, int packedLight) {
        if (this.activeCapture != null && this.activeCapture.isModelActive()) {
            return this.activeCapture.recordArrow(arrow, x, y, z, tickDelta, texture);
        }
        // A layer renders its arrows at the origin and puts the placement in the matrix stack instead. Without a
        // capture tracking that stack there is nothing here to place them by, and the identity matrix below would
        // drop them at the camera entity's feet, so leave those to the fixed function pipeline.
        if (this.layerDepth > 0) {
            return false;
        }
        if (!this.isBatchActive()) {
            return false;
        }
        this.transformArrow(this.arrowMatrix.identity(), arrow, x, y, z, tickDelta);
        if (!this.backend.submit(this.backend.arrow(), texture, InstanceRenderPass.CULL_BACK, this.arrowMatrix,
                packedLight, this.arrowColor, arrow.ticksExisted + tickDelta, this.arrowOverlayColor, null,
                InstanceKind.ENTITY, this.idOf(arrow))) {
            return false;
        }
        this.entityCount++;
        return true;
    }

    void transformArrow(Matrix4f matrix, EntityArrow arrow, double x, double y, double z, float tickDelta) {
        matrix.translate((float)x, (float)y, (float)z)
                .rotateY((float)Math.toRadians(arrow.prevRotationYaw + (arrow.rotationYaw - arrow.prevRotationYaw) * tickDelta - 90.0F))
                .rotateZ((float)Math.toRadians(arrow.prevRotationPitch + (arrow.rotationPitch - arrow.prevRotationPitch) * tickDelta));
        float shake = arrow.arrowShake - tickDelta;
        if (shake > 0.0F) {
            matrix.rotateZ((float)Math.toRadians(-(float)Math.sin(shake * 3.0F) * shake));
        }
        matrix.rotateX((float)Math.toRadians(45.0F)).scale(0.05625F).translate(-4.0F, 0.0F, 0.0F);
    }

    public void flush(CommandList commandList, Matrix4fc modelView) {
        ModelInstancer.BatchStats stats = this.backend.flush(commandList, modelView);
        this.instanceCount += stats.instances();
        this.drawCount += stats.draws();
        this.textureCount += stats.textures();
        this.inactiveReason = null;
    }

    public void renderNameTags() {
        this.nameTags.render();
    }

    public void discardBatch() {
        this.resetCaptures();
        this.nameTags.clear();
        this.backend.discardBatch();
    }

    public String getDebugString() {
        // only the debug overlay ever reads this, so it is not worth formatting every flush
        if (this.inactiveReason != null) {
            return "Entity instancing: " + this.inactiveReason;
        }
        return "Entity instancing: %d entities (%d players) | %d parts | %d draws | %d textures".formatted(
                this.entityCount, this.playerCount, this.instanceCount, this.drawCount, this.textureCount
        );
    }

    ModelInstancer backend() {
        return this.backend;
    }

    EntityCapture activeCapture() {
        return this.activeCapture;
    }

    DeferredNameTags nameTags() {
        return this.nameTags;
    }

    void finish(EntityCapture capture) {
        if (capture != this.activeCapture) {
            return;
        }
        this.activeCapture = capture.previous();
        if (capture.recorded()) {
            this.entityCount++;
            if (capture.isPlayer()) {
                this.playerCount++;
            }
        }
        capture.markFinished();
    }

    void release(EntityCapture capture) {
        this.finish(capture);
        capture.markReleased();
        this.captures.addFirst(capture);
    }

    private EntityCapture acquire() {
        EntityCapture capture = this.captures.pollFirst();
        if (capture == null) {
            capture = new EntityCapture(this);
        }
        capture.open(this.activeCapture);
        this.activeCapture = capture;
        return capture;
    }

    private void resetCaptures() {
        while (this.activeCapture != null) {
            EntityCapture capture = this.activeCapture;
            this.activeCapture = capture.previous();
            capture.markReleased();
            this.captures.addFirst(capture);
        }
    }

    public static int packedLight(Entity entity, float tickDelta) {
        return entity.isBurning() ? 0xF000F0 : entity.getBrightnessForRender(tickDelta);
    }

    // block entity renderers inherit whatever culling the caller left behind, so the batch has to
    // replay the same state instead of assuming the renderer's nominal pass
    private static InstanceRenderPass blockEntityPass(InstanceRenderPass pass) {
        if (pass != InstanceRenderPass.CULL_BACK) {
            return pass;
        }
        if (!GlStateManager.isCullEnabled()) {
            return InstanceRenderPass.NO_CULL;
        }
        return GlStateManager.getCullFace() == GL11.GL_FRONT
                ? InstanceRenderPass.CULL_FRONT : InstanceRenderPass.CULL_BACK;
    }

    // a renderer that draws anything other than model parts has its ffp calls swallowed
    static InstanceRenderPass bePass(TileEntitySpecialRenderer<?> renderer) {
        Class<?> type = renderer.getClass();
        if (type == TileEntitySkullRenderer.class) {
            // skull outer layers are drawn double sided
            return InstanceRenderPass.NO_CULL;
        }
        return type == TileEntityChestRenderer.class
                || type == TileEntityEnderChestRenderer.class
                || type == TileEntityBannerRenderer.class
                || type == TileEntityEnchantmentTableRenderer.class
                ? InstanceRenderPass.CULL_BACK : null;
    }
}
