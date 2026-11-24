package myau.argentum.render.entity;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ReferenceOpenHashMap;
import net.minecraft.block.Block;
import org.lwjgl.opengl.GL13;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import org.embeddedt.embeddium.impl.gl.shader.GlProgram;
import org.embeddedt.embeddium.impl.gl.device.CommandList;
import org.embeddedt.embeddium.impl.gl.shader.GlShader;
import org.embeddedt.embeddium.impl.gl.shader.ShaderBindingContext;
import org.embeddedt.embeddium.impl.gl.shader.ShaderConstants;
import org.embeddedt.embeddium.impl.gl.shader.ShaderType;
import org.embeddedt.embeddium.impl.gl.shader.uniform.GlUniformInt;
import org.embeddedt.embeddium.impl.gl.attribute.GlVertexAttributeFormat;
import org.embeddedt.embeddium.impl.gl.attribute.GlVertexFormat;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkFogMode;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkShaderComponent;
import org.embeddedt.embeddium.impl.render.shader.ShaderLoader;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL;

import myau.argentum.api.render.instancing.InstanceDataBuffer;
import myau.argentum.api.render.instancing.InstancedGeometryBuffer;
import myau.argentum.api.render.instancing.TextureArrayManager;
import myau.argentum.render.terrain.fog.ArgentumFogService;

import java.nio.FloatBuffer;
import java.util.Map;

public final class EntityShadowBatch {
    private static final org.apache.logging.log4j.Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(EntityShadowBatch.class);
    private static final ResourceLocation SHADOW_TEXTURE = new ResourceLocation("textures/misc/shadow.png");
    private static final int INSTANCE_FLOATS = 10;
    private static final GlVertexFormat VERTEX_FORMAT = GlVertexFormat.builder(2 * Float.BYTES)
            .addElement("aCorner", 0, GlVertexAttributeFormat.FLOAT, 2, false, false)
            .build();
    private static final GlVertexFormat INSTANCE_FORMAT = GlVertexFormat.builder(INSTANCE_FLOATS * Float.BYTES)
            .addElement("aBounds0", 0, GlVertexAttributeFormat.FLOAT, 4, false, false)
            .addElement("aBounds1", 4 * Float.BYTES, GlVertexAttributeFormat.FLOAT, 4, false, false)
            .addElement("aShadow", 8 * Float.BYTES, GlVertexAttributeFormat.FLOAT, 2, false, false)
            .build();
    private final Long2ReferenceOpenHashMap<Block> blocks = new Long2ReferenceOpenHashMap<>();
    private final Long2LongOpenHashMap light = new Long2LongOpenHashMap();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
    private final Map<ChunkShaderComponent.Factory<?>, GlProgram<ShadowShader>> programs = new Object2ObjectOpenHashMap<>();
    private final ShadowInstances instances = new ShadowInstances();

    private boolean initialized;
    private boolean supported;
    private boolean active;
    private InstancedGeometryBuffer geometry;
    private GlProgram<ShadowShader> program;

    public EntityShadowBatch() {
        light.defaultReturnValue(Long.MIN_VALUE);
    }

    public void beginFrame() {
        discard();
        active = initialize();
    }

    public boolean isActive() { return active; }

    public void discard() {
        active = false;
        blocks.clear();
        light.clear();
        instances.clear();
    }

    public boolean record(World world, Entity entity, double dx, double dy, double dz, float opacity, float tickDelta, float shadowSize) {
        if (!active) {
            return false;
        }

        float scaledSize = shadowSize;
        if (entity instanceof EntityLiving mob) {
            scaledSize *= mob.getRenderSizeModifier();
            if (mob.isChild()) {
                scaledSize *= 0.5F;
            }
        }

        double entityX = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * tickDelta;
        double entityY = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * tickDelta;
        double entityZ = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * tickDelta;
        int minX = MathHelper.floor_double(entityX - scaledSize);
        int maxX = MathHelper.floor_double(entityX + scaledSize);
        int minY = MathHelper.floor_double(entityY - scaledSize);
        int maxY = MathHelper.floor_double(entityY);
        int minZ = MathHelper.floor_double(entityZ - scaledSize);
        int maxZ = MathHelper.floor_double(entityZ + scaledSize);
        double offsetX = dx - entityX;
        double offsetY = dy - entityY;
        double offsetZ = dz - entityZ;

        for (int z = minZ; z <= maxZ; z++) {
            for (int y = minY; y <= maxY; y++) {
                for (int x = minX; x <= maxX; x++) {
                    recordBlock(world, x, y, z, dx, dy, dz, opacity, scaledSize, offsetX, offsetY, offsetZ);
                }
            }
        }
        return true;
    }

    public void flush(CommandList commandList) {
        if (!active) {
            return;
        }
        active = false;
        if (instances.count() == 0) {
            discard();
            return;
        }
        if (!initializeGeometry(commandList)) {
            return;
        }

        boolean bound = false;
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, TextureArrayManager.resolveTexture(SHADOW_TEXTURE).getGlTextureId());
            GL11.glDepthMask(false);
            program.bind();
            bound = true;
            program.getInterface().fog().setup();
            geometry.draw(commandList, instances.upload(), 4, instances.count());
        } catch (RuntimeException exception) {
            supported = false;
            LOGGER.error("Instanced entity shadows disabled after a draw failure", exception);
        } finally {
            try {
                if (bound) program.unbind();
            } finally {
                discard();
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDepthMask(true);
            }
        }
    }

    private void recordBlock(World world, int x, int y, int z, double dx, double dy, double dz, float opacity,
            float shadowSize, double offsetX, double offsetY, double offsetZ) {
        pos.set(x, y, z);
        long key = pos.toLong();
        Block block = blocks.get(key);
        if (block == null) {
            below.set(x, y - 1, z);
            block = world.getBlockState(below).getBlock();
            blocks.put(key, block);
        }

        long light = this.light.get(key);
        if (light == Long.MIN_VALUE) {
            int raw = world.getLightFromNeighbors(pos);
            float brightness = world.getLightBrightness(pos);
            light = (long)raw << 32 | Float.floatToRawIntBits(brightness) & 0xffffffffL;
            this.light.put(key, light);
        }
        if (block.getRenderType() == -1 || (int)(light >>> 32) <= 3 || !block.isFullCube()) {
            return;
        }

        double alpha = (opacity - (dy - (y + offsetY)) / 2.0) * 0.5
                * Float.intBitsToFloat((int)light);
        if (alpha < 0.0) {
            return;
        }
        alpha = Math.min(alpha, 1.0);

        double minX = x + block.getBlockBoundsMinX() + offsetX;
        double maxX = x + block.getBlockBoundsMaxX() + offsetX;
        double surfaceY = y + block.getBlockBoundsMinY() + offsetY + 0.015625;
        double minZ = z + block.getBlockBoundsMinZ() + offsetZ;
        double maxZ = z + block.getBlockBoundsMaxZ() + offsetZ;
        float minU = (float)((dx - minX) / 2.0 / shadowSize + 0.5);
        float maxU = (float)((dx - maxX) / 2.0 / shadowSize + 0.5);
        float minV = (float)((dz - minZ) / 2.0 / shadowSize + 0.5);
        float maxV = (float)((dz - maxZ) / 2.0 / shadowSize + 0.5);

        instances.add(minX, surfaceY, minZ, maxX, maxZ, minU, minV, maxU, maxV, alpha);
    }

    private boolean initialize() {
        try {
        if (!initialized) {
            initialized = true;
            var capabilities = GL.getCapabilities();
            supported = capabilities.GL_ARB_draw_instanced
                    && capabilities.GL_ARB_instanced_arrays
                    && capabilities.OpenGL20;
            if (!supported) {
                LOGGER.warn("Instanced entity shadows disabled: required OpenGL extensions are missing");
                return false;
            }

            FloatBuffer corners = BufferUtils.createFloatBuffer(8);
            corners.put(new float[]{0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F, 1.0F, 0.0F}).flip();
            geometry = new InstancedGeometryBuffer(corners, VERTEX_FORMAT, INSTANCE_FORMAT);
        }

        if (!supported) {
            return false;
        }

            if (programs.isEmpty()) {
                for (ChunkFogMode fogMode : ChunkFogMode.values()) {
                    program = createProgram(fogMode);
                    try {
                        program.bind();
                        try { program.getInterface().texture().setInt(0); }
                        finally { program.unbind(); }
                    } catch (RuntimeException exception) {
                        program.delete();
                        program = null;
                        throw exception;
                    }
                    programs.put(fogMode, program);
                }
                LOGGER.info("Instanced entity shadows enabled");
            }
            program = programs.get(ArgentumFogService.INSTANCE.getFogMode());
        } catch (RuntimeException exception) {
            supported = false;
            discard();
            programs.values().forEach(GlProgram::delete);
            programs.clear();
            program = null;
            LOGGER.error("Instanced entity shadows failed to initialize", exception);
        }
        return supported;
    }

    private boolean initializeGeometry(CommandList commandList) {
        try {
            geometry.initialize(commandList);
            return true;
        } catch (RuntimeException exception) {
            supported = false;
            discard();
            geometry.delete(commandList);
            LOGGER.error("Instanced entity shadow geometry failed to initialize", exception);
            return false;
        }
    }

    public void close(CommandList commandList) {
        discard();
        Throwable failure = null;
        try {
            if (geometry != null) geometry.delete(commandList);
        } catch (RuntimeException | Error exception) {
            failure = exception;
        } finally {
            geometry = null;
        }
        for (GlProgram<ShadowShader> shader : programs.values()) {
            try { shader.delete(); }
            catch (RuntimeException | Error exception) {
                if (failure == null) failure = exception;
                else failure.addSuppressed(exception);
            }
        }
        programs.clear();
        program = null;
        initialized = false;
        supported = false;
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
    }

    public boolean isInitialized() {
        return initialized;
    }

    private static GlProgram<ShadowShader> createProgram(ChunkShaderComponent.Factory<?> fogFactory) {
        ShaderConstants constants = ShaderConstants.builder().addAll(fogFactory.getDefines()).build();
        GlShader[] shaders = new GlShader[2];
        try {
            shaders[0] = ShaderLoader.loadShader(ShaderType.VERTEX, "argentum:entity_shadow.vert", constants);
            shaders[1] = ShaderLoader.loadShader(ShaderType.FRAGMENT, "argentum:entity_shadow.frag", constants);
            GlProgram.Builder builder = GlProgram.builder("argentum:entity_shadow");
            for (GlShader shader : shaders) builder.attachShader(shader);
            return builder.bindAttributes(VERTEX_FORMAT, 0)
                    .bindAttributes(INSTANCE_FORMAT, VERTEX_FORMAT.getAttributes().size())
                    .link(ctx -> new ShadowShader(ctx, fogFactory));
        } finally {
            for (GlShader shader : shaders) if (shader != null) shader.delete();
        }
    }

    private record ShadowShader(GlUniformInt texture, ChunkShaderComponent fog) {
        ShadowShader(ShaderBindingContext ctx, ChunkShaderComponent.Factory<?> fogFactory) {
            this(ctx.bindUniform("uTexture", GlUniformInt::new), fogFactory.create(ctx, ArgentumFogService.ENVIRONMENT));
        }
    }

    private static final class ShadowInstances extends InstanceDataBuffer {
        private ShadowInstances() {
            super(INSTANCE_FLOATS, 0, 4096);
        }

        private void add(double minX, double y, double minZ, double maxX, double maxZ,
                float minU, float minV, float maxU, float maxV, double alpha) {
            int i = appendOffset();
            int[] data = data();
            data[i++] = Float.floatToRawIntBits((float)minX);
            data[i++] = Float.floatToRawIntBits((float)y);
            data[i++] = Float.floatToRawIntBits((float)minZ);
            data[i++] = Float.floatToRawIntBits((float)maxX);
            data[i++] = Float.floatToRawIntBits((float)maxZ);
            data[i++] = Float.floatToRawIntBits(minU);
            data[i++] = Float.floatToRawIntBits(minV);
            data[i++] = Float.floatToRawIntBits(maxU);
            data[i++] = Float.floatToRawIntBits(maxV);
            data[i] = Float.floatToRawIntBits((float)alpha);
            finishInstance();
        }
    }
}
