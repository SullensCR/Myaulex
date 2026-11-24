package myau.argentum.render.entity.instancing;

import myau.argentum.api.render.instancing.*;
import myau.argentum.render.terrain.TerrainGlScope;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.*;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.util.ResourceLocation;
import org.embeddedt.embeddium.impl.gl.device.*;
import org.embeddedt.embeddium.impl.gl.shader.*;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkFogMode;
import org.embeddedt.embeddium.impl.render.shader.ShaderLoader;
import org.joml.*;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import java.awt.image.BufferedImage;
import java.util.*;

/** Real batcher, generated model/textures and actual entity shader; no entity capture or Minecraft loop. */
public final class InstanceBatcherProbe {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static void set(Object object,String name,Object value)throws Exception{
        var f=Minecraft.class.getDeclaredField(name);f.setAccessible(true);f.set(object,value);
    }
    static DynamicTexture white(){
        var image=new BufferedImage(4,4,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<4;y++)for(int x=0;x<4;x++)image.setRGB(x,y,-1);
        return new DynamicTexture(image);
    }
    static int handle(StandardVertexStream stream,String name)throws Exception{
        var field=StandardVertexStream.class.getDeclaredField(name);field.setAccessible(true);
        return ((org.embeddedt.embeddium.impl.gl.GlObject)field.get(stream)).handle();
    }
    static GlProgram<InstanceShader> program(){
        var constants=ShaderConstants.builder().add("TEXTURE_ARRAY").build();
        var v=ShaderLoader.loadShader(ShaderType.VERTEX,"argentum:entity_instancing.vert",constants);
        var f=ShaderLoader.loadShader(ShaderType.FRAGMENT,"argentum:entity_instancing.frag",constants);
        try{return GlProgram.builder("argentum:batcher_probe").attachShader(v).attachShader(f)
            .bindAttributes(InstancedVertexFormats.ENTITY_VERTEX,0)
            .bindAttributes(InstancedVertexFormats.ENTITY_INSTANCE,InstancedVertexFormats.ENTITY_VERTEX.getAttributes().size())
            .link(binding->new InstanceShader(binding,true,ChunkFogMode.NONE));
        }finally{v.delete();f.delete();}
    }
    static int standardProgram(){
        int v=GL20.glCreateShader(GL20.GL_VERTEX_SHADER),f=GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER);
        GL20.glShaderSource(v,"#version 120\nvarying vec4 c;void main(){gl_Position=gl_ModelViewProjectionMatrix*gl_Vertex;c=gl_Color;}");
        GL20.glShaderSource(f,"#version 120\nvarying vec4 c;void main(){gl_FragColor=c;}");
        GL20.glCompileShader(v);GL20.glCompileShader(f);
        check(GL20.glGetShaderi(v,GL20.GL_COMPILE_STATUS)!=0,GL20.glGetShaderInfoLog(v));
        check(GL20.glGetShaderi(f,GL20.GL_COMPILE_STATUS)!=0,GL20.glGetShaderInfoLog(f));
        int p=GL20.glCreateProgram();GL20.glAttachShader(p,v);GL20.glAttachShader(p,f);GL20.glLinkProgram(p);
        GL20.glDeleteShader(v);GL20.glDeleteShader(f);check(GL20.glGetProgrami(p,GL20.GL_LINK_STATUS)!=0,GL20.glGetProgramInfoLog(p));return p;
    }
    static String state(){
        return GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)+":"+GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)+":"
            +GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)+":"+GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING)+":"
            +GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)+":"+GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE)+":"
            +GL11.glIsEnabled(GL11.GL_BLEND)+":"+GL11.glIsEnabled(GL11.GL_CULL_FACE)+":"+GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)+":"
            +GlStateManager.getActiveTextureUnit()+":"+GlStateManager.getBoundTexture(GL13.GL_TEXTURE0)+":"+GlStateManager.getBoundTexture(GL13.GL_TEXTURE1);
    }
    static void restored(String expected){
        check(expected.equals(state()),"caller state: "+expected+" != "+state());
        GlStateManager.disableBlend();check(!GL11.glIsEnabled(GL11.GL_BLEND),"blend cache");GlStateManager.enableBlend();
        GlStateManager.depthMask(true);check(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),"depth cache");GlStateManager.depthMask(false);
        GlStateManager.disableCull();check(!GL11.glIsEnabled(GL11.GL_CULL_FACE),"cull cache");GlStateManager.enableCull();
        check(GL11.glGetError()==0,"GL error");
    }
    static void clear(){
        GL11.glDepthMask(true);GL11.glEnable(GL11.GL_DEPTH_TEST);GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDisable(GL11.GL_FOG);GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glClearColor(0,0,0,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glLoadIdentity();GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glLoadIdentity();
    }
    static void pixel(int x,int y,int mask){
        var b=BufferUtils.createByteBuffer(4);GL11.glReadPixels(x,y,1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,b);
        for(int i=0;i<3;i++)check((mask&(1<<i))!=0?(b.get(i)&255)>20:(b.get(i)&255)<5,"pixel "+x+","+y+" channel "+i+" = "+(b.get(i)&255));
    }
    static void add(InstanceBatcher.TextureBatch batch,InstanceGeometry geometry,float x,float y,Vector4f color){
        batch.add(geometry,new Matrix4f().translation(x,y,0),240,240,0,color,0,new Vector4f(0),null);
    }
    public static void main(String[] args)throws Exception{for(int cycle=0;cycle<2;cycle++)run(cycle);}
    static void run(int cycle)throws Exception{
        try(var context=new GlfwProbeContext(128,128)){
            try {
            var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);
            var mc=(Minecraft)((sun.misc.Unsafe)f.get(null)).allocateInstance(Minecraft.class);
            set(null,"theMinecraft",mc);mc.gameSettings=new net.minecraft.client.settings.GameSettings();
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
            var registry=new TextureManager(null);set(mc,"renderEngine",registry);
            var source=white();var atlas=white();var light=white();
            var location=new ResourceLocation("probe:batch");registry.loadTexture(location,source);registry.loadTexture(TextureMap.locationBlocksTexture,atlas);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);GlStateManager.bindTexture(atlas.getGlTextureId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
            int sentinel=GL11.glGenTextures();GlStateManager.bindTexture(sentinel);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE1);GlStateManager.bindTexture(light.getGlTextureId());
            // A recreated context starts with driver defaults, while Minecraft's Java caches survive.
            GlStateManager.disableBlend();GlStateManager.enableBlend();
            GlStateManager.disableCull();GlStateManager.enableCull();
            GlStateManager.depthMask(true);GlStateManager.depthMask(false);
            int vao=GL30.glGenVertexArrays();GL30.glBindVertexArray(vao);
            int buffer=GL15.glGenBuffers();GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,buffer);GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,buffer);
            int caller=standardProgram();GL20.glUseProgram(caller);String before=state();
            var batches=new InstanceBatcher();var stream=new StandardVertexStream();var arrays=new TextureArrayManager();
            var model=new ModelBase(){};var part=new ModelRenderer(model);part.addBox(-1,-1,-1,2,2,2);
            var geometry=batches.model(model).getGeometry(part,.15f);var program=program();
            try{
                try(var scope=new TerrainGlScope();var commands=RenderDevice.INSTANCE.createCommandList()){
                    check(arrays.initialize(),"array support");arrays.bindFallback();clear();
                    program.bind();program.getInterface().initialize();program.getInterface().setUniforms(new Matrix4f());
                    var normal=batches.texture(location,InstanceKind.ENTITY,7,InstanceRenderPass.NORMAL);
                    add(normal,geometry,-.5f,0,new Vector4f(1,0,0,1));add(normal,geometry,.5f,0,new Vector4f(0,1,0,1));
                    add(batches.texture(location,InstanceKind.ITEM,8,InstanceRenderPass.ITEM),geometry,0,.5f,new Vector4f(0,0,1,1));
                    add(batches.texture(location,InstanceKind.ENTITY,9,InstanceRenderPass.TRANSLUCENT),geometry,0,-.5f,new Vector4f(1,1,0,.5f));
                    var stats=batches.render(commands,program);check(stats.draws()==5&&stats.textures()==5,"material draw stats "+stats);
                    pixel(32,64,1);pixel(96,64,2);pixel(64,96,4);pixel(64,32,3);pixel(4,4,0);
                    GL13.glActiveTexture(GL13.GL_TEXTURE0);GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas.getGlTextureId());
                    check(GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER)==GL11.GL_LINEAR
                        &&GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER)==GL11.GL_LINEAR,"atlas filter restoration");
                    batches.clear();clear();var selection=arrays.select(location,1);
                    var pooled=batches.texture(selection.pool(),InstanceRenderPass.NORMAL);
                    pooled.add(geometry,new Matrix4f().translation(-.5f,0,0),240,240,selection.layer(),new Vector4f(1,0,0,1),0,new Vector4f(0),null);
                    pooled.add(geometry,new Matrix4f().translation(.5f,0,0),240,240,selection.layer(),new Vector4f(0,1,0,1),0,new Vector4f(0),null);
                    stats=batches.render(commands,program);check(stats.draws()==1&&stats.textures()==1,"array grouping "+stats);pixel(32,64,1);pixel(96,64,2);
                    batches.clear();arrays.bindFallback();GL13.glActiveTexture(GL13.GL_TEXTURE2);int fallback=GL11.glGetInteger(GL30.GL_TEXTURE_BINDING_2D_ARRAY);GL13.glActiveTexture(GL13.GL_TEXTURE0);
                    InstanceGeometry failing=new InstanceGeometry(){
                        void render(CommandList c,Instances i){throw new IllegalStateException("probe draw failure");}
                        InstancedGeometryBuffer buffers(){return geometry.buffers();}public void delete(CommandList c){}
                    };
                    add(batches.texture(selection.pool(),InstanceRenderPass.NORMAL),failing,0,0,new Vector4f(1));
                    try{batches.render(commands,program);throw new AssertionError("missing draw failure");}catch(IllegalStateException expected){check(expected.getMessage().equals("probe draw failure"),"expected failure");}
                    GL13.glActiveTexture(GL13.GL_TEXTURE2);check(GL11.glGetInteger(GL30.GL_TEXTURE_BINDING_2D_ARRAY)==fallback,"array binding after draw failure");
                }
                restored(before);batches.clear();
                var callbacks=new ArrayList<String>();
                InstanceDrawTarget target=new InstanceDrawTarget(){
                    public boolean active(){return true;}public void beginPass(InstanceRenderPass pass){callbacks.add("begin:"+pass);GL20.glUseProgram(caller);}
                    public void beginDraw(InstanceKind kind,int id){callbacks.add(kind+":"+id);}public void endPass(InstanceRenderPass pass){callbacks.add("end:"+pass);}
                };
                try(var scope=new TerrainGlScope();var commands=RenderDevice.INSTANCE.createCommandList()){
                    clear();var normal=batches.texture(location,InstanceKind.ENTITY,7,InstanceRenderPass.NORMAL);
                    add(normal,geometry,-.5f,0,new Vector4f(1,0,0,1));add(normal,geometry,.5f,0,new Vector4f(0,1,0,1));
                    GL13.glClientActiveTexture(GL13.GL_TEXTURE1);
                    try{var stats=batches.renderStandard(commands,target,stream);check(stats.draws()==1&&stream.count()==48,"standard grouping/count");
                        check(GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)==handle(stream,"array"),"owned standard VAO");
                        check(GL11.glIsEnabled(GL11.GL_TEXTURE_COORD_ARRAY),"lightmap coordinate array");
                        GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
                        check(GL11.glIsEnabled(GL11.GL_TEXTURE_COORD_ARRAY),"source coordinate array");
                        GL13.glClientActiveTexture(GL13.GL_TEXTURE1);
                    }
                    finally{stream.end(commands);}
                    pixel(32,64,1);pixel(96,64,2);check(callbacks.equals(List.of("begin:NORMAL","ENTITY:7","end:NORMAL")),"target callback order "+callbacks);
                }
                restored(before);
                System.out.println("cycle "+cycle+": real shader batch/material/array/standard pixels, grouping, filters, failure cleanup and caller caches passed");
            }finally{
                int streamArray=handle(stream,"array"),streamBuffer=handle(stream,"buffer");
                try(var scope=new TerrainGlScope();var commands=RenderDevice.INSTANCE.createCommandList()){stream.delete(commands);stream.delete(commands);batches.delete(commands);arrays.delete();}
                check(!GL30.glIsVertexArray(streamArray)&&!GL15.glIsBuffer(streamBuffer),"standard resource deletion");
                program.delete();GL20.glUseProgram(0);GL20.glDeleteProgram(caller);
                GL30.glBindVertexArray(0);GL30.glDeleteVertexArrays(vao);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);GL15.glDeleteBuffers(buffer);
                source.deleteGlTexture();atlas.deleteGlTexture();light.deleteGlTexture();GlStateManager.deleteTexture(sentinel);
            }
            check(GL11.glGetError()==0,"final GL error");
            } catch(Exception|AssertionError failure){failure.printStackTrace();throw failure;}
        }
    }
}
