package myau.platform;

import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;
import static net.minecraft.client.renderer.OpenGlHelper.*;

/** A hidden platform window with a fixed-size render target; does not start Minecraft. */
public final class GlfwProbeContext implements AutoCloseable {
    private int framebuffer,texture,depth;
    private final int width,height;
    public GlfwProbeContext(int width,int height) throws WindowException {
        this.width=width;this.height=height;
        try {
            Display.createHidden(width,height);OpenGlHelper.initializeTextures();
            if(!framebufferSupported) throw new IllegalStateException("Graphics probes require framebuffers");
            int previousTexture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            framebuffer=glGenFramebuffers();texture=GL11.glGenTextures();depth=glGenRenderbuffers();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,width,height,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,(java.nio.ByteBuffer)null);
            glBindFramebuffer(GL_FRAMEBUFFER,framebuffer);
            glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL11.GL_TEXTURE_2D,texture,0);
            glBindRenderbuffer(GL_RENDERBUFFER,depth);glRenderbufferStorage(GL_RENDERBUFFER,GL11.GL_DEPTH_COMPONENT,width,height);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,depth);
            if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("Incomplete probe framebuffer");
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,previousTexture);glBindRenderbuffer(GL_RENDERBUFFER,0);makeCurrent();
        } catch(RuntimeException | LinkageError | WindowException failure) {close();throw failure;}
    }
    public void makeCurrent() {glBindFramebuffer(GL_FRAMEBUFFER,framebuffer);GL11.glViewport(0,0,width,height);}
    public void destroy() {close();}
    @Override public void close() {
        try {
            if(Display.isCreated()) {
                if(framebuffer!=0){glDeleteFramebuffers(framebuffer);framebuffer=0;}
                if(depth!=0){glDeleteRenderbuffers(depth);depth=0;}
                if(texture!=0){GL11.glDeleteTextures(texture);texture=0;}
            }
        } finally {Display.destroy();}
    }
}
