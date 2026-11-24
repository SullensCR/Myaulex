package myau.argentum.render.terrain.compile.pipeline;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.*;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.passive.EntityCow;
import net.minecraft.init.Blocks;
import net.minecraft.util.*;
import org.embeddedt.embeddium.impl.gl.GlObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;

/** Real RenderGlobal/Render shadow path with generated texture and floor. */
final class ShadowEntityChecks {
    private static final ResourceLocation TEXTURE = new ResourceLocation("textures/misc/shadow.png");
    private static final class Uploader extends WorldVertexBufferUploader {
        int calls;
        @Override public void draw(WorldRenderer buffer) { calls++; super.draw(buffer); }
    }
    private static final class ShadowCowRenderer extends RenderCow {
        ShadowCowRenderer(RenderManager manager) { super(manager, new net.minecraft.client.model.ModelCow(), .7f); }
        @Override protected boolean canRenderName(EntityCow cow) { return false; }
    }
    private static byte[] frame(RenderGlobal global, EntityArmorStand camera, ArgentumWorldRenderer owner,
            Uploader uploader, boolean models) throws Exception {
        set(null, Config.class, "entityInstancing", models);
        prepare();
        uploader.calls = 0;
        global.renderEntities(camera, LivingEntityProbe.FRUSTUM, .5f);
        check(!owner.getEntityShadowBatch().isActive(), "shadow frame terminal discard");
        check(((myau.argentum.api.render.instancing.InstanceDataBuffer)get(owner.getEntityShadowBatch(), "instances")).count() == 0, "shadow CPU records released");
        check(!owner.getModelInstancer().isBatchActive(), "model batch terminal discard");
        LivingEntityProbe.cacheChecks();
        return pixels();
    }
    private static void prepare() {
        LivingEntityProbe.prepareFrame();
        GlStateManager.alphaFunc(GL11.GL_GREATER, .1f);
        GlStateManager.rotate(55, 1, 0, 0);
        GL11.glClearColor(1, 1, 1, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
    }
    private static byte[] pixels() {
        ByteBuffer pixels = BufferUtils.createByteBuffer(128 * 128 * 4);
        GL11.glReadPixels(0, 0, 128, 128, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        byte[] data = new byte[pixels.remaining()]; pixels.get(data);
        check(GL11.glGetError() == 0, "shadow frame GL error");
        return data;
    }
    private static int dark(byte[] pixels) {
        int count = 0;
        for (int p = 0; p < pixels.length; p += 4) if ((pixels[p] & 255) < 250) count++;
        return count;
    }
    private static void compare(byte[] actual, byte[] vanilla) {
        int max = 0, changed = 0;
        for (int p = 0; p < actual.length; p += 4) {
            if (((actual[p] & 255) < 250) != ((vanilla[p] & 255) < 250)) changed++;
            for (int c = 0; c < 3; c++) max = Math.max(max, Math.abs((actual[p+c] & 255) - (vanilla[p+c] & 255)));
        }
        check(changed <= 4 && max <= 3, "shadow vanilla RGB/silhouette parity: " + max + "/" + changed);
        System.out.println("shadow parity max RGB delta=" + max + ", silhouette difference=" + changed + ", pixels=" + dark(actual));
    }
    private static int[] programs(ArgentumWorldRenderer owner) throws Exception {
        return ((Map<?,?>)get(owner.getEntityShadowBatch(), "programs")).values().stream().mapToInt(p -> ((GlObject)p).handle()).toArray();
    }
    private static int[] buffers(ArgentumWorldRenderer owner) throws Exception {
        Object geometry = get(owner.getEntityShadowBatch(), "geometry");
        return new int[]{((GlObject)get(geometry, "vertexBuffer")).handle(), ((GlObject)get(geometry, "instanceBuffer")).handle()};
    }
    private static void gpuRecords(ArgentumWorldRenderer owner) throws Exception {
        int previous = GL11.glGetInteger(GL31.GL_COPY_READ_BUFFER);
        try {
            GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, buffers(owner)[1]);
            int bytes = GL15.glGetBufferParameteri(GL31.GL_COPY_READ_BUFFER, GL15.GL_BUFFER_SIZE);
            check(bytes > 40 && bytes % 40 == 0, "multiple 10-float shadow records uploaded");
            ByteBuffer data = BufferUtils.createByteBuffer(bytes);
            GL15.glGetBufferSubData(GL31.GL_COPY_READ_BUFFER, 0, data);
            boolean left = false, right = false;
            for (int offset = 0; offset < bytes; offset += 40) {
                float x = data.getFloat(offset);
                left |= x < 0; right |= x > 0;
                check(data.getFloat(offset + 36) > 0 && data.getFloat(offset + 36) <= 1, "uploaded shadow opacity");
            }
            check(left && right, "shared instance stream contains both real cows");
            System.out.println("shadow GPU records=" + bytes / 40 + ", both cows in one shared instance stream");
        } finally { GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, previous); }
    }
    private static void callShadow(RenderCow renderer, EntityCow cow, RenderManager manager) throws Exception {
        double x = cow.lastTickPosX + (cow.posX - cow.lastTickPosX) * .5 - (double)get(manager, "renderPosX");
        double y = cow.lastTickPosY + (cow.posY - cow.lastTickPosY) * .5 - (double)get(manager, "renderPosY");
        double z = cow.lastTickPosZ + (cow.posZ - cow.lastTickPosZ) * .5 - (double)get(manager, "renderPosZ");
        renderer.doRenderShadowAndFire(cow, x, y, z, 0, .5f);
    }
    @SuppressWarnings("unchecked") static ArgentumWorldRenderer run(CpuMeshingTest.Fixture fixture, Minecraft mc,
            RenderGlobal global, EntityArmorStand camera, ArgentumWorldRenderer owner, RenderManager manager,
            TextureManager textures, LivingEntityProbe.CowRenderer originalRenderer) throws Exception {
        List<net.minecraft.entity.Entity> entities = new ArrayList<>(fixture.world.loadedEntityList);
        boolean oldShadows = mc.gameSettings.entityShadows, oldModels = Config.entityInstancing();
        Map<Class<?>,Render<?>> renderers = (Map<Class<?>,Render<?>>)get(manager, "entityRenderMap");
        Map<ResourceLocation,ITextureObject> textureMap = (Map<ResourceLocation,ITextureObject>)get(textures, "mapTextureObjects");
        ITextureObject oldTexture = textureMap.get(TEXTURE);
        Map<BlockPos,net.minecraft.block.state.IBlockState> floor = new HashMap<>();
        DynamicTexture shadow = new DynamicTexture(32, 32);
        Field uploaderField = Tessellator.class.getDeclaredField("vboUploader"); uploaderField.setAccessible(true);
        Object oldUploader = uploaderField.get(Tessellator.getInstance()); Uploader uploader = new Uploader();
        try {
            for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
                double radius = Math.hypot((x - 15.5) / 15.5, (y - 15.5) / 15.5);
                shadow.getTextureData()[y * 32 + x] = (int)(255 * Math.max(0, 1 - radius)) << 24;
            }
            shadow.updateDynamicTexture(); textures.loadTexture(TEXTURE, shadow);
            GlStateManager.bindTexture(shadow.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            for (int x = 1; x <= 8; x++) for (int z = 2; z <= 6; z++) {
                BlockPos pos = new BlockPos(x, 3, z); floor.put(pos, fixture.storage.get(x, 3, z));
                fixture.storage.set(x, 3, z, Blocks.stone.getDefaultState());
            }
            ShadowCowRenderer renderer = new ShadowCowRenderer(manager);
            for (ModelRenderer part : renderer.getMainModel().boxList) part.showModel = false;
            renderers.put(EntityCow.class, renderer);
            EntityCow a = new EntityCow(fixture.world), b = new EntityCow(fixture.world);
            LivingEntityProbe.place(a, 3.1, 4.05, 4.4); a.ticksExisted = 1; a.lastTickPosX = 2.9;
            LivingEntityProbe.place(b, 6.1, 4.05, 4.4); b.ticksExisted = 1; b.setGrowingAge(-100);
            fixture.world.loadedEntityList.clear(); fixture.world.loadedEntityList.addAll(List.of(a, b));
            mc.gameSettings.entityShadows = true; manager.setRenderShadow(true);
            uploaderField.set(Tessellator.getInstance(), uploader);
            byte[] captured = frame(global, camera, owner, uploader, false);
            check(dark(captured) > 30 && uploader.calls == 0, "shadow pixels without immediate Tessellator submissions");
            check((int)get(owner.getEntityInstancing(), "instanceCount") == 0, "shadows independent of disabled model instancing");
            gpuRecords(owner);
            set(owner.getEntityShadowBatch(), owner.getEntityShadowBatch().getClass(), "supported", false);
            byte[] vanilla = frame(global, camera, owner, uploader, false);
            check(uploader.calls == 2, "inactive shadow backend uses real vanilla submission per cow");
            compare(captured, vanilla);
            set(owner.getEntityShadowBatch(), owner.getEntityShadowBatch().getClass(), "supported", true);
            compare(frame(global, camera, owner, uploader, true), vanilla);
            mc.gameSettings.entityShadows = false;
            check(dark(frame(global, camera, owner, uploader, false)) == 0 && uploader.calls == 0, "vanilla shadow option gates both paths");
            mc.gameSettings.entityShadows = true;

            prepare(); owner.beginEntityBatch(false);
            owner.getModelInstancer().setShadowPass(true);
            callShadow(renderer, a, manager);
            check(((myau.argentum.api.render.instancing.InstanceDataBuffer)get(owner.getEntityShadowBatch(), "instances")).count() == 0, "external shadow pass suppresses blob records");
            owner.getModelInstancer().setShadowPass(false); owner.flushEntityBatch();
            check(dark(pixels()) == 0, "external shadow pass has no blob pixels");

            prepare(); uploader.calls = 0;
            callShadow(renderer, a, manager);
            check(dark(pixels()) > 20 && uploader.calls == 1, "direct inactive-owner shadow uses vanilla");

            prepare();
            int program = programs(owner)[0], vao = GL30.glGenVertexArrays();
            GL20.glUseProgram(program); GL30.glBindVertexArray(vao);
            GlStateManager.color(.2f, .3f, .4f, .5f); GlStateManager.enableBlend(); GlStateManager.depthMask(false);
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            try {
                owner.beginEntityBatch(false); callShadow(renderer, a, manager); owner.flushEntityBatch();
                check(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == program && GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING) == vao, "shadow caller program/VAO restored");
                check(GL11.glIsEnabled(GL11.GL_BLEND) && !GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK), "shadow caller blend/depth mask restored");
                check(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE) == OpenGlHelper.lightmapTexUnit, "shadow caller texture unit restored");
                var color = BufferUtils.createFloatBuffer(4); GL11.glGetFloatv(GL11.GL_CURRENT_COLOR, color);
                check(Math.abs(color.get(0) - .2f) < .0001 && Math.abs(color.get(3) - .5f) < .0001, "shadow caller color restored");
            } finally { GL20.glUseProgram(0); GL30.glBindVertexArray(0); GL30.glDeleteVertexArrays(vao); }
            LivingEntityProbe.prepareFrame(); LivingEntityProbe.cacheChecks();

            ITextureObject fault = new ITextureObject() {
                public void setBlurMipmap(boolean a, boolean b) {} public void restoreLastBlurMipmap() {}
                public void loadTexture(net.minecraft.client.resources.IResourceManager resources) {}
                public int getGlTextureId() { throw new IllegalStateException("deliberate shadow texture failure"); }
            };
            textureMap.put(TEXTURE, fault);
            try {
                check(dark(frame(global, camera, owner, uploader, false)) == 0, "failed shadow flush drops current records");
                check(!(boolean)get(owner.getEntityShadowBatch(), "supported"), "shadow failure disables backend");
            } finally { textureMap.put(TEXTURE, shadow); }
            compare(frame(global, camera, owner, uploader, false), vanilla);
            check(uploader.calls == 2, "shadow failure restores vanilla on next frame");

            int[] oldPrograms = programs(owner), oldBuffers = buffers(owner);
            global.loadRenderers();
            for (int id : oldPrograms) check(!GL20.glIsProgram(id), "shadow reload deletes program");
            for (int id : oldBuffers) check(!GL15.glIsBuffer(id), "shadow reload deletes buffer");
            owner = global.getArgentumTerrain(); originalRenderer.owner = owner;
            for (int i = 0; i < 60; i++) { global.setupTerrain(camera, .5, null, 400 + i, false); Thread.sleep(2); }
            set(global, RenderGlobal.class, "renderEntitiesStartupCounter", 0);
            compare(frame(global, camera, owner, uploader, false), vanilla);
            check(uploader.calls == 0 && owner.getEntityShadowBatch().isInitialized(), "shadow reload reinitializes real GPU path");
            System.out.println("Real shadow production drawing: disabled/enabled models, child/interpolation, option/direct fallback, external-pass suppression, caller state, failure fallback and reload passed");
            return owner;
        } finally {
            uploaderField.set(Tessellator.getInstance(), oldUploader);
            renderers.put(EntityCow.class, originalRenderer);
            fixture.world.loadedEntityList.clear(); fixture.world.loadedEntityList.addAll(entities);
            for (var entry : floor.entrySet()) fixture.storage.set(entry.getKey().getX(), 3, entry.getKey().getZ(), entry.getValue());
            manager.setRenderShadow(false); mc.gameSettings.entityShadows = oldShadows;
            set(null, Config.class, "entityInstancing", oldModels);
            if (oldTexture == null) textureMap.remove(TEXTURE); else textureMap.put(TEXTURE, oldTexture);
            shadow.deleteGlTexture(); LivingEntityProbe.prepareFrame();
        }
    }
}
