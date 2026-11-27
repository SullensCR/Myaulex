package myau.render.ui;

import java.nio.ByteBuffer;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/** One bounded native-resolution group target and its untouched parent snapshot. */
final class UiComposite implements AutoCloseable {
    int original, color, framebuffer, width, height;
    int allocations;
    void prepare(int w, int h) {
        if (w == width && h == height && framebuffer != 0) return;
        close();
        try {
            original = texture(w,h,GL11.GL_NEAREST);
            color = texture(w,h,GL11.GL_LINEAR);
            framebuffer = OpenGlHelper.glGenFramebuffers();
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, framebuffer);
            OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, color, 0);
            if (OpenGlHelper.glCheckFramebufferStatus(OpenGlHelper.GL_FRAMEBUFFER) != OpenGlHelper.GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Incomplete UI composition framebuffer");
            width=w; height=h; allocations++;
        } catch (RuntimeException failure) { close(); throw failure; }
    }
    private static int texture(int w,int h,int filter) {
        int texture=GL11.glGenTextures(); GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,w,h,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,(ByteBuffer)null);
        return texture;
    }
    @Override public void close() {
        if (original!=0) GL11.glDeleteTextures(original);
        if (color!=0) GL11.glDeleteTextures(color);
        if (framebuffer!=0) OpenGlHelper.glDeleteFramebuffers(framebuffer);
        original=color=framebuffer=width=height=0;
    }
}
