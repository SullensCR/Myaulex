package myau.render.ui;

import java.lang.reflect.Field;
import myau.platform.GlfwProbeContext;
import org.lwjgl.opengl.GL11;

/** Exercise alternating blur sizes and resource cleanup using a real GL context. */
public final class BlurBufferReuseProbe {
    private static void frame(UiRenderer ui, int size) {
        ui.beginFrame(size,size,128,128);
        ui.rect(0,0,128,128,0,0xff334455);
        for(float radius:new float[]{20,40,8}) ui.blurPoints(new UiRect(16,16,96,96),8,radius);
        ui.endFrame();
    }
    public static void main(String[] args) throws Exception {
        try(var context=new GlfwProbeContext(512,512);var ui=new UiRenderer()) {
            Field backdropField=UiRenderer.class.getDeclaredField("pointBackdrop");backdropField.setAccessible(true);
            Field scratchField=UiRenderer.class.getDeclaredField("pointScratch");scratchField.setAccessible(true);
            UiBackdrop backdrop=(UiBackdrop)backdropField.get(ui);
            UiBackdrop[] scratch=(UiBackdrop[])scratchField.get(ui);
            frame(ui,256);
            int source=backdrop.source(), level0=backdrop.texture(0), level3=backdrop.texture(3);
            int[] scratchSources=new int[scratch.length];
            for(int i=0;i<scratch.length;i++) scratchSources[i]=scratch[i].source();
            if(source==0 || level0==0 || level3==0 || scratchSources[1]==0 || scratchSources[2]==0 || scratchSources[3]==0)
                throw new AssertionError("Expected the three blur depths to allocate buffers");
            for(int i=0;i<3;i++) frame(ui,256);
            if(source!=backdrop.source() || level0!=backdrop.texture(0) || level3!=backdrop.texture(3))
                throw new AssertionError("Blur pyramid was recreated between frames");
            for(int i=0;i<scratch.length;i++) if(scratchSources[i]!=scratch[i].source())
                throw new AssertionError("Scratch buffer was recreated for depth "+i);
            ui.resized();
            if(GL11.glIsTexture(source) || GL11.glIsTexture(level3)) throw new AssertionError("Resize retained old blur textures");
            for(int id:scratchSources) if(id!=0 && GL11.glIsTexture(id)) throw new AssertionError("Resize retained old scratch texture");
            frame(ui,512);
            if(backdrop.source()==0 || !GL11.glIsTexture(backdrop.source())) throw new AssertionError("Blur buffers did not recover after resize");
            if(GL11.glGetError()!=GL11.GL_NO_ERROR) throw new AssertionError("Blur buffer GL error");
            System.out.println("Alternating blur buffers reused and released on resize");
        }
    }
}
