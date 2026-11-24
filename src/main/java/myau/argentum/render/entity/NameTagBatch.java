package myau.argentum.render.entity;

import myau.argentum.render.terrain.ArgentumWorldRenderer;
import net.minecraft.client.Minecraft;
import myau.argentum.render.terrain.TerrainGlScope;
import net.minecraft.client.renderer.GlStateManager;
import myau.argentum.api.render.instancing.TextureArrayManager;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.WorldVertexBufferUploader;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.util.ResourceLocation;
import org.embeddedt.embeddium.impl.gl.device.CommandList;
import org.embeddedt.embeddium.impl.gl.device.RenderDevice;
import org.embeddedt.embeddium.impl.gl.buffer.GlBufferTarget;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;

import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public final class NameTagBatch {
    private static final int STACK_SIZE = 32;
    private static final VertexFormat FORMAT = DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP;
    private static final int STRIDE = FORMAT.getIntegerSize();
    private static final int TEXT_STRIDE = DefaultVertexFormats.POSITION_TEX_COLOR.getIntegerSize();
    private static final int DECORATION_STRIDE = DefaultVertexFormats.POSITION_COLOR.getIntegerSize();
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final int ALPHA_SHIFT = LITTLE_ENDIAN ? 24 : 0;
    private static final Comparator<Pass> ORDER = Comparator.comparingInt(Pass::order);

    private final Matrix4fStack matrices = new Matrix4fStack(STACK_SIZE);
    private final Matrix4f multiplied = new Matrix4f();
    private final Vector3f position = new Vector3f();
    private int[] vertices = new int[256 * STRIDE];
    private int[] source = new int[256 * TEXT_STRIDE];
    private ResourceLocation lastLocation;
    private int lastTexture;
    private final List<Pass> passes = new ArrayList<>();
    private final WorldVertexBufferUploader uploader = new WorldVertexBufferUploader();
    private final NameTagInstancing instancing = new NameTagInstancing();
    private Matrix4fc camera;
    private boolean active;
    private int depth;
    private int pushes;
    private int matrixMode;
    private boolean lost;
    private int passCount;
    private float lightU = 240.0F;
    private float lightV = 240.0F;

    private static ArgentumWorldRenderer currentRenderer() {
        Minecraft client = Minecraft.getMinecraft();
        return client == null || client.renderGlobal == null ? null : client.renderGlobal.getArgentumTerrain();
    }

    public static NameTagBatch active() {
        ArgentumWorldRenderer renderer = currentRenderer();
        NameTagBatch batch = renderer == null ? null : renderer.getNameTagBatch();
        return batch != null && batch.active ? batch : null;
    }

    public static NameTagBatch capturing() {
        NameTagBatch batch = active();
        return batch != null && batch.depth > 0 ? batch : null;
    }

    public void begin(Matrix4fc camera, boolean enabled) {
        this.discard();
        this.camera = camera;
        this.lastLocation = null;
        this.active = enabled;
        this.instancing.beginFrame();
    }

    public void end() {
        Throwable failure = null;
        try { this.flush(); }
        catch (RuntimeException | Error e) { failure = e; }
        failure = cleanup(failure, this::discard);
        if (failure != null) throwFailure(failure);
    }

    public void discard() {
        try { this.clearPasses(); }
        finally {
            this.depth = 0;
            this.active = false;
            this.camera = null;
            this.lastLocation = null;
        }
    }

    private void clearPasses() {
        Throwable failure = null;
        for (int i = 0; i < this.passCount; i++) {
            Pass pass = this.passes.get(i);
            WorldRenderer buffer = pass.buffer;
            if (buffer.argentum$isBuilding()) failure = cleanup(failure, buffer::finishDrawing);
            failure = cleanup(failure, buffer::reset);
            pass.refCount = 0;
        }
        failure = cleanup(failure, this.instancing::discardTags);
        this.passCount = 0;
        if (failure != null) throwFailure(failure);
    }

    public void enter() {
        if (this.depth++ == 0) {
            this.matrices.clear().set(this.camera);
            this.pushes = 0;
            this.matrixMode = GL11.GL_MODELVIEW;
            this.lost = false;
        }
    }

    public void exit() {
        if (this.depth <= 0) { this.lost = true; return; }
        this.depth--;
    }

    public void setLight(float u, float v) {
        this.lightU = u;
        this.lightV = v;
    }

    public void matrixMode(int mode) {
        this.matrixMode = mode;
    }

    public void pushMatrix() {
        if (!this.tracks()) return;
        if (this.pushes == STACK_SIZE - 1) {
            this.lost = true;
            return;
        }
        this.matrices.pushMatrix();
        this.pushes++;
    }

    public void popMatrix() {
        if (!this.tracks()) return;
        if (this.pushes == 0) {
            this.lost = true;
            return;
        }
        this.matrices.popMatrix();
        this.pushes--;
    }

    public void loadIdentity() {
        if (this.tracks()) this.matrices.identity();
    }

    public void translate(float x, float y, float z) {
        if (this.tracks()) this.matrices.translate(x, y, z);
    }

    public void rotate(float angle, float x, float y, float z) {
        float length = (float)Math.sqrt(x * x + y * y + z * z);
        if (this.tracks() && length != 0.0F) {
            this.matrices.rotate((float)Math.toRadians(angle), x / length, y / length, z / length);
        }
    }

    public void scale(float x, float y, float z) {
        if (this.tracks()) this.matrices.scale(x, y, z);
    }

    public void multiply(FloatBuffer matrix) {
        if (this.tracks()) this.matrices.mul(this.multiplied.set(matrix));
    }

    public boolean canCaptureText() {
        return this.canCapture(true);
    }

    public void text(ResourceLocation location, int[] vertices, int length, float x, float y, int alpha) {
        boolean textured = location != null;
        Pass pass = this.pass(textured ? this.texture(location) : 0);
        int stride = textured ? TEXT_STRIDE : DECORATION_STRIDE;
        int color = textured ? 5 : 3;
        Matrix4fc matrix = this.matrices;
        float m00 = matrix.m00(), m01 = matrix.m01(), m02 = matrix.m02();
        float m10 = matrix.m10(), m11 = matrix.m11(), m12 = matrix.m12();
        float m30 = matrix.m30() + m00 * x + m10 * y;
        float m31 = matrix.m31() + m01 * x + m11 * y;
        float m32 = matrix.m32() + m02 * x + m12 * y;
        int alphaBits = alpha << ALPHA_SHIFT;
        int alphaMask = ~(0xFF << ALPHA_SHIFT);
        int light = this.packedLight();
        int count = length / stride;
        int[] out = this.vertices(count);
        for (int vertex = 0; vertex < count; vertex++) {
            int from = vertex * stride;
            int to = vertex * STRIDE;
            float vx = Float.intBitsToFloat(vertices[from]);
            float vy = Float.intBitsToFloat(vertices[from + 1]);
            out[to] = Float.floatToRawIntBits(m00 * vx + m10 * vy + m30);
            out[to + 1] = Float.floatToRawIntBits(m01 * vx + m11 * vy + m31);
            out[to + 2] = Float.floatToRawIntBits(m02 * vx + m12 * vy + m32);
            out[to + 3] = textured ? vertices[from + 3] : 0;
            out[to + 4] = textured ? vertices[from + 4] : 0;
            out[to + 5] = vertices[from + color] & alphaMask | alphaBits;
            out[to + 6] = light;
        }
        pass.buffer.argentum$appendVertices(out, count * STRIDE);
    }

    public void text(ResourceLocation location, int[] vertices, int length, float x, float y, int alpha, NameTagQuadCache cached) {
        if (location != null && this.instancing.available()) {
            Pass pass = this.pass(this.texture(location));
            if (pass.instanceable()) {
                int base = this.instancing.quads(cached, vertices, length);
                int tag = base < 0 ? -1 : this.instancing.tag(this.matrices, x, y, (int)this.lightU & 0xFFFF, (int)this.lightV & 0xFFFF, alpha);
                if (tag >= 0) {
                    pass.refs(base, length / TEXT_STRIDE / 4, tag);
                    return;
                }
            }
        }
        this.text(location, vertices, length, x, y, alpha);
    }

    public void text(ResourceLocation location, IntBuffer vertices, int alpha) {
        int length = vertices.remaining();
        if (this.source.length < length) this.source = new int[length];
        vertices.get(this.source, 0, length);
        this.text(location, this.source, length, 0.0F, 0.0F, alpha);
    }

    public boolean capture(WorldRenderer buffer) {
        VertexFormat format = buffer.getVertexFormat();
        boolean textured = DefaultVertexFormats.POSITION_TEX_COLOR.equals(format);
        if (buffer.getDrawMode() != GL11.GL_QUADS || !textured && !DefaultVertexFormats.POSITION_COLOR.equals(format)
                || !this.canCapture(textured)) {
            this.flush();
            return false;
        }

        buffer.finishDrawing();
        if (buffer.getVertexCount() >= 4) {
            this.quads(this.pass(textured ? GlStateManager.getBoundTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0) : 0), buffer, textured);
        }
        buffer.reset();
        return true;
    }

    public void flush() {
        if (this.passCount == 0) return;

        org.joml.Vector4f color = new org.joml.Vector4f();
        GlStateManager.getCachedColor(color);
        boolean depthTest = GlStateManager.isDepthEnabled();
        boolean depthMask = GlStateManager.getDepthMask();
        int depthFunc = GlStateManager.getDepthFunc();
        boolean blending = GlStateManager.isBlendEnabled();
        int sourceRgb = GlStateManager.getBlendSrcRgb();
        int destinationRgb = GlStateManager.getBlendDstRgb();
        int sourceAlpha = GlStateManager.getBlendSrcAlpha();
        int destinationAlpha = GlStateManager.getBlendDstAlpha();
        boolean alphaTest = GlStateManager.isAlphaEnabled();
        int alphaFunc = GlStateManager.getAlphaFunc();
        float alphaRef = GlStateManager.getAlphaRef();
        boolean cull = GlStateManager.isCullEnabled();
        boolean lighting = GlStateManager.isLightingEnabled();
        float red = color.x;
        float green = color.y;
        float blue = color.z;
        float opacity = color.w;
        int unit = GlStateManager.getActiveTextureUnit();
        boolean texture = GlStateManager.isTextureEnabled(org.lwjgl.opengl.GL13.GL_TEXTURE0);
        int boundTexture = GlStateManager.getBoundTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
        Throwable failure = null;
        boolean pushed = false;
        boolean clientPushed = false;
        boolean instanced = false;
        int matrixMode = 0;
        boolean modeRead = false;
        try (TerrainGlScope scope = new TerrainGlScope();
             CommandList commands = RenderDevice.INSTANCE.createCommandList()) {
            try {
                matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
                modeRead = true;
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glPushMatrix();
                pushed = true;
                GL11.glLoadIdentity();
                GlStateManager.setActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
                GlStateManager.disableLighting();
                this.passes.subList(0, this.passCount).sort(ORDER);
                commands.unbindVertexArray();
                GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
                clientPushed = true;
                GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
                GL11.glDisableClientState(GL11.GL_INDEX_ARRAY);
                GL11.glDisableClientState(GL11.GL_EDGE_FLAG_ARRAY);
                int textureUnits = GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS);
                for (int index = 0; index < textureUnits; index++) {
                    GL13.glClientActiveTexture(GL13.GL_TEXTURE0 + index);
                    GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
                }
                instanced = this.instancing.hasTags() && this.instancing.begin(commands);
                for (int i = 0; i < this.passCount; i++) {
                    Pass pass = this.passes.get(i);
                    pass.apply();
                    pass.buffer.finishDrawing();
                    commands.unbindVertexArray();
                    commands.bindBuffer(GlBufferTarget.ARRAY_BUFFER, null);
                    // Unknown tracked bindings can skip a null bind; legacy client pointers require buffer zero.
                    GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
                    this.uploader.draw(pass.buffer);
                    if (instanced && pass.refCount > 0)
                        this.instancing.draw(commands, pass.refs, pass.refCount, pass.alphaTest ? pass.alphaRef : -1.0F);
                }
            } catch (RuntimeException | Error e) {
                failure = e;
            } finally {
                if (instanced) failure = cleanup(failure, this.instancing::end);
                if (clientPushed) failure = cleanup(failure, () -> { commands.unbindVertexArray(); GL11.glPopClientAttrib(); });
                if (pushed) failure = cleanup(failure, () -> { GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix(); });
                if (modeRead) {
                    final int originalMode = matrixMode;
                    failure = cleanup(failure, () -> GL11.glMatrixMode(originalMode));
                }
                failure = cleanup(failure, () -> Pass.setDepth(depthTest, depthMask, depthFunc));
                failure = cleanup(failure, () -> Pass.setBlend(blending, sourceRgb, destinationRgb, sourceAlpha, destinationAlpha));
                failure = cleanup(failure, () -> Pass.setAlpha(alphaTest, alphaFunc, alphaRef));
                failure = cleanup(failure, () -> Pass.setCull(cull));
                failure = cleanup(failure, () -> { if (lighting) GlStateManager.enableLighting(); else GlStateManager.disableLighting(); });
                failure = cleanup(failure, () -> {
                    GlStateManager.setActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
                    GlStateManager.bindTexture(boundTexture);
                    if (texture) GlStateManager.enableTexture2D(); else GlStateManager.disableTexture2D();
                    GlStateManager.setActiveTexture(unit);
                });
                failure = cleanup(failure, () -> GlStateManager.color(red, green, blue, opacity));
                if (failure != null) throwFailure(failure);
            }
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            failure = cleanup(failure, this::clearPasses);
        }
        if (failure != null) throwFailure(failure);
    }

    private static Throwable cleanup(Throwable failure, Runnable action) {
        try { action.run(); }
        catch (RuntimeException | Error e) {
            if (failure == null) return e;
            if (failure != e) failure.addSuppressed(e);
        }
        return failure;
    }

    private static void throwFailure(Throwable failure) {
        if (failure instanceof Error) throw (Error) failure;
        throw (RuntimeException) failure;
    }

    public void close(CommandList commandList) {
        try { this.discard(); }
        catch (RuntimeException | Error failure) {
            try { this.instancing.close(commandList); }
            catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        this.instancing.close(commandList);
    }

    public boolean isInitialized() { return this.instancing.isInitialized(); }

    private boolean tracks() {
        return this.matrixMode == GL11.GL_MODELVIEW && !this.lost;
    }

    private boolean canCapture(boolean textured) {
        return this.tracks() && (GlStateManager.getActiveTextureUnit() - org.lwjgl.opengl.GL13.GL_TEXTURE0) == 0 && !GlStateManager.isLightingEnabled()
                && GlStateManager.isTextureEnabled(org.lwjgl.opengl.GL13.GL_TEXTURE0) == textured;
    }

    private int packedLight() {
        int u = (int)this.lightU & 0xFFFF;
        int v = (int)this.lightV & 0xFFFF;
        return LITTLE_ENDIAN ? u | v << 16 : v | u << 16;
    }

    private void quads(Pass pass, WorldRenderer buffer, boolean textured) {
        int count = buffer.getVertexCount() / 4 * 4;
        IntBuffer source = buffer.argentum$rawIntBuffer();
        int stride = buffer.getVertexFormat().getIntegerSize();
        int color = textured ? 5 : 3;
        int light = this.packedLight();
        int[] out = this.vertices(count);
        for (int vertex = 0; vertex < count; vertex++) {
            int from = vertex * stride;
            int to = vertex * STRIDE;
            this.matrices.transformPosition(this.position.set(Float.intBitsToFloat(source.get(from)),
                    Float.intBitsToFloat(source.get(from + 1)), Float.intBitsToFloat(source.get(from + 2))));
            out[to] = Float.floatToRawIntBits(this.position.x);
            out[to + 1] = Float.floatToRawIntBits(this.position.y);
            out[to + 2] = Float.floatToRawIntBits(this.position.z);
            out[to + 3] = textured ? source.get(from + 3) : 0;
            out[to + 4] = textured ? source.get(from + 4) : 0;
            out[to + 5] = source.get(from + color);
            out[to + 6] = light;
        }
        pass.buffer.argentum$appendVertices(out, count * STRIDE);
    }

    private int[] vertices(int count) {
        if (this.vertices.length < count * STRIDE) this.vertices = new int[count * STRIDE];
        return this.vertices;
    }

    private int texture(ResourceLocation location) {
        if (location != this.lastLocation) {
            int active = GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
            try {
                this.lastTexture = TextureArrayManager.resolveTexture(location).getGlTextureId();
                this.lastLocation = location;
            } finally {
                org.lwjgl.opengl.GL13.glActiveTexture(active);
            }
        }
        return this.lastTexture;
    }

    private Pass pass(int texture) {
        for (int i = 0; i < this.passCount; i++) {
            Pass pass = this.passes.get(i);
            if (pass.matches(texture)) return pass;
        }
        if (this.passCount == this.passes.size()) this.passes.add(new Pass());
        Pass pass = this.passes.get(this.passCount++);
        pass.capture(texture);
        pass.buffer.begin(GL11.GL_QUADS, FORMAT);
        return pass;
    }

    private static final class Pass {
        private final WorldRenderer buffer = new WorldRenderer(16 * 1024);
        private int[] refs = new int[1024];
        private int refCount;
        private int texture;
        private boolean depthTest;
        private boolean depthMask;
        private int depthFunc;
        private boolean blend;
        private int sourceRgb;
        private int destinationRgb;
        private int sourceAlpha;
        private int destinationAlpha;
        private boolean alphaTest;
        private int alphaFunc;
        private float alphaRef;
        private boolean cull;

        private void capture(int texture) {
            this.texture = texture;
            this.depthTest = GlStateManager.isDepthEnabled();
            this.depthMask = GlStateManager.getDepthMask();
            this.depthFunc = GlStateManager.getDepthFunc();
            this.blend = GlStateManager.isBlendEnabled();
            this.sourceRgb = GlStateManager.getBlendSrcRgb();
            this.destinationRgb = GlStateManager.getBlendDstRgb();
            this.sourceAlpha = GlStateManager.getBlendSrcAlpha();
            this.destinationAlpha = GlStateManager.getBlendDstAlpha();
            this.alphaTest = GlStateManager.isAlphaEnabled();
            this.alphaFunc = GlStateManager.getAlphaFunc();
            this.alphaRef = GlStateManager.getAlphaRef();
            this.cull = GlStateManager.isCullEnabled();
        }

        private boolean matches(int texture) {
            return this.texture == texture
                    && this.depthTest == GlStateManager.isDepthEnabled()
                    && this.depthMask == GlStateManager.getDepthMask()
                    && this.depthFunc == GlStateManager.getDepthFunc()
                    && this.blend == GlStateManager.isBlendEnabled()
                    && this.sourceRgb == GlStateManager.getBlendSrcRgb()
                    && this.destinationRgb == GlStateManager.getBlendDstRgb()
                    && this.sourceAlpha == GlStateManager.getBlendSrcAlpha()
                    && this.destinationAlpha == GlStateManager.getBlendDstAlpha()
                    && this.alphaTest == GlStateManager.isAlphaEnabled()
                    && this.alphaFunc == GlStateManager.getAlphaFunc()
                    && this.alphaRef == GlStateManager.getAlphaRef()
                    && this.cull == GlStateManager.isCullEnabled();
        }

        private boolean instanceable() {
            return !this.alphaTest || this.alphaFunc == GL11.GL_GREATER;
        }

        private void refs(int base, int quads, int tag) {
            if (this.refs.length < (this.refCount + quads) * 2) {
                this.refs = Arrays.copyOf(this.refs, Math.max(this.refs.length * 2, (this.refCount + quads) * 2));
            }
            int tagBits = Float.floatToRawIntBits(tag);
            for (int quad = 0; quad < quads; quad++) {
                int offset = (this.refCount + quad) * 2;
                this.refs[offset] = Float.floatToRawIntBits(base + quad);
                this.refs[offset + 1] = tagBits;
            }
            this.refCount += quads;
        }

        private int order() {
            return (this.texture != 0 ? 4 : 0) | (this.depthTest ? 2 : 0) | (this.depthMask ? 1 : 0);
        }

        private void apply() {
            setDepth(this.depthTest, this.depthMask, this.depthFunc);
            setBlend(this.blend, this.sourceRgb, this.destinationRgb, this.sourceAlpha, this.destinationAlpha);
            setAlpha(this.alphaTest, this.alphaFunc, this.alphaRef);
            setCull(this.cull);
            if (this.texture != 0) {
                GlStateManager.enableTexture2D();
                GlStateManager.bindTexture(this.texture);
            } else {
                GlStateManager.disableTexture2D();
            }
        }

        private static void setDepth(boolean test, boolean mask, int func) {
            if (test) GlStateManager.enableDepth();
            else GlStateManager.disableDepth();
            GlStateManager.depthMask(mask);
            GlStateManager.depthFunc(func);
        }

        private static void setBlend(boolean enabled, int sourceRgb, int destinationRgb, int sourceAlpha, int destinationAlpha) {
            if (enabled) GlStateManager.enableBlend();
            else GlStateManager.disableBlend();
            GlStateManager.tryBlendFuncSeparate(sourceRgb, destinationRgb, sourceAlpha, destinationAlpha);
        }

        private static void setAlpha(boolean enabled, int func, float ref) {
            if (enabled) GlStateManager.enableAlpha();
            else GlStateManager.disableAlpha();
            GlStateManager.alphaFunc(func, ref);
        }

        private static void setCull(boolean enabled) {
            if (enabled) GlStateManager.enableCull();
            else GlStateManager.disableCull();
        }
    }
}
