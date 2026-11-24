package myau.argentum.render.terrain.compile.pipeline;

import java.util.*;
import myau.argentum.render.entity.*;
import myau.argentum.render.terrain.*;
import myau.argentum.render.terrain.fog.ArgentumFogService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.util.ResourceLocation;
import org.embeddedt.embeddium.impl.gl.GlObject;
import org.embeddedt.embeddium.impl.gl.device.RenderDevice;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;

/** Capture API qualification with generated glyphs; actual FontRenderer is not intercepted. */
final class NameTagCaptureChecks {
    private static final ResourceLocation GLYPH = new ResourceLocation("argentum:probe_glyph");
    private static final RuntimeException FAILURE = new IllegalStateException("deliberate name-tag uploader failure");
    private static final class Uploader extends WorldVertexBufferUploader {
        int calls, nonempty, failAt;
        @Override public void draw(WorldRenderer buffer) {
            if (++calls == failAt) throw FAILURE;
            if (buffer.getVertexCount() > 0) {
                check(GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING) == 0, "name CPU arrays require VAO zero");
                check(GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING) == 0, "name CPU arrays require unbound buffer: " + GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING));
                check(!GL11.glIsEnabled(GL11.GL_NORMAL_ARRAY), "unused normal array disabled during name CPU draws");
                nonempty++;
            }
            super.draw(buffer);
        }
    }
    private static int[] glyph() {
        int[] data = new int[24];
        float[][] corners = {{-.1875f,-.25f,0,0},{-.1875f,.25f,0,1},{.1875f,.25f,1,1},{.1875f,-.25f,1,0}};
        for (int v = 0; v < 4; v++) {
            int i = v * 6; data[i] = Float.floatToRawIntBits(corners[v][0]); data[i+1] = Float.floatToRawIntBits(corners[v][1]);
            data[i+3] = Float.floatToRawIntBits(corners[v][2]); data[i+4] = Float.floatToRawIntBits(corners[v][3]); data[i+5] = -1;
        }
        return data;
    }
    private static void prepare(int texture, boolean oddAlpha) {
        LivingEntityProbe.prepareFrame();
        GlStateManager.disableDepth(); GlStateManager.depthMask(false); GlStateManager.disableCull();
        GlStateManager.enableBlend(); GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.enableAlpha(); GlStateManager.alphaFunc(oddAlpha ? GL11.GL_LEQUAL : GL11.GL_GREATER, oddAlpha ? .75f : .1f);
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE1); GlStateManager.disableTexture2D();
        OpenGlHelper.setLightmapTextureCoords(GL13.GL_TEXTURE1, 9, 13);
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0); GlStateManager.bindTexture(texture);
        GlStateManager.color(.25f, .5f, .75f, .875f);
        GL11.glTranslatef(.125f, .25f, .375f);
        ArgentumFogService.INSTANCE.capture();
    }
    private static void enqueue(NameTagBatch batch, boolean cached, NameTagQuadCache token) {
        batch.begin(new Matrix4f(), true); batch.enter(); batch.setLight(240, 240);
        GlStateManager.disableTexture2D();
        WorldRenderer background = new WorldRenderer(128);
        background.begin(GL11.GL_QUADS, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_COLOR);
        for (float[] p : new float[][]{{-.9375f,-.5f},{-.9375f,.5f},{.9375f,.5f},{.9375f,-.5f}})
            background.pos(p[0],p[1],0).color(51,51,51,128).endVertex();
        check(batch.capture(background) && !background.argentum$isBuilding() && background.getVertexCount() == 0, "background capture takes only accepted source buffer");
        GlStateManager.enableTexture2D(); check(batch.canCaptureText(), "text capture is eligible");
        int[] vertices = glyph();
        for (int label = 0; label < 2; label++) {
            batch.pushMatrix(); batch.translate(label == 0 ? -.5f : .5f, 0, 0);
            if (cached) batch.text(GLYPH, vertices, vertices.length, 0, 0, label == 0 ? 255 : 128, token);
            else if (label == 0) batch.text(GLYPH, vertices, vertices.length, 0, 0, 255);
            else {
                WorldRenderer source = new WorldRenderer(128);
                source.begin(GL11.GL_QUADS, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX_COLOR);
                for (int v = 0; v < 4; v++) {
                    int i = v * 6;
                    source.pos(Float.intBitsToFloat(vertices[i]),Float.intBitsToFloat(vertices[i+1]),0)
                        .tex(Float.intBitsToFloat(vertices[i+3]),Float.intBitsToFloat(vertices[i+4])).color(255,255,255,128).endVertex();
                }
                check(batch.capture(source) && !source.argentum$isBuilding(), "textured source capture");
            }
            batch.popMatrix();
        }
        batch.exit();
    }
    private static float[] state() {
        List<Float> values = new ArrayList<>();
        for (int name : new int[]{GL11.GL_MATRIX_MODE, GL11.GL_MODELVIEW_STACK_DEPTH, GL11.GL_TEXTURE_STACK_DEPTH,
                GL20.GL_CURRENT_PROGRAM, GL30.GL_VERTEX_ARRAY_BINDING, GL15.GL_ARRAY_BUFFER_BINDING, GL11.GL_DEPTH_FUNC, GL14.GL_BLEND_SRC_RGB,
                GL14.GL_BLEND_DST_RGB, GL14.GL_BLEND_SRC_ALPHA, GL14.GL_BLEND_DST_ALPHA, GL11.GL_ALPHA_TEST_FUNC}) values.add((float)GL11.glGetInteger(name));
        for (int name : new int[]{GL11.GL_DEPTH_TEST,GL11.GL_BLEND,GL11.GL_ALPHA_TEST,GL11.GL_CULL_FACE,GL11.GL_LIGHTING}) values.add(GL11.glIsEnabled(name) ? 1f : 0f);
        values.add(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK) ? 1f : 0f); values.add(GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF));
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE); values.add((float)active); values.add((float)GlStateManager.getActiveTextureUnit());
        for (int unit : new int[]{GL13.GL_TEXTURE0,GL13.GL_TEXTURE1,GL13.GL_TEXTURE2,GL13.GL_TEXTURE3}) {
            GL13.glActiveTexture(unit); values.add((float)GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D));
            values.add((float)GlStateManager.getBoundTexture(unit)); values.add(GL11.glIsEnabled(GL11.GL_TEXTURE_2D) ? 1f : 0f);
        }
        GL13.glActiveTexture(active);
        for (int name : new int[]{GL11.GL_MODELVIEW_MATRIX,GL11.GL_TEXTURE_MATRIX,GL11.GL_CURRENT_COLOR}) {
            var data = BufferUtils.createFloatBuffer(16); GL11.glGetFloatv(name, data);
            for (int i = 0; i < (name == GL11.GL_CURRENT_COLOR ? 4 : 16); i++) values.add(data.get(i));
        }
        var color = new org.joml.Vector4f(); GlStateManager.getCachedColor(color);
        values.add(color.x); values.add(color.y); values.add(color.z); values.add(color.w);
        for (float value : lightCoords()) values.add(value);
        float[] result = new float[values.size()]; for (int i = 0; i < result.length; i++) result[i] = values.get(i); return result;
    }
    private static float[] lightCoords() {
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        var data = BufferUtils.createFloatBuffer(4); GL11.glGetFloatv(GL11.GL_CURRENT_TEXTURE_COORDS,data);
        GL13.glActiveTexture(active);
        return new float[]{data.get(0),data.get(1),data.get(2),data.get(3)};
    }
    private static void restored(float[] before) {
        float[] after = state();
        for (int i = 0; i < before.length; i++) check(Math.abs(before[i] - after[i]) < .000001f, "name-tag caller state slot " + i + ": " + before[i] + " -> " + after[i]);
        check(GL11.glGetError() == 0, "name-tag capture GL error");
    }
    private static void empty(NameTagBatch batch) throws Exception {
        check((int)get(batch,"passCount") == 0 && (int)get(batch,"depth") == 0 && !(boolean)get(batch,"active"), "terminal name capture state cleared");
        for (Object pass : (List<?>)get(batch,"passes")) {
            WorldRenderer buffer = (WorldRenderer)get(pass,"buffer");
            check(!buffer.argentum$isBuilding() && buffer.getVertexCount() == 0 && (int)get(pass,"refCount") == 0, "all name pass ownership released");
        }
        check((int)get(get(batch,"instancing"),"tagCount") == 0, "name instance tags released");
    }
    private static byte[] pixels() {
        var data = BufferUtils.createByteBuffer(128*128*4); GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
        byte[] bytes = new byte[data.remaining()]; data.get(bytes); return bytes;
    }
    private static byte[] frame(NameTagBatch batch, int texture, boolean cached, NameTagQuadCache token, Uploader uploader, boolean oddAlpha) throws Exception {
        prepare(texture, oddAlpha); enqueue(batch, cached, token);
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE3); GL11.glMatrixMode(GL11.GL_TEXTURE);
        float[] before = state(); uploader.calls = uploader.nonempty = 0;
        String arrays = EntityCullingProbe.arrays();
        batch.end(); restored(before); empty(batch);
        check(arrays.equals(EntityCullingProbe.arrays()), "default name caller client descriptors restored");
        return pixels();
    }
    private static void compare(byte[] a, byte[] b) {
        int difference = 0, visible = 0;
        for (int p = 0; p < a.length; p++) difference = Math.max(difference, Math.abs((a[p]&255) - (b[p]&255)));
        for (int p = 0; p < a.length; p += 4) if ((a[p] | a[p+1] | a[p+2]) != 0) visible++;
        check(difference <= 1 && visible > 1000, "name CPU/instance pixels: delta=" + difference + " visible=" + visible);
        System.out.println("name capture CPU/instance RGBA max delta=" + difference + ", visible=" + visible);
    }
    private static void foreground(byte[] data) {
        int red = (64*128+26)*4, green = (64*128+38)*4, dim = (64*128+90)*4;
        check((data[red]&255) > 240 && (data[red+1]&255) < 10, "first generated glyph has red pixels");
        check((data[green+1]&255) > 240 && (data[green]&255) < 10, "first generated glyph has green pixels");
        check((data[dim]&255) > 100 && (data[dim]&255) < 200 && (data[dim+1]&255) < 40, "second generated glyph has reduced alpha");
    }
    private static int[] resources(NameTagBatch batch) throws Exception {
        Object backend = get(batch,"instancing"), geometry = get(backend,"geometry"); List<Integer> ids = new ArrayList<>();
        ids.add((int)get(backend,"quadTexture")); ids.add((int)get(backend,"tagTexture"));
        ids.add(((GlObject)get(geometry,"vertexBuffer")).handle()); ids.add(((GlObject)get(geometry,"instanceBuffer")).handle());
        for (Object program : ((Map<?,?>)get(backend,"programs")).values()) ids.add(((GlObject)program).handle());
        return ids.stream().mapToInt(Integer::intValue).toArray();
    }
    private static Matrix4f driverMatrix() {
        var data=BufferUtils.createFloatBuffer(16); GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX,data); return new Matrix4f(data);
    }
    private static void matrixMatches(NameTagBatch batch,String label) throws Exception {
        check(driverMatrix().equals((Matrix4fc)get(batch,"matrices"),.00001f),"name matrix hook "+label);
    }
    private static byte[] platformFrame(NameTagBatch batch,int texture,boolean capture) throws Exception {
        prepare(texture,false);
        batch.begin(driverMatrix(),capture); if(capture)batch.enter();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW); GlStateManager.pushMatrix(); GlStateManager.loadIdentity();
        GlStateManager.translate(.0625f,-.03125f,0); GlStateManager.translate(.03125,.03125,0.0);
        GlStateManager.scale(.875f,.875f,1); GlStateManager.scale(1.0,1.0,1.0);
        GlStateManager.rotate(19,2,3,4);
        var multiply=BufferUtils.createFloatBuffer(20); multiply.position(4);
        new Matrix4f().translation(.03125f,0,0).get(multiply);
        GlStateManager.multMatrix(multiply); check(multiply.position()==4,"name matrix buffer position preserved");
        if(capture)matrixMatches(batch,"composed float/double transforms, nonunit rotation and offset multiply");
        Matrix4f model=driverMatrix();
        GlStateManager.matrixMode(GL11.GL_PROJECTION); GlStateManager.pushMatrix(); GlStateManager.loadIdentity();
        GlStateManager.translate(.25f,.5f,0); GlStateManager.scale(2f,3f,1f); GlStateManager.popMatrix();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        if(capture)check(model.equals((Matrix4fc)get(batch,"matrices"),.00001f),"projection operations do not alter captured model-view");

        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,19,23);
        float[] lightCoordinates=lightCoords();
        check(lightCoordinates[0]==19 && lightCoordinates[1]==23,"actual driver light update");
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.defaultTexUnit,.375f,.625f);
        if(capture)check((float)get(batch,"lightU")==19 && (float)get(batch,"lightV")==23,"only lightmap unit affects captured light");

        Tessellator tessellator=new Tessellator(256); WorldRenderer source=tessellator.getWorldRenderer();
        GlStateManager.disableTexture2D(); source.begin(GL11.GL_QUADS,net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_COLOR);
        float[][] corners={{-.625f,-.5f},{-.625f,.5f},{.625f,.5f},{.625f,-.5f}};
        for(float[] p:corners)source.pos(p[0],p[1],0).color(51,51,51,128).endVertex();
        tessellator.draw(); check(!source.argentum$isBuilding() && source.getVertexCount()==0,"actual tessellator source released");
        if(capture) {
            check((int)get(batch,"passCount")==1,"actual tessellator background intercepted");
            WorldRenderer output=(WorldRenderer)get(((List<?>)get(batch,"passes")).get(0),"buffer");
            var data=output.argentum$rawIntBuffer(); Vector3f expected=new Vector3f();
            int light=java.nio.ByteOrder.nativeOrder()==java.nio.ByteOrder.LITTLE_ENDIAN?19|23<<16:23|19<<16;
            for(int i=0;i<4;i++) {
                model.transformPosition(expected.set(corners[i][0],corners[i][1],0));
                check(Math.abs(Float.intBitsToFloat(data.get(i*7))-expected.x)<.00001f && Math.abs(Float.intBitsToFloat(data.get(i*7+1))-expected.y)<.00001f && Math.abs(Float.intBitsToFloat(data.get(i*7+2))-expected.z)<.00001f,"tessellator captured actual driver transform "+i);
                check(data.get(i*7+6)==light,"tessellator captured actual platform light");
            }
        }
        GlStateManager.enableTexture2D(); source.begin(GL11.GL_QUADS,net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX_COLOR);
        int[] vertices=glyph();
        for(int i=0;i<4;i++) {int p=i*6;source.pos(Float.intBitsToFloat(vertices[p]),Float.intBitsToFloat(vertices[p+1]),0).tex(Float.intBitsToFloat(vertices[p+3]),Float.intBitsToFloat(vertices[p+4])).color(255,255,255,255).endVertex();}
        tessellator.draw(); GlStateManager.popMatrix();
        if(capture)matrixMatches(batch,"pop restores incoming camera");
        if(capture)batch.exit();
        float[] before=state(); String arrays=EntityCullingProbe.arrays(); batch.end(); restored(before);
        check(arrays.equals(EntityCullingProbe.arrays()),"platform capture preserves complete client descriptors");empty(batch);
        return pixels();
    }
    private static void platformChecks(ArgentumWorldRenderer owner,NameTagBatch batch,int texture) throws Exception {
        compare(platformFrame(batch,texture,false),platformFrame(batch,texture,true));
        prepare(texture,false); batch.begin(driverMatrix(),true); batch.enter();
        GlStateManager.pushMatrix(); GlStateManager.translate(.125f,0,0);
        batch.enter(); GlStateManager.translate(0,.125,0.0); matrixMatches(batch,"nested capture entry");
        batch.exit(); GlStateManager.popMatrix(); matrixMatches(batch,"nested capture exit"); batch.exit(); batch.end();
        prepare(texture,false); batch.begin(driverMatrix(),true); batch.enter();
        Matrix4f beforeUnderflow=driverMatrix();int stackDepth=GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH);
        GlStateManager.popMatrix(); check(!batch.canCaptureText(),"matrix underflow falls back conservatively");
        check(GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH)==stackDepth-1,"driver still receives pop against caller-owned stack");
        GL11.glPushMatrix();var restore=BufferUtils.createFloatBuffer(16);beforeUnderflow.get(restore);GL11.glLoadMatrixf(restore);
        batch.exit();batch.end();
        for(boolean preserve:new boolean[]{false,true}) {
            prepare(texture,false);batch.begin(driverMatrix(),true);batch.enter();
            Object backend=owner.getModelInstancer();boolean wasActive=(boolean)get(backend,"batchActive");
            set(backend,myau.argentum.render.entity.instancing.ModelInstancer.class,"batchActive",true);
            Matrix4f incoming=driverMatrix();
            try(var capture=owner.getEntityInstancing().beginEntity(new EntityArmorStand(null),new net.minecraft.client.model.ModelBase(){},GLYPH,false,preserve,0,0,0,0,0,0)) {
                check(capture!=null,"real CPU entity capture opens alongside names");
                GlStateManager.pushMatrix();GlStateManager.translate(.125f,.25f,0);GlStateManager.rotate(17,0,0,1);GlStateManager.scale(.75,1.25,1.0);
                matrixMatches(batch,"entity/name coexistence preserve="+preserve);
                if(!preserve)check(incoming.equals(driverMatrix(),.00001f),"suppressed entity transforms do not reach driver or name capture");
                GlStateManager.popMatrix();matrixMatches(batch,"entity/name coexistence pop");
            } finally {
                owner.getEntityInstancing().discardBatch();set(backend,myau.argentum.render.entity.instancing.ModelInstancer.class,"batchActive",wasActive);
                batch.exit();batch.end();
            }
        }
        compare(platformFrame(batch,texture,false),platformFrame(batch,texture,true));
        System.out.println("Name platform GPU: actual matrix/float/double/rotation/multiply calls and buffer position, projection isolation, light-unit driver/capture values, tessellator ownership/pixels, nested scopes, entity suppression/preservation, underflow fallback/recovery and caller state passed");
    }
    @SuppressWarnings("unchecked") static ArgentumWorldRenderer run(Minecraft mc, RenderGlobal global, EntityArmorStand camera,
            ArgentumWorldRenderer owner, TextureManager textures, LivingEntityProbe.CowRenderer cowRenderer) throws Exception {
        int originalMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE); float[] oldLight = lightCoords();
        int originalVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING), originalArray = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        GL30.glBindVertexArray(0); GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);
        var descriptors = BufferUtils.createFloatBuffer(256);
        GL11.glVertexPointer(2,GL11.GL_FLOAT,8,descriptors);
        GL11.glNormalPointer(GL11.GL_FLOAT,12,descriptors); GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
        GL13.glClientActiveTexture(GL13.GL_TEXTURE3); GL11.glTexCoordPointer(2,GL11.GL_FLOAT,8,descriptors); GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); GL11.glLoadIdentity(); GL11.glOrtho(-1,1,-1,1,-1,1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix();
        DynamicTexture glyph = new DynamicTexture(2,1); glyph.getTextureData()[0] = 0xffff0000; glyph.getTextureData()[1] = 0xff00ff00; glyph.updateDynamicTexture(); textures.loadTexture(GLYPH,glyph);
        int host2 = GL11.glGenTextures(), host3 = GL11.glGenTextures();
        for (int unit : new int[]{GL13.GL_TEXTURE2,GL13.GL_TEXTURE3}) { GlStateManager.setActiveTexture(unit); GlStateManager.bindTexture(unit == GL13.GL_TEXTURE2 ? host2 : host3); GlStateManager.disableTexture2D(); }
        NameTagBatch batch = owner.getNameTagBatch(); Uploader uploader = new Uploader(); Object oldUploader = get(batch,"uploader");
        set(batch,NameTagBatch.class,"uploader",uploader); NameTagQuadCache token = new NameTagQuadCache();
        try {
            platformChecks(owner,batch,glyph.getGlTextureId());
            byte[] cpu = frame(batch,glyph.getGlTextureId(),false,token,uploader,false); check(uploader.nonempty == 2,"CPU background/text passes");
            byte[] gpu = frame(batch,glyph.getGlTextureId(),true,token,uploader,false); check(uploader.nonempty == 1,"instanced text keeps only background CPU draw"); compare(cpu,gpu); foreground(cpu); foreground(gpu);
            compare(frame(batch,glyph.getGlTextureId(),true,token,uploader,true),frame(batch,glyph.getGlTextureId(),false,token,uploader,true));
            check(uploader.nonempty == 2,"unsupported alpha function retains CPU text");

            prepare(glyph.getGlTextureId(),false); enqueue(batch,true,token);
            int program = ((GlObject)((Map<?,?>)get(get(batch,"instancing"),"programs")).values().iterator().next()).handle();
            String defaultArrays = EntityCullingProbe.arrays();
            int vao = GL30.glGenVertexArrays(), array = GL15.glGenBuffers(); GL30.glBindVertexArray(vao); GL20.glUseProgram(program);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,array); GL15.glBufferData(GL15.GL_ARRAY_BUFFER,128,GL15.GL_STATIC_DRAW);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE3); GL11.glMatrixMode(GL11.GL_TEXTURE);
            float[] before = state(); String hostArrays = EntityCullingProbe.arrays(); uploader.calls = 0; uploader.failAt = 2;
            try { batch.end(); throw new AssertionError("name-tag upload failure not raised"); }
            catch (RuntimeException failure) { check(failure == FAILURE,"original name-tag exception retained"); }
            finally { uploader.failAt = 0; }
            restored(before); empty(batch); check(hostArrays.equals(EntityCullingProbe.arrays()),"nonzero VAO descriptors restored");
            GL20.glUseProgram(0); GL30.glBindVertexArray(0); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);
            check(defaultArrays.equals(EntityCullingProbe.arrays()),"VAO-zero descriptors restored beneath nonzero caller");
            GL30.glDeleteVertexArrays(vao); GL15.glDeleteBuffers(array);
            compare(cpu,frame(batch,glyph.getGlTextureId(),true,token,uploader,false));

            prepare(glyph.getGlTextureId(),false); batch.begin(new Matrix4f(),true); batch.enter();
            GlStateManager.disableTexture2D(); int[] decoration = new int[16]; batch.text(null,decoration,16,0,0,128);
            WorldRenderer unknown = new WorldRenderer(64); unknown.begin(GL11.GL_LINES,net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_COLOR);
            unknown.pos(0,0,0).color(255,255,255,255).endVertex(); unknown.pos(1,0,0).color(255,255,255,255).endVertex();
            check(!batch.capture(unknown) && unknown.argentum$isBuilding() && unknown.getVertexCount() == 2,"unsupported source remains caller-owned after flush");
            check((boolean)get(batch,"active") && (int)get(batch,"depth") == 1 && (int)get(batch,"passCount") == 0,"mid-capture flush preserves capture scope");
            unknown.finishDrawing(); unknown.reset(); batch.exit(); batch.end(); empty(batch);
            compare(cpu,frame(batch,glyph.getGlTextureId(),true,token,uploader,false));

            int[] ids = resources(batch);
            try (var scope = new TerrainGlScope(); var commands = RenderDevice.INSTANCE.createCommandList()) { owner.getModelInstancer().close(commands); owner.getEntityShadowBatch().close(commands); }
            check(!owner.getModelInstancer().isInitialized() && !owner.getEntityShadowBatch().isInitialized() && batch.isInitialized(),"name-only resource retirement path");
            global.loadRenderers();
            for (int i = 0; i < ids.length; i++) check(i < 2 ? !GL11.glIsTexture(ids[i]) : i < 4 ? !GL15.glIsBuffer(ids[i]) : !GL20.glIsProgram(ids[i]),"owner reload retires name resource " + i);
            empty(batch); owner = global.getArgentumTerrain(); cowRenderer.owner = owner; batch = owner.getNameTagBatch();
            oldUploader = get(batch,"uploader"); set(batch,NameTagBatch.class,"uploader",uploader);
            for (int i = 0; i < 60; i++) { global.setupTerrain(camera,.5,null,600+i,false); Thread.sleep(2); }
            set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);
            compare(cpu,frame(batch,glyph.getGlTextureId(),true,token,uploader,false));
            System.out.println("NameTagBatch capture: mixed CPU/GPU equivalence, alpha fallback, caller state, partial failure/recovery, mid-capture fallback and name-only reload/cache reupload passed; production font/name hooks remain inactive");
            return owner;
        } finally {
            set(batch,NameTagBatch.class,"uploader",oldUploader); batch.discard();
            ((Map<ResourceLocation,ITextureObject>)get(textures,"mapTextureObjects")).remove(GLYPH); glyph.deleteGlTexture();
            GlStateManager.deleteTexture(host2); GlStateManager.deleteTexture(host3);
            OpenGlHelper.setLightmapTextureCoords(GL13.GL_TEXTURE1,oldLight[0],oldLight[1]);
            GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix(); GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix(); GL11.glMatrixMode(originalMode);
            GL30.glBindVertexArray(0); GL11.glPopClientAttrib(); GL30.glBindVertexArray(originalVao); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,originalArray);
            java.lang.ref.Reference.reachabilityFence(descriptors);
            LivingEntityProbe.prepareFrame();
        }
    }
}
