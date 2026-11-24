package myau.argentum.render.terrain;

import org.embeddedt.embeddium.impl.gl.device.RenderDevice;
import org.lwjgl.opengl.*;

/** Compatibility-profile boundary; all common device operations must stay inside this render-thread scope. */
public final class TerrainGlScope implements AutoCloseable {
    private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int array = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    private final int element = GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
    private final int copyRead = GL11.glGetInteger(GL31.GL_COPY_READ_BUFFER);
    private final int copyWrite = GL11.glGetInteger(GL31.GL_COPY_WRITE_BUFFER);
    private final int indirect = GL.getCapabilities().OpenGL40 ? GL11.glGetInteger(GL40.GL_DRAW_INDIRECT_BUFFER_BINDING) : 0;
    private final int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    private final int client = GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE);
    public TerrainGlScope() {
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_ALL_ATTRIB_BITS);
        RenderDevice.enterManagedCode();
    }
    @Override public void close() {
        RenderDevice.exitManagedCode();
        GL20.glUseProgram(program);
        GL30.glBindVertexArray(vao);
        GL11.glPopClientAttrib();
        GL11.glPopAttrib();
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,array);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,element);
        GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER,copyRead);
        GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER,copyWrite);
        if(GL.getCapabilities().OpenGL40)GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER,indirect);
        GL13.glActiveTexture(active);
        GL13.glClientActiveTexture(client);
    }
}
