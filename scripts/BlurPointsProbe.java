package myau;

import java.nio.ByteBuffer;
import myau.platform.GlfwProbeContext;
import myau.render.ui.UiRect;
import myau.render.ui.UiRenderer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** A broad Gaussian must not reproduce a narrow line as a comb of spaced samples. */
public final class BlurPointsProbe {
    public static void main(String[] args) throws Exception {
        try(var context=new GlfwProbeContext(768,768);var ui=new UiRenderer()) {
            float worst=0;
            for(float scale:new float[]{.75f,1,1.5f,2,3}) for(boolean vertical:new boolean[]{true,false}) {
                int size=Math.round(256*scale);
                ui.enterSurface(UiRenderer.Surface.SCREEN,ui);
                try {
                    ui.beginFrame(size,size,256,256);
                    ui.rect(0,0,256,256,0,0xff000000);
                    ui.rect(vertical?128:0,vertical?0:128,vertical?1:256,vertical?256:1,0,0xffffffff);
                    ui.blurPoints(new UiRect(0,0,256,256),0,40);
                    ui.endFrame();
                } finally {ui.leaveSurface();}
                if(GL11.glGetError()!=GL11.GL_NO_ERROR) throw new AssertionError("Blur GL error");
                ByteBuffer pixels=BufferUtils.createByteBuffer(size*4);
                GL11.glReadPixels(vertical?0:size/2,vertical?size/2:0,vertical?size:1,vertical?1:size,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
                int center=Math.round((vertical?128:127)*scale),maxRise=0,peak=0;
                for(int x=center;x<center+60*scale;x++) {
                    int current=pixels.get(x*4)&255,next=pixels.get((x+1)*4)&255;
                    maxRise=Math.max(maxRise,next-current);peak=Math.max(peak,current);
                }
                worst=Math.max(worst,maxRise);
                System.out.println("scale="+scale+" axis="+(vertical?"x":"y")+" peak="+peak+" largest outward rise="+maxRise);
                if(peak<2||peak>7) throw new AssertionError("Blur response has the wrong strength");
            }
            if(worst>1) throw new AssertionError("Sparse blur sampling produces repeated bright bands: "+worst);
            System.out.println("Dense blur sampling passed at all UI scales");
        }
    }
}
