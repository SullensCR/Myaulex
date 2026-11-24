package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.terrain.*;
import myau.argentum.render.terrain.compile.ArgentumChunkBuildContext;
import myau.platform.GlfwProbeContext;
import net.minecraft.init.*;
import org.embeddedt.embeddium.impl.gl.device.RenderDevice;
import org.embeddedt.embeddium.impl.render.chunk.ChunkRenderMatrices;
import org.embeddedt.embeddium.impl.render.viewport.*;
import org.joml.*;
import org.lwjgl.opengl.*;

public final class TerrainDrawProbe {
    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        for(int context=0;context<2;context++) for(int material=0;material<3;material++)runScene(context,material);
    }
    static void runScene(int context,int material) throws Exception {
        var sprite=CpuMeshingTest.sprite(material==1?0:material==2?128:255);
        var block=material==0?Blocks.stone:material==1?Blocks.tallgrass:Blocks.stained_glass;
        try(var fixture=new CpuMeshingTest.Fixture(block,sprite,CpuMeshingTest.model(sprite,false,false,0,16),false)) {
            var cpu=fixture.build();
            String expected=material==0?"solid":material==1?"cutout":"translucent";
            if(cpu.meshes.keySet().stream().noneMatch(pass->pass.name().equals(expected)))throw new AssertionError("material "+cpu.meshes.keySet());
            cpu.delete();
            long nativeBaseline=org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated();
            try(var gl=new GlfwProbeContext(128,128)) {
                int vao=GL30.glGenVertexArrays();GL30.glBindVertexArray(vao);
                int texture=GL11.glGenTextures(),lightTexture=GL11.glGenTextures();
                for(int unit=0;unit<2;unit++) {
                    GL13.glActiveTexture(GL13.GL_TEXTURE0+unit);GL11.glBindTexture(GL11.GL_TEXTURE_2D,unit==0?texture:lightTexture);
                    var pixels=org.lwjgl.BufferUtils.createByteBuffer(16*4);
                    for(int i=0;i<16;i++)pixels.put((byte)(unit==0?200:128)).put((byte)(unit==0?160:255)).put((byte)(unit==0?120:64)).put((byte)(unit==0&&material==1&&i<8?0:255));
                    pixels.flip();
                    GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,16,1,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
                }
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glDisable(GL11.GL_FOG); GL11.glEnable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_LIGHTING);
                int sentinel=GL15.glGenBuffers();GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,sentinel);
                GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,sentinel);
                GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER,sentinel);GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER,sentinel);
                net.minecraft.client.renderer.GlStateManager.enableAlpha();
                int callerProgram=program();GL20.glUseProgram(callerProgram);
                String state=state();
                var capturedSprites=fixture.atlas.argentum$snapshotLookup();
                ArgentumRenderSectionManager manager;
                try(var scope=new TerrainGlScope();var commands=RenderDevice.INSTANCE.createCommandList()) {
                    manager=new ArgentumRenderSectionManager(fixture.passes,fixture.world,4,commands,1,
                        ()->new ArgentumChunkBuildContext(fixture.passes,capturedSprites,fixture.context.dispatcher,false,false,3,true));
                }
                try {
                    var camera=new Vector3d(4.5,4.5,8);
                    var viewport=new Viewport((a,b,c,d,e,f)->true,camera);
                    var matrices=new ChunkRenderMatrices(new Matrix4f().ortho(-2,2,-2,2,.1f,100),new Matrix4f());
                    try(var scope=new TerrainGlScope()) {
                        manager.onChunkAdded(0,0);
                        for(int frame=0;frame<8;frame++) {
                            manager.finishAllGraphUpdates();manager.update(viewport,frame,false);
                            manager.finishAllGraphUpdates();manager.updateChunks(true);manager.uploadChunks();
                        }
                        manager.markGraphDirty();manager.update(viewport,10,false);manager.finishAllGraphUpdates();
                        GL11.glClearColor(0,0,0,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
                        for(var pass:fixture.passes.getAllKnownRenderPasses().toList())
                            manager.renderLayer(matrices,pass,new CameraTransform(camera.x,camera.y,camera.z),new CameraTransform(camera.x,camera.y,camera.z));
                        System.out.println("visible="+manager.getVisibleChunkCount()+" built="+manager.isSectionBuilt(0,0,0)+" GL error="+GL11.glGetError());
                        var image=org.lwjgl.BufferUtils.createByteBuffer(128*128*4);
                        GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,image);
                        int colored=0;for(int i=0;i<128*128;i++)if((image.get(i*4)&255)>10)colored++;
                        if(material==1 && (colored<450||colored>575))throw new AssertionError("Cutout discard pixels "+colored);
                        int sample=-1;for(int i=0;i<128*128;i++)if((image.get(i*4)&255)>10){sample=i*4;break;}
                        if(sample>=0){double red=image.get(sample)&255,green=image.get(sample+1)&255,blue=image.get(sample+2)&255;
                            if(green/red<1.4||green/red>1.8||blue/red<.24||blue/red>.36)throw new AssertionError("BLOCK0/LIGHT1 sample "+red+","+green+","+blue);}
                        if(colored<100)throw new AssertionError("No terrain pixels: "+colored);
                        System.out.println("Context "+context+" "+expected+" real common section upload/draw pixels: "+colored);
                        manager.onChunkRemoved(0,0);
                        // Reuse the same lattice with a replaced column, then discard queued work on destruction.
                        for(int cycle=0;cycle<3;cycle++){
                            manager.finishAllGraphUpdates();manager.onChunkAdded(0,0);manager.invalidateColumn(0,0);
                            for(int frame=0;frame<3;frame++){
                                manager.finishAllGraphUpdates();manager.update(viewport,20+cycle*3+frame,false);
                                manager.finishAllGraphUpdates();manager.updateChunks(true);manager.uploadChunks();
                            }
                            manager.finishAllGraphUpdates();manager.onChunkRemoved(0,0);
                        }
                        manager.onChunkAdded(0,0);manager.update(viewport,40,false);manager.finishAllGraphUpdates();manager.updateChunks(true);
                        manager.onChunkRemoved(0,0);
                        fixture.storage.set(4,4,4,Blocks.air.getDefaultState());
                        manager.onChunkAdded(0,0);manager.uploadChunks();
                        manager.update(viewport,41,false);manager.finishAllGraphUpdates();
                        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
                        for(var pass:fixture.passes.getAllKnownRenderPasses().toList())
                            manager.renderLayer(matrices,pass,new CameraTransform(camera.x,camera.y,camera.z),new CameraTransform(camera.x,camera.y,camera.z));
                        image.clear();GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,image);
                        for(int i=0;i<128*128;i++)if((image.get(i*4)&255)>10)throw new AssertionError("stale output survived unload/replacement");
                        fixture.storage.set(4,4,4,block.getDefaultState());manager.invalidateColumn(0,0);
                        manager.update(viewport,42,false);manager.finishAllGraphUpdates();manager.updateChunks(true);

                    }
                } finally {try(var scope=new TerrainGlScope()){manager.destroy();}}
                if(!state.equals(state()))throw new AssertionError("caller GL state changed\nbefore "+state+"\nafter "+state());
                net.minecraft.client.renderer.GlStateManager.disableAlpha();
                if(GL11.glIsEnabled(GL11.GL_ALPHA_TEST))throw new AssertionError("Minecraft alpha cache changed");
                if(nativeBaseline!=org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated())throw new AssertionError("native output leak");
                int error=GL11.glGetError();if(error!=0)throw new AssertionError("GL error "+error);
                GL15.glDeleteBuffers(sentinel);GL11.glDeleteTextures(texture);GL11.glDeleteTextures(lightTexture);GL30.glDeleteVertexArrays(vao);GL20.glUseProgram(0);GL20.glDeleteProgram(callerProgram);
                var task=fixture.task();
                var output=new java.util.concurrent.atomic.AtomicReference<org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildOutput>();
                var failure=new java.util.concurrent.atomic.AtomicReference<Throwable>();
                var worker=new Thread(()->{try{output.set(task.execute(fixture.context,CpuMeshingTest.token(-1)));}catch(Throwable cpuError){failure.set(cpuError);}});
                worker.start();worker.join();if(failure.get()!=null)throw new AssertionError("CPU work after GL initialization",failure.get());
                output.get().delete();
            }
        }
    }
    static int program(){
        int vertex=GL20.glCreateShader(GL20.GL_VERTEX_SHADER),fragment=GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER);
        GL20.glShaderSource(vertex,"#version 150\nvoid main(){gl_Position=vec4(0);}");GL20.glCompileShader(vertex);
        GL20.glShaderSource(fragment,"#version 150\nout vec4 color;void main(){color=vec4(1);}");GL20.glCompileShader(fragment);
        int program=GL20.glCreateProgram();GL20.glAttachShader(program,vertex);GL20.glAttachShader(program,fragment);GL20.glLinkProgram(program);
        GL20.glDeleteShader(vertex);GL20.glDeleteShader(fragment);
        if(GL20.glGetProgrami(program,GL20.GL_LINK_STATUS)==0)throw new AssertionError("caller sentinel shader");return program;
    }
    static String state(){
        var values=new java.util.ArrayList<String>();
        for(int parameter:new int[]{GL20.GL_CURRENT_PROGRAM,GL30.GL_VERTEX_ARRAY_BINDING,GL15.GL_ARRAY_BUFFER_BINDING,GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING,
            GL31.GL_COPY_READ_BUFFER,GL31.GL_COPY_WRITE_BUFFER,GL13.GL_ACTIVE_TEXTURE,GL13.GL_CLIENT_ACTIVE_TEXTURE,GL30.GL_DRAW_FRAMEBUFFER_BINDING,GL30.GL_READ_FRAMEBUFFER_BINDING,GL11.GL_MATRIX_MODE})
            values.add(parameter+"="+GL11.glGetInteger(parameter));
        for(int capability:new int[]{GL11.GL_ALPHA_TEST,GL11.GL_FOG,GL11.GL_CULL_FACE,GL11.GL_LIGHTING,GL11.GL_BLEND,GL11.GL_DEPTH_TEST,GL11.GL_POLYGON_OFFSET_FILL})values.add(capability+"="+GL11.glIsEnabled(capability));
        var viewport=org.lwjgl.BufferUtils.createIntBuffer(4);GL11.glGetIntegerv(GL11.GL_VIEWPORT,viewport);
        for(int i=0;i<4;i++)values.add("v="+viewport.get(i));
        for(int parameter:new int[]{GL11.GL_MODELVIEW_MATRIX,GL11.GL_PROJECTION_MATRIX,GL11.GL_FOG_COLOR}){
            var data=org.lwjgl.BufferUtils.createFloatBuffer(16);GL11.glGetFloatv(parameter,data);
            for(int i=0;i<(parameter==GL11.GL_FOG_COLOR?4:16);i++)values.add("f="+data.get(i));
        }
        int unit=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        for(int i=0;i<2;i++){GL13.glActiveTexture(GL13.GL_TEXTURE0+i);values.add("tex="+GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D));
            values.add("min="+GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER));values.add("mag="+GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER));}
        GL13.glActiveTexture(unit);
        return values.toString();
    }

}
