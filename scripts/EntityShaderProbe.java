package myau.argentum.render.entity.instancing;

import myau.platform.GlfwProbeContext;
import myau.argentum.render.terrain.TerrainGlScope;
import org.embeddedt.embeddium.impl.gl.shader.*;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkFogMode;
import org.embeddedt.embeddium.impl.render.shader.ShaderLoader;
import org.joml.Matrix4f;
import org.lwjgl.opengl.*;

public class EntityShaderProbe {
    static void integer(int p, String name, int expected) {
        int loc=GL20.glGetUniformLocation(p,name);
        if(loc<0 || GL20.glGetUniformi(p,loc)!=expected) throw new AssertionError(name);
    }
    public static void main(String[] args) throws Exception {
        try(var context=new GlfwProbeContext(32,32)) {
            int previous=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            for(boolean array:new boolean[]{false,true}) for(ChunkFogMode fog:ChunkFogMode.values()) {
                var constants=ShaderConstants.builder().addAll(fog.getDefines());
                if(array) constants.add("TEXTURE_ARRAY");
                var c=constants.build();
                GlShader v=ShaderLoader.loadShader(ShaderType.VERTEX,"argentum:entity_instancing.vert",c);
                GlShader f=ShaderLoader.loadShader(ShaderType.FRAGMENT,"argentum:entity_instancing.frag",c);
                int vh=v.handle(), fh=f.handle();
                GlProgram<InstanceShader> p;
                try {
                    p=GlProgram.builder("argentum:model_instancing").attachShader(v).attachShader(f)
                        .bindAttributes(InstancedVertexFormats.ENTITY_VERTEX,0)
                        .bindAttributes(InstancedVertexFormats.ENTITY_INSTANCE,InstancedVertexFormats.ENTITY_VERTEX.getAttributes().size())
                        .link(binding -> new InstanceShader(binding,array,fog));
                } finally {v.delete();f.delete();}
                int id=p.handle();
                try(var scope=new TerrainGlScope()) {
                    p.bind(); var s=p.getInterface(); s.initialize(); s.setUniforms(new Matrix4f().rotateY(0.7f));
                    s.setTextureArray(true); s.setLighting(true,true,true,true); s.setGlintPass(1); s.setChargePass(1); s.setBoxInstancing(true); s.setAlphaPass(2); s.setItemGlintPass(1,new org.joml.Matrix4fc[]{new Matrix4f(),new Matrix4f()});
                    integer(id,"uTexture",0); integer(id,"uLightmap",1); if(array){integer(id,"uTextureArray",2);integer(id,"uTextureArrayEnabled",1);}
                    for(String name:new String[]{"uLit","uLightmapped","uEyeLight","uFullBlockLight","uGlintPass","uChargePass","uBoxInstancing","uItemGlintPass"}) integer(id,name,1);
                    integer(id,"uAlphaPass",2);
                    var actual=org.lwjgl.BufferUtils.createFloatBuffer(3); GL20.glGetUniformfv(id,GL20.glGetUniformLocation(id,"uLightDirection0"),actual);
                    var expected=new Matrix4f().rotateY(0.7f).transformDirection(new org.joml.Vector3f(.2f,1,-.7f).normalize()).normalize();
                    if(Math.abs(actual.get(0)-expected.x)>1e-5 || Math.abs(actual.get(1)-expected.y)>1e-5 || Math.abs(actual.get(2)-expected.z)>1e-5) throw new AssertionError("light direction");
                } finally {p.delete();}
                if(GL20.glIsProgram(id)||GL20.glIsShader(vh)||GL20.glIsShader(fh)||GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)!=previous||GL11.glGetError()!=0) throw new AssertionError("deletion/state/error");
                System.out.println(fog+" array="+array+" linked and uniforms verified");
            }
        }
    }
}
