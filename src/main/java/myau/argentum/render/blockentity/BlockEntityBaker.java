package myau.argentum.render.blockentity;

import myau.argentum.render.terrain.RenderPassConfigurationBuilder;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import myau.argentum.world.cloned.ChunkRenderContext;
import net.minecraft.block.BlockChest;
import net.minecraft.block.BlockSkull;
import net.minecraft.client.model.ModelBanner;
import net.minecraft.client.model.ModelChest;
import net.minecraft.client.model.ModelHumanoidHead;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.model.ModelSign;
import net.minecraft.client.model.ModelSkeletonHead;
import net.minecraft.client.model.ModelLargeChest;
import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.TexturedQuad;
import net.minecraft.client.model.PositionTextureVertex;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.block.model.ItemTransformVec3f;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFacing;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildBuffers;
import org.embeddedt.embeddium.impl.render.chunk.terrain.material.Material;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.ChunkVertexEncoder;
import org.embeddedt.embeddium.impl.util.QuadUtil;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;

/** CPU-only geometry baker. Snapshot pins remain owned by the caller through mesh retirement. */
public final class BlockEntityBaker {
    /** FAILED keeps full native drawing; SUPPRESSED removes the tile from native membership;
     * STATIC_ONLY bakes static parts while the tile stays in native membership for dynamic parts. */
    public enum BakeOutcome { FAILED, SUPPRESSED, STATIC_ONLY }

    private static final float MODEL_SCALE = 0.0625F;
    private static final float SIGN_SCALE = 0.6666667F;
    private static final float TEXT_SCALE = 0.015625F * SIGN_SCALE;
    private static final Vector3f LIGHT_0 = new Vector3f(0.2F, 1.0F, -0.7F).normalize();
    private static final Vector3f LIGHT_1 = new Vector3f(-0.2F, 1.0F, 0.7F).normalize();

    private final Map<String, BakedTextureRegion> regions;
    private final boolean christmas;
    private final ModelChest singleChest = new ModelChest();
    private final ModelChest doubleChest = new ModelLargeChest();
    private final ModelSkeletonHead skull = new ModelSkeletonHead(0, 0, 64, 32);
    private final ModelSkeletonHead humanoidSkull = new ModelHumanoidHead();
    private final ModelSign sign = new ModelSign();
    private final ModelBanner banner = new ModelBanner();
    private final ChunkVertexEncoder.Vertex[] quad = ChunkVertexEncoder.Vertex.uninitializedQuad();
    private final ChunkVertexEncoder.Vertex[] backQuad = ChunkVertexEncoder.Vertex.uninitializedQuad();
    private static final float[][] MAP_CORNERS = { {0, 0, 0, 1}, {1, 0, 1, 1}, {1, 1, 1, 0}, {0, 1, 0, 0} };
    private final Matrix4f transform = new Matrix4f();
    private final Matrix4f partTransform = new Matrix4f();
    private final Matrix4f normalTransform = new Matrix4f();
    private final Matrix4f itemTransform = new Matrix4f();
    private final Matrix4f textTransform = new Matrix4f();
    private final Vector3f position = new Vector3f();
    private final Vector3f normal = new Vector3f();
    private ChunkBuildBuffers buffers;
    private BakedTextureRegion region;
    private Material cutout, solid, decal;
    private int light, localX, localY, localZ;
    private boolean doubleSided;

    public BlockEntityBaker(Map<String, BakedTextureRegion> regions, boolean christmas) {
        this.regions = Map.copyOf(regions);
        this.christmas = christmas;
    }

    /** Returns how far this tile's native renderer can be reduced. */
    public BakeOutcome bake(BakedBlockEntitySnapshot snapshot, ChunkRenderContext context,
                            Map<BakedBlockEntitySnapshot.Position, BakedBlockEntitySnapshot.Value> neighbors,
                            ChunkBuildBuffers buffers) {
        BakedBlockEntitySnapshot.Value value = snapshot.value();
        var state = value.blockState();
        if (state == null || value.rendererClass() == null || value.data() == null) return BakeOutcome.FAILED;
        this.buffers = buffers;
        this.light = context.getCombinedLight(value.position().x(), value.position().y(), value.position().z(), 0);
        this.localX = value.position().x() & 15;
        this.localY = value.position().y() & 15;
        this.localZ = value.position().z() & 15;
        this.doubleSided = false;
        this.transform.identity();
        this.cutout = buffers.getRenderPassConfiguration().getMaterialForRenderType(net.minecraft.util.EnumWorldBlockLayer.CUTOUT);
        this.solid = buffers.getRenderPassConfiguration().getMaterialForRenderType(RenderPassConfigurationBuilder.UNMIPPED_SOLID);
        this.decal = buffers.getRenderPassConfiguration().getMaterialForRenderType(RenderPassConfigurationBuilder.DECAL);

        if (value.rendererClass() == TileEntityChestRenderer.class && value.data() instanceof BakedBlockEntitySnapshot.Chest chest)
            return full(this.chest(value, chest, context, neighbors));
        if (value.rendererClass() == TileEntityEnderChestRenderer.class && value.data() instanceof BakedBlockEntitySnapshot.EnderChest chest)
            return full(this.enderChest(value, chest));
        if (value.rendererClass() == TileEntitySkullRenderer.class && value.data() instanceof BakedBlockEntitySnapshot.Skull skull)
            return full(this.skull(state, skull));
        if (value.rendererClass() == TileEntitySignRenderer.class && value.data() instanceof BakedBlockEntitySnapshot.Sign sign)
            return full(this.sign(state, sign));
        if (value.rendererClass() == TileEntityBannerRenderer.class && value.data() instanceof BakedBlockEntitySnapshot.Banner)
            return this.banner(state) ? BakeOutcome.STATIC_ONLY : BakeOutcome.FAILED;
        return BakeOutcome.FAILED;
    }

    /** Emits a frame and item/map decoration; returns false only when the snapshot has no frame geometry. */
    public boolean bakeFrame(BakedBlockEntitySnapshot snapshot, ChunkRenderContext context, ChunkBuildBuffers buffers,
                             PrimitiveBuiltRenderSectionData data, int originX, int originY, int originZ) {
        BakedBlockEntitySnapshot.Value value = snapshot.value();
        if (!(value.data() instanceof BakedBlockEntitySnapshot.Frame frame) || frame.model() == null) return false;
        this.buffers = buffers;
        this.light = context.getCombinedLight(value.position().x(), value.position().y(), value.position().z(), 0);
        this.localX = this.localY = this.localZ = 0;
        this.cutout = buffers.getRenderPassConfiguration().getMaterialForRenderType(net.minecraft.util.EnumWorldBlockLayer.CUTOUT);
        this.decal = buffers.getRenderPassConfiguration().getMaterialForRenderType(RenderPassConfigurationBuilder.DECAL);
        var hanging = value.position();
        this.transform.identity()
                .translate(hanging.x() - originX + 0.5F, hanging.y() - originY + 0.5F, hanging.z() - originZ + 0.5F)
                .rotateY((float) Math.toRadians(180.0F - frame.yaw()));
        this.partTransform.set(this.transform).translate(-0.5F, -0.5F, -0.5F);
        this.normalTransform.set(this.partTransform);
        this.modelQuads(frame.model(), this.cutout, null, false, data);

        IBakedModel item = frame.item();
        if (item != null) {
            ItemTransformVec3f fixed = item.getItemCameraTransforms().getTransform(ItemCameraTransforms.TransformType.FIXED);
            this.itemTransform.identity().scale(item.isGui3d() ? 1.0F : 2.0F)
                    .translate(fixed.translation.x, fixed.translation.y, fixed.translation.z)
                    .rotateY((float) Math.toRadians(fixed.rotation.y))
                    .rotateX((float) Math.toRadians(fixed.rotation.x))
                    .rotateZ((float) Math.toRadians(fixed.rotation.z))
                    .scale(fixed.scale.x, fixed.scale.y, fixed.scale.z)
                    .scale(0.5F)
                    .translate(-0.5F, -0.5F, -0.5F);
            this.partTransform.set(this.transform).translate(0.0F, 0.0F, 0.4375F)
                    .rotateZ((float) Math.toRadians(frame.rotation() * 45))
                    .scale(0.5F);
            if (frame.reverse()) this.partTransform.rotateY((float) Math.PI);
            this.partTransform.mul(this.itemTransform);
            this.normalTransform.set(this.itemTransform);
            this.modelQuads(item, this.cutout, frame.tints(), this.partTransform.determinant3x3() < 0.0F, data);
        }

        SlotSheet.Entry map = frame.map();
        if (map != null) {
            BakedTextureRegion region = map.region();
            this.partTransform.set(this.transform).translate(0.0F, 0.0F, 0.4375F)
                    .rotateZ((float) Math.toRadians(frame.rotation() % 4 * 90))
                    .rotateZ((float) Math.PI)
                    .scale(0.0078125F)
                    .translate(-64.0F, -64.0F, -1.0F);
            for (int corner = 0; corner < 4; corner++) {
                float[] source = MAP_CORNERS[corner];
                this.partTransform.transformPosition(source[0], source[1], -0.01F, this.position);
                ChunkVertexEncoder.Vertex vertex = this.quad[corner];
                vertex.x = this.localX + this.position.x;
                vertex.y = this.localY + this.position.y;
                vertex.z = this.localZ + this.position.z;
                vertex.color = 0xFFFFFFFF;
                vertex.rdhFactor = 0;
                vertex.u = region.u() + source[2] * region.width();
                vertex.v = region.v() + source[3] * region.height();
                vertex.light = this.light;
            }
            this.push(this.quad, this.decal);
        }
        data.retainFrame(frame.entity(), frame.state());
        return true;
    }

    private void modelQuads(IBakedModel model, Material material, int[] tints, boolean flip, PrimitiveBuiltRenderSectionData data) {
        for (EnumFacing face : EnumFacing.values()) this.modelQuads(model.getFaceQuads(face), face, material, tints, flip, data);
        this.modelQuads(model.getGeneralQuads(), null, material, tints, flip, data);
    }

    private void modelQuads(java.util.List<BakedQuad> quads, EnumFacing fallbackFace, Material material, int[] tints,
                            boolean flip, PrimitiveBuiltRenderSectionData data) {
        if (quads == null || quads.isEmpty()) return;
        for (BakedQuad quad : quads) {
            EnumFacing face = quad.getFace() != null ? quad.getFace() : fallbackFace;
            if (face == null) face = EnumFacing.UP;
            this.normal.set(face.getDirectionVec().getX(), face.getDirectionVec().getY(), face.getDirectionVec().getZ());
            this.normalTransform.transformDirection(this.normal).normalize();
            int rgb = 0xFFFFFF;
            if (tints != null && quad.hasTintIndex() && quad.getTintIndex() >= 0 && quad.getTintIndex() < tints.length)
                rgb = tints[quad.getTintIndex()];
            int color = color(rgb, shade(this.normal));
            int[] source = quad.getVertexData();
            for (int corner = 0; corner < 4; corner++) {
                int index = (flip ? 3 - corner : corner) * 7;
                this.partTransform.transformPosition(Float.intBitsToFloat(source[index]),
                        Float.intBitsToFloat(source[index + 1]), Float.intBitsToFloat(source[index + 2]), this.position);
                ChunkVertexEncoder.Vertex vertex = this.quad[corner];
                vertex.x = this.localX + this.position.x;
                vertex.y = this.localY + this.position.y;
                vertex.z = this.localZ + this.position.z;
                vertex.color = color;
                vertex.rdhFactor = 0;
                vertex.u = Float.intBitsToFloat(source[index + 4]);
                vertex.v = Float.intBitsToFloat(source[index + 5]);
                vertex.light = this.light;
            }
            this.push(this.quad, material);
            TextureAtlasSprite sprite = quad.getSprite();
            if (sprite != null && sprite.hasAnimationMetadata()) data.animatedSprites.add(sprite);
        }
    }

    private static BakeOutcome full(boolean baked) { return baked ? BakeOutcome.SUPPRESSED : BakeOutcome.FAILED; }

    private boolean chest(BakedBlockEntitySnapshot.Value value, BakedBlockEntitySnapshot.Chest chest,
                          ChunkRenderContext context, Map<BakedBlockEntitySnapshot.Position, BakedBlockEntitySnapshot.Value> neighbors) {
        if (!(value.blockState().getBlock() instanceof BlockChest block) || block.chestType < 0 || block.chestType > 1
                || chest.type() != (block.chestType == 1 ? BakedBlockEntitySnapshot.ChestType.TRAPPED : BakedBlockEntitySnapshot.ChestType.NORMAL)) return false;
        // The baker has no trapped-chest holiday textures; native fallback during the holiday.
        if (this.christmas && chest.type() == BakedBlockEntitySnapshot.ChestType.TRAPPED) return false;
        var pos = value.position();
        BakedBlockEntitySnapshot.Value north = neighbor(context, neighbors, pos, EnumFacing.NORTH, block);
        BakedBlockEntitySnapshot.Value west = neighbor(context, neighbors, pos, EnumFacing.WEST, block);
        BakedBlockEntitySnapshot.Value east = neighbor(context, neighbors, pos, EnumFacing.EAST, block);
        BakedBlockEntitySnapshot.Value south = neighbor(context, neighbors, pos, EnumFacing.SOUTH, block);
        if (missingAdjacent(context, neighbors, pos, EnumFacing.NORTH, block)
                || missingAdjacent(context, neighbors, pos, EnumFacing.WEST, block)
                || missingAdjacent(context, neighbors, pos, EnumFacing.EAST, block)
                || missingAdjacent(context, neighbors, pos, EnumFacing.SOUTH, block)) return false;
        if (north != null || west != null) return true;
        if (chest.open() || open(east) || open(south)) return false;
        boolean large = east != null || south != null;
        String texture = this.christmas ? (large ? BakedBlockEntities.CHRISTMAS_DOUBLE_CHEST : BakedBlockEntities.CHRISTMAS_CHEST)
                : block.chestType == 1 ? (large ? BakedBlockEntities.TRAPPED_DOUBLE_CHEST : BakedBlockEntities.TRAPPED_CHEST)
                : large ? BakedBlockEntities.DOUBLE_CHEST : BakedBlockEntities.CHEST;
        if (!this.useTexture(texture)) return false;
        int meta = block.getMetaFromState(value.blockState());
        this.transform.translate(0, 1, 1).scale(1, -1, -1).translate(.5F, .5F, .5F);
        if (meta == 2 && east != null) this.transform.translate(1, 0, 0);
        if (meta == 5 && south != null) this.transform.translate(0, 0, -1);
        this.transform.rotateY(horizontalAngle(meta)).translate(-.5F, -.5F, -.5F);
        ModelChest model = large ? this.doubleChest : this.singleChest;
        this.part(model.chestLid); this.part(model.chestKnob); this.part(model.chestBelow);
        return true;
    }

    private static BakedBlockEntitySnapshot.Value neighbor(ChunkRenderContext context,
            Map<BakedBlockEntitySnapshot.Position, BakedBlockEntitySnapshot.Value> neighbors,
            BakedBlockEntitySnapshot.Position pos, EnumFacing direction, BlockChest block) {
        int x = pos.x() + direction.getFrontOffsetX(), y = pos.y() + direction.getFrontOffsetY(), z = pos.z() + direction.getFrontOffsetZ();
        if (!(context.getBlockState(x, y, z).getBlock() instanceof BlockChest other) || other.chestType != block.chestType) return null;
        var value = neighbors.get(new BakedBlockEntitySnapshot.Position(x, y, z));
        return value != null && value.position().equals(new BakedBlockEntitySnapshot.Position(x, y, z))
                && value.blockState().getBlock() instanceof BlockChest dataBlock && dataBlock.chestType == block.chestType
                && value.rendererClass() == TileEntityChestRenderer.class && value.data() instanceof BakedBlockEntitySnapshot.Chest c
                && c.type() == (block.chestType == 1 ? BakedBlockEntitySnapshot.ChestType.TRAPPED : BakedBlockEntitySnapshot.ChestType.NORMAL) ? value : null;
    }

    private static boolean missingAdjacent(ChunkRenderContext context,
            Map<BakedBlockEntitySnapshot.Position, BakedBlockEntitySnapshot.Value> neighbors,
            BakedBlockEntitySnapshot.Position pos, EnumFacing direction, BlockChest block) {
        int x = pos.x() + direction.getFrontOffsetX(), y = pos.y() + direction.getFrontOffsetY(), z = pos.z() + direction.getFrontOffsetZ();
        if (!(context.getBlockState(x, y, z).getBlock() instanceof BlockChest other) || other.chestType != block.chestType) return false;
        return neighbor(context, neighbors, pos, direction, block) == null;
    }

    private static boolean open(BakedBlockEntitySnapshot.Value value) {
        return value != null && value.data() instanceof BakedBlockEntitySnapshot.Chest chest && chest.open();
    }

    private boolean enderChest(BakedBlockEntitySnapshot.Value value, BakedBlockEntitySnapshot.EnderChest chest) {
        if (value.blockState().getBlock() != Blocks.ender_chest || chest.type() != BakedBlockEntitySnapshot.ChestType.ENDER
                || chest.open() || !this.useTexture(BakedBlockEntities.ENDER_CHEST)) return false;
        int meta = value.blockState().getBlock().getMetaFromState(value.blockState());
        this.transform.translate(0, 1, 1).scale(1, -1, -1).translate(.5F, .5F, .5F)
                .rotateY(horizontalAngle(meta)).translate(-.5F, -.5F, -.5F);
        this.chestParts(this.singleChest);
        return true;
    }

    private void chestParts(ModelChest model) { this.part(model.chestLid); this.part(model.chestKnob); this.part(model.chestBelow); }

    private boolean skull(net.minecraft.block.state.IBlockState state, BakedBlockEntitySnapshot.Skull data) {
        if (!(state.getBlock() instanceof BlockSkull)) return false;
        String texture = switch (data.type()) {
            case 1 -> BakedBlockEntities.WITHER_SKULL;
            case 2 -> BakedBlockEntities.ZOMBIE_SKULL;
            case 4 -> BakedBlockEntities.CREEPER_SKULL;
            default -> BakedBlockEntities.SKELETON_SKULL;
        };
        if (data.type() == 3) {
            SlotSheet.Entry head = data.playerHead();
            if (head == null || !head.use()) return false;
            this.region = head.region();
        } else if (!this.useTexture(texture)) return false;
        EnumFacing facing = state.getValue(BlockSkull.FACING);
        float rotation = data.rotation() * 360 / 16.0F;
        switch (facing) {
            case UP -> this.transform.translate(.5F, 0, .5F);
            case NORTH -> this.transform.translate(.5F, .25F, .74F);
            case SOUTH -> { this.transform.translate(.5F, .25F, .26F); rotation = 180; }
            case WEST -> { this.transform.translate(.74F, .25F, .5F); rotation = 270; }
            default -> { this.transform.translate(.26F, .25F, .5F); rotation = 90; }
        }
        this.transform.scale(-1, -1, 1);
        this.doubleSided = true;
        float yaw = rotation / (180.0F / (float)Math.PI);
        ModelSkeletonHead model = data.type() == 2 || data.type() == 3 ? this.humanoidSkull : this.skull;
        for (ModelRenderer part : model.boxList) this.part(part, yaw);
        return true;
    }

    private boolean sign(net.minecraft.block.state.IBlockState state, BakedBlockEntitySnapshot.Sign data) {
        if (data.editingLine() >= 0) return false;
        if (!this.useTexture(BakedBlockEntities.SIGN)) return false;
        SignText text = data.layout();
        boolean emitText = data.hasText();
        float[] vertices = null;
        int[] colors = null;
        if (emitText) {
            if (!data.bakeable() || text == null || !text.bakeable()) return false;
            vertices = text.vertices(); colors = text.colors();
            if (vertices == null || colors == null || vertices.length != colors.length * 16) return false;
            for (int glyph = 0; glyph < colors.length; glyph++) if (text.texture(glyph) == null) return false;
        }
        boolean standing = state.getBlock() == Blocks.standing_sign;
        if (!standing && state.getBlock() != Blocks.wall_sign) return false;
        this.standingOrWall(state, standing, .75F);
        this.textTransform.set(this.transform).translate(0, .5F * SIGN_SCALE, .07F * SIGN_SCALE).scale(TEXT_SCALE, -TEXT_SCALE, TEXT_SCALE);
        this.transform.scale(SIGN_SCALE, -SIGN_SCALE, -SIGN_SCALE);
        this.part(this.sign.signBoard);
        if (standing) this.part(this.sign.signStick);
        if (emitText) this.signText(text, vertices, colors);
        return true;
    }

    private void signText(SignText text, float[] vertices, int[] colors) {
        float shade = shade(this.textTransform.transformDirection(0, 0, -1, this.normal));
        for (int glyph = 0; glyph < colors.length; glyph++) {
            BakedTextureRegion texture = text.texture(glyph); int rgb = colors[glyph];
            int color = color(rgb, shade);
            for (int corner = 0; corner < 4; corner++) {
                int index = (glyph * 4 + corner) * 4;
                this.textTransform.transformPosition(vertices[index], vertices[index + 1], 0, this.position);
                ChunkVertexEncoder.Vertex vertex = this.quad[corner];
                vertex.x = this.localX + this.position.x; vertex.y = this.localY + this.position.y; vertex.z = this.localZ + this.position.z;
                vertex.color = color; vertex.rdhFactor = 0;
                vertex.u = texture.u() + vertices[index + 2] * texture.width();
                vertex.v = texture.v() + vertices[index + 3] * texture.height(); vertex.light = this.light;
            }
            this.push(this.quad, this.decal);
        }
    }

    private boolean banner(net.minecraft.block.state.IBlockState state) {
        if (!this.useTexture(BakedBlockEntities.BANNER)) return false;
        boolean standing = state.getBlock() == Blocks.standing_banner;
        if (!standing && state.getBlock() != Blocks.wall_banner) return false;
        this.standingOrWall(state, standing, standing ? .75F : -.25F);
        this.transform.scale(SIGN_SCALE, -SIGN_SCALE, -SIGN_SCALE);
        if (standing) this.part(this.banner.bannerStand);
        this.part(this.banner.bannerTop);
        return true;
    }

    private void standingOrWall(net.minecraft.block.state.IBlockState state, boolean standing, float height) {
        int meta = state.getBlock().getMetaFromState(state);
        this.transform.translate(.5F, height * SIGN_SCALE, .5F);
        if (standing) this.transform.rotateY((float)Math.toRadians(-(meta * 360 / 16.0F)));
        else this.transform.rotateY(-horizontalAngle(meta)).translate(0, -.3125F, -.4375F);
    }

    private boolean useTexture(String key) { this.region = this.regions.get(key); return this.region != null; }

    private void part(ModelRenderer part) { this.part(part, part.rotateAngleY); }
    private void part(ModelRenderer part, float rotationY) {
        this.partTransform.set(this.transform).translate(part.offsetX, part.offsetY, part.offsetZ)
                .translate(part.rotationPointX * MODEL_SCALE, part.rotationPointY * MODEL_SCALE, part.rotationPointZ * MODEL_SCALE)
                .rotateZ(part.rotateAngleZ).rotateY(rotationY).rotateX(part.rotateAngleX);
        for (ModelBox box : part.cubeList) for (TexturedQuad polygon : box.argentum$getFaces()) this.polygon(polygon);
    }

    private void polygon(TexturedQuad polygon) {
        PositionTextureVertex[] vertices = polygon.vertexPositions;
        var a = vertices[0].vector3D; var b = vertices[1].vector3D; var c = vertices[2].vector3D;
        this.normal.set((float)(c.xCoord - b.xCoord), (float)(c.yCoord - b.yCoord), (float)(c.zCoord - b.zCoord))
                .cross((float)(a.xCoord - b.xCoord), (float)(a.yCoord - b.yCoord), (float)(a.zCoord - b.zCoord));
        if (polygon.argentum$isNormalFlipped()) this.normal.negate();
        int rgb = color(0xFFFFFF, shade(this.partTransform.transformDirection(this.normal).normalize()));
        for (int i = 0; i < 4; i++) {
            PositionTextureVertex source = vertices[i];
            this.partTransform.transformPosition((float)source.vector3D.xCoord * MODEL_SCALE, (float)source.vector3D.yCoord * MODEL_SCALE,
                    (float)source.vector3D.zCoord * MODEL_SCALE, this.position);
            ChunkVertexEncoder.Vertex vertex = this.quad[i];
            vertex.x = this.localX + this.position.x; vertex.y = this.localY + this.position.y; vertex.z = this.localZ + this.position.z;
            vertex.color = rgb; vertex.rdhFactor = 0;
            vertex.u = this.region.u() + source.texturePositionX * this.region.width();
            vertex.v = this.region.v() + source.texturePositionY * this.region.height(); vertex.light = this.light;
        }
        Material material = opaque(this.region, vertices) ? this.solid : this.cutout;
        this.push(this.quad, material);
        if (this.doubleSided) {
            for (int i = 0; i < 4; i++) copy(this.quad[3 - i], this.backQuad[i]);
            this.push(this.backQuad, material);
        }
    }

    private static boolean opaque(BakedTextureRegion region, PositionTextureVertex[] vertices) {
        int[] texels = region.texels();
        if (texels == null || region.texelWidth() <= 0 || region.texelHeight() <= 0) return false;
        float minU = Float.MAX_VALUE, minV = Float.MAX_VALUE, maxU = -Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
        for (PositionTextureVertex v : vertices) { minU = Math.min(minU, v.texturePositionX); minV = Math.min(minV, v.texturePositionY); maxU = Math.max(maxU, v.texturePositionX); maxV = Math.max(maxV, v.texturePositionY); }
        int x0 = (int)Math.floor(minU * region.texelWidth() + 1.0E-3F), x1 = (int)Math.ceil(maxU * region.texelWidth() - 1.0E-3F);
        int y0 = (int)Math.floor(minV * region.texelHeight() + 1.0E-3F), y1 = (int)Math.ceil(maxV * region.texelHeight() - 1.0E-3F);
        if (x0 < 0 || y0 < 0 || x1 > region.texelWidth() || y1 > texels.length / region.texelWidth()) return false;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if (texels[y * region.texelWidth() + x] >>> 24 < 26) return false;
        return true;
    }

    private void push(ChunkVertexEncoder.Vertex[] vertices, Material material) {
        int packed = QuadUtil.calculateNormal(vertices);
        for (ChunkVertexEncoder.Vertex vertex : vertices) { vertex.trueNormal = packed; vertex.vanillaNormal = packed; }
        this.buffers.get(material).getVertexBuffer(ModelQuadFacing.UNASSIGNED).push(vertices, material);
    }
    private static int color(int rgb, float shade) {
        int r = Math.min(255, Math.round((rgb >> 16 & 255) * shade));
        int g = Math.min(255, Math.round((rgb >> 8 & 255) * shade));
        int b = Math.min(255, Math.round((rgb & 255) * shade));
        return 0xFF000000 | b << 16 | g << 8 | r;
    }
    private static float shade(Vector3f normal) { return Math.min(1, light(normal)); }
    private static float light(Vector3f normal) { return .4F + .6F * Math.max(0, normal.dot(LIGHT_0)) + .6F * Math.max(0, normal.dot(LIGHT_1)); }
    private static void copy(ChunkVertexEncoder.Vertex from, ChunkVertexEncoder.Vertex to) {
        to.x=from.x; to.y=from.y; to.z=from.z; to.color=from.color; to.rdhFactor=from.rdhFactor; to.u=from.u; to.v=from.v; to.light=from.light;
    }
    private static float horizontalAngle(int meta) { return switch (meta) { case 2 -> (float)Math.PI; case 4 -> (float)(Math.PI/2); case 5 -> (float)(-Math.PI/2); default -> 0; }; }
}
