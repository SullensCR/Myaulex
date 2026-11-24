import myau.platform.GlfwProbeContext;
import myau.argentum.api.render.instancing.InstancedGeometryBuffer;
import myau.argentum.render.terrain.TerrainGlScope;
import org.embeddedt.embeddium.impl.gl.attribute.*;
import org.embeddedt.embeddium.impl.gl.device.RenderDevice;
import org.embeddedt.embeddium.impl.gl.GlObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import java.nio.*;
import java.lang.reflect.Field;

public class InstancedGeometryProbe {
    static Object field(Object o, String name) throws Exception { Field f=o.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(o); }
    static int shader(int type,String source) { int s=GL20.glCreateShader(type); GL20.glShaderSource(s,source); GL20.glCompileShader(s); if(GL20.glGetShaderi(s,GL20.GL_COMPILE_STATUS)==0) throw new AssertionError(GL20.glGetShaderInfoLog(s)); return s; }
    static int program() {
        int v=shader(GL20.GL_VERTEX_SHADER,"#version 120\nattribute vec2 pos; attribute vec2 offset; attribute vec3 rgb; varying vec3 color; void main(){gl_Position=vec4(pos+offset,0,1); color=rgb;}");
        int f=shader(GL20.GL_FRAGMENT_SHADER,"#version 120\nvarying vec3 color; void main(){gl_FragColor=vec4(color,1);}");
        int p=GL20.glCreateProgram(); GL20.glAttachShader(p,v); GL20.glAttachShader(p,f); GL20.glBindAttribLocation(p,0,"pos"); GL20.glBindAttribLocation(p,1,"offset"); GL20.glBindAttribLocation(p,2,"rgb"); GL20.glLinkProgram(p);
        if(GL20.glGetProgrami(p,GL20.GL_LINK_STATUS)==0) throw new AssertionError(GL20.glGetProgramInfoLog(p)); GL20.glDeleteShader(v); GL20.glDeleteShader(f); return p;
    }
    static IntBuffer data(float... values) { IntBuffer b=BufferUtils.createIntBuffer(values.length); for(float v:values)b.put(Float.floatToRawIntBits(v)); return b.flip(); }
    static void pixel(int x,int y,int r,int g,int b) { ByteBuffer p=BufferUtils.createByteBuffer(4); GL11.glReadPixels(x,y,1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,p); if((p.get(0)&255)!=r||(p.get(1)&255)!=g||(p.get(2)&255)!=b) throw new AssertionError("pixel "+x+","+y+" = "+(p.get(0)&255)+","+(p.get(1)&255)+","+(p.get(2)&255)); }
    static void clear() { GL11.glClearColor(0,0,0,1); GL11.glClear(GL11.GL_COLOR_BUFFER_BIT); }
    static void empty() { ByteBuffer b=BufferUtils.createByteBuffer(64*64*4); GL11.glReadPixels(0,0,64,64,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,b); for(int i=0;i<b.capacity();i+=4) if(b.get(i)!=0||b.get(i+1)!=0||b.get(i+2)!=0) throw new AssertionError("zero draw colored pixel"); }
    public static void main(String[] args) throws Exception {
        var vf=GlVertexFormat.builder(8).addElement("pos",0,GlVertexAttributeFormat.FLOAT,2,false,false).build();
        var inf=GlVertexFormat.builder(20).addElement("offset",0,GlVertexAttributeFormat.FLOAT,2,false,false).addElement("rgb",8,GlVertexAttributeFormat.FLOAT,3,false,false).build();
        FloatBuffer vertices=BufferUtils.createFloatBuffer(8).put(new float[]{-.2f,-.2f,.2f,-.2f,.2f,.2f,-.2f,.2f}).flip();
        var geometry=new InstancedGeometryBuffer(vertices,vf,inf);
        for(int cycle=0;cycle<2;cycle++) try(var context=new GlfwProbeContext(64,64)) {
            int program=program(), sentinel=GL15.glGenBuffers(), vao=GL30.glGenVertexArrays();
            GL30.glBindVertexArray(vao); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,sentinel); GL11.glEnable(GL11.GL_BLEND); GL20.glUseProgram(program);
            try(var scope=new TerrainGlScope(); var commands=RenderDevice.INSTANCE.createCommandList()) {
                GL11.glDisable(GL11.GL_BLEND); geometry.initialize(commands); Object t=field(geometry,"tessellation"); geometry.initialize(commands); if(t!=field(geometry,"tessellation")) throw new AssertionError("initialize twice");
                int vb=((GlObject)field(geometry,"vertexBuffer")).handle(), ib=((GlObject)field(geometry,"instanceBuffer")).handle(), va=((GlObject)field(t,"array")).handle();
                clear(); geometry.draw(commands,data(-.5f,0,1,0,0,.5f,0,0,1,0),4,2); pixel(16,32,255,0,0); pixel(48,32,0,255,0); pixel(32,32,0,0,0);
                clear(); geometry.draw(commands,data(-.5f,0,1,0,0,.5f,0,0,1,0),4,0); empty();
                clear(); geometry.draw(commands,data(0,-.5f,0,0,1,0,.5f,1,1,0),4,2); pixel(32,16,0,0,255); pixel(32,48,255,255,0); pixel(16,32,0,0,0);
                geometry.delete(commands); geometry.delete(commands); if(GL15.glIsBuffer(vb)||GL15.glIsBuffer(ib)||GL30.glIsVertexArray(va)) throw new AssertionError("deletion");
                geometry.initialize(commands); clear(); geometry.draw(commands,data(-.5f,0,1,0,0,.5f,0,0,1,0),4,2); pixel(16,32,255,0,0); geometry.delete(commands);
            }
            if(GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)!=sentinel||GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)!=vao||GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)!=program||!GL11.glIsEnabled(GL11.GL_BLEND)||GL11.glGetError()!=GL11.GL_NO_ERROR) throw new AssertionError("scope state or GL error");
            GL20.glUseProgram(0); GL20.glDeleteProgram(program); GL30.glBindVertexArray(0); GL30.glDeleteVertexArrays(vao); GL15.glDeleteBuffers(sentinel);
            System.out.println("cycle "+cycle+": pixels, zero count, streamed data, deletion and caller state passed; GL "+GL11.glGetString(GL11.GL_VERSION));
        }
    }
}
