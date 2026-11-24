package net.minecraft.client.renderer.block.model;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.EnumFacing;
import org.embeddedt.embeddium.impl.model.quad.BakedQuadView;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFacing;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFlags;
import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevel;
import org.embeddedt.embeddium.impl.util.ModelQuadUtil;

public class BakedQuad implements org.embeddedt.embeddium.impl.model.quad.BakedQuadView, myau.argentum.ext.BakedQuadExtension
{
    /**
     * Joined 4 vertex records, each has 7 fields (x, y, z, shadeColor, u, v, <unused>), see
     * FaceBakery.storeVertexData()
     */
    protected final int[] vertexData;
    protected final int tintIndex;
    protected final EnumFacing face;
    private final TextureAtlasSprite sprite;

    public BakedQuad(int[] vertexDataIn, int tintIndexIn, EnumFacing faceIn)
    {
        this(vertexDataIn, tintIndexIn, faceIn, null);
    }

    public BakedQuad(int[] vertexDataIn, int tintIndexIn, EnumFacing faceIn, TextureAtlasSprite spriteIn)
    {
        this.vertexData = vertexDataIn;
        this.tintIndex = tintIndexIn;
        this.face = faceIn;
        this.sprite = spriteIn;
        this.argentum$setSprite(spriteIn);
    }

    public int[] getVertexData()
    {
        return this.vertexData;
    }

    public boolean hasTintIndex()
    {
        return this.tintIndex != -1;
    }

    public int getTintIndex()
    {
        return this.tintIndex;
    }

    public EnumFacing getFace()
    {
        return this.face;
    }

    public TextureAtlasSprite getSprite()
    {
        return this.sprite;
    }
    private int celeritas$flags;
    private int celeritas$normal;
    private ModelQuadFacing celeritas$normalFace;
    private TextureAtlasSprite celeritas$sprite;

    @Override
    public float getX(int index) {
        return Float.intBitsToFloat(this.vertexData[index * 7]);
    }

    @Override
    public float getY(int index) {
        return Float.intBitsToFloat(this.vertexData[index * 7 + 1]);
    }

    @Override
    public float getZ(int index) {
        return Float.intBitsToFloat(this.vertexData[index * 7 + 2]);
    }

    @Override
    public int getColor(int index) {
        return this.vertexData[index * 7 + 3];
    }

    @Override
    public float getTexU(int index) {
        return Float.intBitsToFloat(this.vertexData[index * 7 + 4]);
    }

    @Override
    public float getTexV(int index) {
        return Float.intBitsToFloat(this.vertexData[index * 7 + 5]);
    }

    @Override
    public int getLight(int index) {
        return this.vertexData[index * 7 + 6];
    }

    @Override
    public int getFlags() {
        int flags = this.celeritas$flags;
        if ((flags & ModelQuadFlags.IS_POPULATED) == 0) {
            this.celeritas$flags = flags = ModelQuadFlags.getQuadFlags(this, this.getLightFace(), flags);
        }
        return flags;
    }

    @Override
    public void addFlags(int flags) {
        this.celeritas$flags |= flags;
    }

    @Override
    public int getColorIndex() {
        return this.tintIndex;
    }

    @Override
    public void argentum$setSprite(TextureAtlasSprite sprite) {
        this.celeritas$sprite = sprite;
        this.argentum$trustSprite(sprite);
    }

    @Override
    public Object celeritas$getSprite() {
        return this.celeritas$sprite;
    }

    private void argentum$trustSprite(TextureAtlasSprite sprite) {
        if (sprite == null || !this.isInside(sprite)) {
            return;
        }
        // clear IS_POPULATED so IS_PASS_OPTIMIZABLE gets derived: a hand-built quad (cera's ctm, emissive) resolves
        // its sprite lazily, and may have had its flags computed before this bit was known
        this.celeritas$flags = (this.celeritas$flags | ModelQuadFlags.IS_TRUSTED_SPRITE) & ~ModelQuadFlags.IS_POPULATED;
    }

    private boolean isInside(TextureAtlasSprite sprite) {
        for (int i = 0; i < 4; i++) {
            float u = this.getTexU(i);
            float v = this.getTexV(i);
            if (u < sprite.getMinU() || u > sprite.getMaxU() || v < sprite.getMinV() || v > sprite.getMaxV()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ModelQuadFacing getLightFace() {
        return this.face.celeritas$toFacing();
    }

    @Override
    public ModelQuadFacing getNormalFace() {
        if (this.celeritas$normalFace == null) {
            this.celeritas$normalFace = ModelQuadUtil.findNormalFace(this.getComputedFaceNormal());
        }
        return this.celeritas$normalFace;
    }

    @Override
    public int getForgeNormal(int index) {
        return 0;
    }

    @Override
    public int getComputedFaceNormal() {
        if (this.celeritas$normal == 0) {
            this.celeritas$normal = ModelQuadUtil.calculateNormal(this);
        }
        return this.celeritas$normal;
    }

    @Override
    public boolean hasShade() {
        return true;
    }

    @Override
    public int getVerticesCount() {
        return 4;
    }

    @Override
    public SpriteTransparencyLevel getTransparencyLevel() {
        Object sprite = this.celeritas$getSprite();
        return sprite == null ? null : SpriteTransparencyLevel.Holder.getTransparencyLevel(sprite);
    }

}
