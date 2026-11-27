package myau.render.ui;

import java.nio.ByteBuffer;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

final class UiBackdrop implements AutoCloseable {
    private final int[] textures = new int[6], framebuffers = new int[6];
    private int source, width, height, levels, allocatedLevels = -1;
    private long revision = -1;

    boolean matches(int w, int h, int depth, long version) {
        return width==w && height==h && levels==depth && revision==version && source!=0;
    }
    void prepare(int w, int h, int depth) {
        if (w!=width || h!=height || source==0) {
            close(); width=w; height=h;
            source=texture(w,h);
        }
        if(levels!=depth) revision=-1;
        levels=depth;
        try {
            while(allocatedLevels<depth) {
                int i=allocatedLevels+1;
                textures[i]=texture(Math.max(1,w>>i),Math.max(1,h>>i));
                framebuffers[i]=OpenGlHelper.glGenFramebuffers();
                OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,framebuffers[i]);
                OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER,OpenGlHelper.GL_COLOR_ATTACHMENT0,GL11.GL_TEXTURE_2D,textures[i],0);
                if(OpenGlHelper.glCheckFramebufferStatus(OpenGlHelper.GL_FRAMEBUFFER)!=OpenGlHelper.GL_FRAMEBUFFER_COMPLETE)
                    throw new IllegalStateException("Incomplete UI blur framebuffer");
                allocatedLevels=i;
            }
        } catch(RuntimeException failure) {close();throw failure;}
    }
    private static int texture(int width, int height) {
        int id=GL11.glGenTextures(); GL11.glBindTexture(GL11.GL_TEXTURE_2D,id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,width,height,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,(ByteBuffer)null);
        return id;
    }
    void capture(long version) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D,source);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D,0,0,0,0,0,width,height); revision=version;
    }
    int source() { return source; }
    int texture(int level) { return textures[level]; }
    void bind(int level) {
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,framebuffers[level]);
        GL11.glViewport(0,0,Math.max(1,width>>level),Math.max(1,height>>level));
    }
    @Override public void close() {
        if(source!=0) {GL11.glDeleteTextures(source); source=0;}
        for(int i=0;i<textures.length;i++) {
            if(textures[i]!=0) {GL11.glDeleteTextures(textures[i]); textures[i]=0;}
            if(framebuffers[i]!=0) {OpenGlHelper.glDeleteFramebuffers(framebuffers[i]); framebuffers[i]=0;}
        }
        width=height=levels=0; allocatedLevels=-1; revision=-1;
    }
}
