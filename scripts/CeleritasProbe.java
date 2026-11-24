import myau.platform.GlfwProbeContext;
import org.embeddedt.embeddium.impl.gl.device.GLRenderDevice;
import org.embeddedt.embeddium.impl.gl.device.CommandList;
import org.embeddedt.embeddium.impl.gl.buffer.GlBufferUsage;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;

public class CeleritasProbe {
    public static void main(String[] args) throws Exception {
        try (GlfwProbeContext context = new GlfwProbeContext(32, 32)) {
            String backend = org.taumc.celeritas.lwjgl.LWJGLServiceProvider.LWJGL.getClass().getName();
            if (!(org.taumc.celeritas.lwjgl.LWJGLServiceProvider.LWJGL instanceof myau.argentum.compat.DeferredLwjgl3Service)) throw new AssertionError(backend);
            System.out.println("Backend: " + backend);
            int previous = GL15.glGenBuffers();
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previous);
            GLRenderDevice device = new GLRenderDevice();
            try {
                device.makeActive();
                try (CommandList commands = device.createCommandList()) {
                    var buffer = commands.createMutableBuffer();
                    int handle = buffer.handle();
                    commands.allocateStorage(buffer, 16, GlBufferUsage.STATIC_DRAW);
                    var data = BufferUtils.createByteBuffer(4).putInt(0x12345678).flip();
                    commands.uploadData(buffer, data, GlBufferUsage.STATIC_DRAW);
                    if (GL15.glGetBufferParameteri(GL15.GL_ARRAY_BUFFER, GL15.GL_BUFFER_SIZE) != 4) throw new AssertionError("upload size");
                    var read = BufferUtils.createByteBuffer(4);
                    GL15.glGetBufferSubData(GL15.GL_ARRAY_BUFFER, 0, read);
                    if (read.getInt(0) != 0x12345678) throw new AssertionError("upload data");
                    commands.deleteBuffer(buffer);
                    if (GL15.glIsBuffer(handle)) throw new AssertionError("buffer deletion");
                }
            } finally {
                device.makeInactive();
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previous);
            }
            if (GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING) != previous || GL11.glGetError() != GL11.GL_NO_ERROR) throw new AssertionError("state or GL error");
            GL15.glDeleteBuffers(previous);
            System.out.println("Celeritas buffer upload/readback/delete and caller state restoration passed; GL " + GL11.glGetString(GL11.GL_VERSION));
        }
    }
}
