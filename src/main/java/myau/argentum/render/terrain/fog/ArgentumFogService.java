package myau.argentum.render.terrain.fog;

import org.embeddedt.embeddium.impl.render.chunk.fog.FogService;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkFogMode;
import org.lwjgl.opengl.GL11;

/** Captured on the render thread, before traversal or shader configuration. */
public final class ArgentumFogService implements FogService {
    public static final ArgentumFogService INSTANCE = new ArgentumFogService();
    public static final org.embeddedt.embeddium.impl.render.chunk.shader.ChunkShaderEnvironment ENVIRONMENT =
            new org.embeddedt.embeddium.impl.render.chunk.shader.ChunkShaderEnvironment(INSTANCE);
    private float start, end, density;
    private float[] color = {0,0,0,1};
    private ChunkFogMode mode = ChunkFogMode.NONE;
    public void capture() {
        start=GL11.glGetFloat(GL11.GL_FOG_START); end=GL11.glGetFloat(GL11.GL_FOG_END);
        density=GL11.glGetFloat(GL11.GL_FOG_DENSITY);
        var buffer=org.lwjgl.BufferUtils.createFloatBuffer(4);
        GL11.glGetFloatv(GL11.GL_FOG_COLOR,buffer);
        for(int i=0;i<4;i++) color[i]=buffer.get(i);
        mode=GL11.glIsEnabled(GL11.GL_FOG)?ChunkFogMode.fromGLMode(GL11.glGetInteger(GL11.GL_FOG_MODE)):ChunkFogMode.NONE;
    }
    public float getFogEnd(){return end;}
    public float getFogStart(){return start;}
    public float getFogDensity(){return density;}
    public float getFogCutoff(){return end;}
    public float[] getFogColor(){return color;}
    public int getFogShapeIndex(){return FOG_SHAPE_SPHERICAL;}
    public ChunkFogMode getFogMode(){return mode;}
}
