import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import myau.render.font.TextEngine;
import javax.imageio.ImageIO;
import myau.Myau;
import myau.render.boot.BootArtwork;
import myau.render.boot.BootScene;
import myau.render.boot.BootScreen;
import myau.render.ui.UiRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import myau.platform.GlfwProbeContext;

/** Actual boot shaders/rasterization and presentation-boundary checks without starting Minecraft. */
public final class BootScreenProbe {
    private static final int WIDTH=1920,HEIGHT=1080;
    public static void main(String[] args) throws Exception {
        Path output=Path.of(args.length==0?"target/renderer-lab/boot":args[0]);Files.createDirectories(output);
        GlfwProbeContext buffer=new GlfwProbeContext(WIDTH,HEIGHT);
        try {
            buffer.makeCurrent();OpenGlHelper.initializeTextures();
            try(UiRenderer ui=new UiRenderer()) {
                BufferedImage first=render(ui,690,394,57,0,output.resolve("boot-reference.png"));
                int uploads=ui.imageUploads(),masks=ui.maskUploads();
                BufferedImage rotated=render(ui,690,394,57,275_000_000L,output.resolve("boot-rotated.png"));
                require(ui.imageUploads()==uploads&&ui.maskUploads()==masks,"warm image/text cache");
                verifyGradientAndBar(first,57);
                verifyRotation(first,rotated);
                BufferedImage zero=render(ui,690,394,0,0,output.resolve("boot-zero.png"));
                BufferedImage complete=render(ui,690,394,100,0,output.resolve("boot-complete.png"));
                verifyGradientAndBar(zero,0);verifyGradientAndBar(complete,100);
                BootScene.release();
                BufferedImage fadedOut=render(ui,690,394,100,275_000_000L,0,output.resolve("boot-fade-out.png"));
                require(field(BootScene.class,"spinner")==null,"zero-opacity fade does not rasterize spinner");
                verifyHiddenLoading(fadedOut);
                // Keep spinner phase fixed here; the rotation pixels have their own check.
                BufferedImage fadeMidpoint=render(ui,690,394,100,0,.5f,output.resolve("boot-fade-midpoint.png"));
                verifyFadeMidpoint(complete,fadeMidpoint);
                render(ui,320,180,-1,0,output.resolve("boot-small.png"));
                render(ui,1920,1080,57,0,output.resolve("boot-1080p.png"));
                verifyShadow(ui);
                verifyImageOpacity(ui);
            }
            verifyPresentationBoundary();
            require(GL11.glGetError()==GL11.GL_NO_ERROR,"graphics error");
            System.out.println("Boot screen probe passed: "+GL11.glGetString(GL11.GL_RENDERER));
        } finally {Myau.renderer().close();buffer.destroy();}
    }
    private static BufferedImage render(UiRenderer ui,int width,int height,int percent,long now,Path file) throws Exception {
        return render(ui,width,height,percent,now,1f,file);
    }
    private static BufferedImage render(UiRenderer ui,int width,int height,int percent,long now,float opacity,Path file) throws Exception {
        GL11.glClearColor(0,0,0,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        ui.enterSurface(UiRenderer.Surface.BOOT,BootScreenProbe.class);
        try {BootScene.render(ui,width,height,"Starting Minecraft",percent,now,opacity);}
        finally {ui.leaveSurface();}
        require(GL11.glGetError()==GL11.GL_NO_ERROR,"boot render GL error");
        BufferedImage image=capture(width,height);ImageIO.write(image,"png",file.toFile());return image;
    }
    private static BufferedImage capture(int width,int height) {
        ByteBuffer pixels=BufferUtils.createByteBuffer(width*height*4);
        GL11.glReadPixels(0,0,width,height,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<height;y++) for(int x=0;x<width;x++) {
            int at=((height-1-y)*width+x)*4;
            image.setRGB(x,y,0xff000000|(pixels.get(at)&255)<<16|(pixels.get(at+1)&255)<<8|(pixels.get(at+2)&255));
        }
        return image;
    }
    private static void verifyGradientAndBar(BufferedImage image,int progress) {
        nearColor(image.getRGB(10,0),0xff191b2a,1,"background top");
        nearColor(image.getRGB(10,image.getHeight()-1),0xff141628,1,"background bottom");
        BootScene.Layout box=BootScene.layout(image.getWidth(),image.getHeight());
        int left=Math.round((box.centerX()-75)*box.scale()),right=Math.round((box.centerX()+75)*box.scale());
        int y=Math.round((box.barY()+3)*box.scale());
        if(progress==0) nearColor(image.getRGB((left+right)/2,y),0xff4c5373,1,"empty track");
        else {
            int mid=Math.round(left+(right-left)*progress/200f);
            nearColor(image.getRGB(mid,y),0xffa1b1ff,3,"completed gradient");
        }
        if(progress<100) nearColor(image.getRGB(right-5,y),0xff4c5373,1,"remaining track");
    }
    private static void verifyRotation(BufferedImage first,BufferedImage second) {
        BootScene.Layout box=BootScene.layout(first.getWidth(),first.getHeight());
        double[] a=centroid(first,box),b=centroid(second,box);
        double cx=box.centerX()*box.scale(),cy=(box.spinnerY()+12.5)*box.scale();
        require(Math.abs((b[0]-cx)+(a[1]-cy))<1.5&&Math.abs((b[1]-cy)-(a[0]-cx))<1.5,"clockwise rotation pixels");
    }
    private static double[] centroid(BufferedImage image,BootScene.Layout box) {
        int x0=(int)((box.centerX()-12.5)*box.scale()),y0=(int)(box.spinnerY()*box.scale());
        int size=(int)Math.ceil(25*box.scale());double sumX=0,sumY=0,count=0;
        for(int y=y0;y<y0+size;y++) for(int x=x0;x<x0+size;x++) {
            int pixel=image.getRGB(x,y);
            if(((pixel>>16)&255)>140&&((pixel>>8)&255)>140&&(pixel&255)>180) {sumX+=x+.5;sumY+=y+.5;count++;}
        }
        require(count>10,"visible active spinner segment");return new double[]{sumX/count,sumY/count};
    }
    private static void verifyShadow(UiRenderer ui) {
        BufferedImage source=BootArtwork.catShadow(150);
        ui.beginFrame(690,394,690,394);
        try {ui.rect(0,0,690,394,0,0xffffffff);ui.image(source,100,100,source.getWidth(),source.getHeight(),0);}
        finally {ui.endFrame();}
        BufferedImage frame=capture(690,394);int softPixels=0;
        for(int y=0;y<source.getHeight();y++) for(int x=0;x<source.getWidth();x++) {
            int alpha=source.getRGB(x,y)>>>24;
            if(alpha>0&&alpha<128) {
                int red=(frame.getRGB(x+100,y+100)>>16)&255;
                require(Math.abs(red-(255-alpha))<=1,"actual black alpha shadow compositing");softPixels++;
            }
        }
        require(softPixels>500,"Gaussian shadow coverage");
    }
    private static void verifyImageOpacity(UiRenderer ui) {
        BufferedImage source=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<2;y++) for(int x=0;x<2;x++) source.setRGB(x,y,0xffff0000);
        int uploads=ui.imageUploads();
        ui.beginFrame(8,8,8,8);
        try {ui.image(source,0,0,4,4,0,0);}
        finally {ui.endFrame();}
        require(ui.imageUploads()==uploads,"zero-opacity image avoids texture upload");
        GL11.glClearColor(0,0,0,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        ui.beginFrame(8,8,8,8);
        try {ui.image(source,0,0,8,8,0,.5f);}
        finally {ui.endFrame();}
        int pixel=capture(8,8).getRGB(4,4);
        require(Math.abs(((pixel>>16)&255)-128)<=2&&((pixel>>8)&255)<2&&(pixel&255)<2,
                "image opacity scales premultiplied color and alpha");
    }
    private static void verifyHiddenLoading(BufferedImage image) {
        BootScene.Layout box=BootScene.layout(image.getWidth(),image.getHeight());
        int left=Math.round((box.centerX()-75)*box.scale()),right=Math.round((box.centerX()+75)*box.scale());
        int barTop=Math.round(box.barY()*box.scale()),barBottom=Math.round((box.barY()+6)*box.scale());
        int titleTop=Math.round((box.titleBaseline()-18)*box.scale()),titleBottom=Math.round((box.titleBaseline()+2)*box.scale());
        int spinLeft=Math.round((box.centerX()-12.5f)*box.scale()),spinRight=Math.round((box.centerX()+12.5f)*box.scale());
        int spinTop=Math.round(box.spinnerY()*box.scale()),spinBottom=Math.round((box.spinnerY()+25)*box.scale());
        for(int y=barTop;y<barBottom;y++) for(int x=left;x<right;x++) require(image.getRGB(x,y)==image.getRGB(10,y),"zero-opacity bar pixels");
        for(int y=titleTop;y<titleBottom;y++) for(int x=left;x<right;x++) require(image.getRGB(x,y)==image.getRGB(10,y),"zero-opacity label pixels");
        for(int y=spinTop;y<spinBottom;y++) for(int x=spinLeft;x<spinRight;x++) require(image.getRGB(x,y)==image.getRGB(10,y),"zero-opacity spinner pixels");
    }
    private static void verifyFadeMidpoint(BufferedImage full,BufferedImage midpoint) {
        BootScene.Layout box=BootScene.layout(full.getWidth(),full.getHeight());
        int x=Math.round(box.centerX()*box.scale()),y=Math.round((box.barY()+3)*box.scale());
        assertHalfBlend(full,midpoint,x,y,"completed bar fades as one layer");
        assertRegionHalfBlend(full,midpoint,
                Math.round((box.centerX()-12.5f)*box.scale()),Math.round(box.spinnerY()*box.scale()),
                Math.round((box.centerX()+12.5f)*box.scale()),Math.round((box.spinnerY()+25)*box.scale()),"spinner fade");
        assertRegionHalfBlend(full,midpoint,
                Math.round((box.centerX()-75)*box.scale()),Math.round((box.titleBaseline()-18)*box.scale()),
                Math.round((box.centerX()+75)*box.scale()),Math.round((box.titleBaseline()+2)*box.scale()),"label fade");
    }
    private static void assertRegionHalfBlend(BufferedImage full,BufferedImage midpoint,int left,int top,int right,int bottom,String reason) {
        int selectedX=-1,selectedY=-1,best=15;
        for(int y=top;y<bottom;y++) for(int x=left;x<right;x++) {
            int color=full.getRGB(x,y),base=full.getRGB(10,y);
            int difference=Math.abs(((color>>16)&255)-((base>>16)&255))+Math.abs(((color>>8)&255)-((base>>8)&255))+Math.abs((color&255)-(base&255));
            if(difference>best){best=difference;selectedX=x;selectedY=y;}
        }
        require(selectedX>=0,reason+" has visible pixels");
        assertHalfBlend(full,midpoint,selectedX,selectedY,reason);
    }
    private static void assertHalfBlend(BufferedImage full,BufferedImage midpoint,int x,int y,String reason) {
        int color=full.getRGB(x,y),actual=midpoint.getRGB(x,y),base=full.getRGB(10,y);
        for(int shift:new int[]{0,8,16}) {
            int expected=(((color>>shift)&255)+((base>>shift)&255)+1)/2;
            require(Math.abs(((actual>>shift)&255)-expected)<=3,reason+": "+Integer.toHexString(actual));
        }
    }
    private static void verifyPresentationBoundary() throws Exception {
        java.lang.reflect.Field field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        DummyMinecraft client=(DummyMinecraft)((sun.misc.Unsafe)field.get(null)).allocateInstance(DummyMinecraft.class);
        client.displayWidth=690;client.displayHeight=394;
        int target=OpenGlHelper.glGenFramebuffers(),targetTexture=GL11.glGenTextures();
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,target);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D,targetTexture);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,690,394,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,(ByteBuffer)null);
        OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER,OpenGlHelper.GL_COLOR_ATTACHMENT0,GL11.GL_TEXTURE_2D,targetTexture,0);
        require(OpenGlHelper.glCheckFramebufferStatus(OpenGlHelper.GL_FRAMEBUFFER)==OpenGlHelper.GL_FRAMEBUFFER_COMPLETE,"probe framebuffer");
        int saved=GL11.glGetInteger(0x8CA6);
        int texture=GL11.glGenTextures();GlStateManager.bindTexture(texture);
        BootScreen.start(client);
        require(client.bootPresents==1&&client.normalPresents==0,"startup defers normal resize presentation");
        require(GL11.glGetInteger(0x8CA6)==saved,"boot restores caller framebuffer");
        require(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)==texture,"boot preserves atlas upload binding");
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,0);
        nearColor(capture(myau.platform.Display.getWidth(),myau.platform.Display.getHeight()).getRGB(10,0),0xff191b2a,1,"boot targets display framebuffer");
        UiRenderer ui=Myau.renderer();
        List<Integer> bootTextures=new ArrayList<>(),bootPrograms=new ArrayList<>();
        for(Object image:((Map<?,?>)field(ui,"images")).values()) bootTextures.add((Integer)field(image,"texture"));
        for(Object page:(Object[])field(field(ui,"atlas"),"pages"))
            if(page!=null) bootTextures.add((Integer)field(page,"texture"));
        for(String name:new String[]{"shapes","masks","imageShader","down","up","blurred"}) {
            Object shader=field(ui,name);
            if(shader!=null) bootPrograms.add((Integer)field(shader,"id"));
        }
        TextEngine engine=(TextEngine)field(ui,"text");
        List<Path> fontFiles=new ArrayList<>();
        for(Object font:((Map<?,?>)field(engine,"fonts")).values()) fontFiles.add((Path)field(font,"path"));
        require(bootTextures.size()>=4&&!fontFiles.isEmpty(),"boot resources exist before completion");
        BootScreen.complete();
        require(!BootScreen.isActive()&&!BootScreen.pulse(),"startup stops at completion");
        require(field(BootScreen.class,"minecraft")==null,"boot releases client reference");
        for(String name:new String[]{"cat","shadow","spinner"}) require(field(BootScene.class,name)==null,"boot releases "+name+" pixels");
        require(((Map<?,?>)field(ui,"images")).isEmpty()&&(Integer)field(ui,"imageBytes")==0,"boot image cache empty");
        for(int id:bootTextures) require(!GL11.glIsTexture(id),"boot GPU texture deleted");
        for(int id:bootPrograms) require(!GL20.glIsProgram(id),"boot GPU shader deleted");
        require(engine.status().equals("closed")&&field(ui,"text")==null,"boot font engine closed");
        require(((Map<?,?>)field(engine,"rasters")).isEmpty()&&((Map<?,?>)field(engine,"instances")).isEmpty(),"boot font caches empty");
        for(Path font:fontFiles) require(!Files.exists(font),"temporary font file removed");
        require(GL11.glIsTexture(texture),"game texture survives boot cleanup");
        require(ui.status().contains("Graphics pending")&&ui.status().contains("Native text pending"),"shared renderer stays lazy");
        int presents=client.bootPresents;
        BootScreen.complete();BootScreen.progress("Loading terrain",1,2);
        require(!BootScreen.pulse()&&client.bootPresents==presents,"world changes cannot redraw boot");
        ui.enterSurface(UiRenderer.Surface.SCREEN,client);
        try {
            ui.beginFrame(690,394,690,394);
            try {ui.rect(0,0,690,394,0,0xff191b2a);ui.text("Renderer reuse",10,30,
                    new TextEngine.Style("sn-pro",14,Map.of("wght",400f)),0xffffffff);}
            finally {ui.endFrame();}
        } finally {ui.leaveSurface();}
        require(!ui.status().contains("Graphics pending")&&!ui.status().contains("Native text pending"),"shared renderer reinitializes on demand");
        require(field(BootScene.class,"cat")==null,"later UI does not retain boot artwork");
        GlStateManager.bindTexture(0);GL11.glDeleteTextures(texture);OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,0);OpenGlHelper.glDeleteFramebuffers(target);GL11.glDeleteTextures(targetTexture);
    }
    public static final class DummyMinecraft extends Minecraft {
        private int bootPresents,normalPresents;
        private DummyMinecraft() {super(null);}
        @Override public boolean isCallingFromMinecraftThread() {return true;}
        @Override public void updateBootDisplay() {bootPresents++;require(GL11.glGetInteger(0x8CA6)==0,"boot default framebuffer at swap");}
        @Override public void updateDisplay() {normalPresents++;require(GL11.glGetInteger(0x8CA6)==0,"loading default framebuffer at swap");}
    }
    private static Object field(Object owner,String name) throws Exception {
        Class<?> type=owner instanceof Class<?> candidate?candidate:owner.getClass();
        java.lang.reflect.Field field=type.getDeclaredField(name);field.setAccessible(true);
        return field.get(owner instanceof Class<?>?null:owner);
    }
    private static void nearColor(int actual,int expected,int tolerance,String reason) {
        for(int shift:new int[]{0,8,16}) require(Math.abs(((actual>>shift)&255)-((expected>>shift)&255))<=tolerance,reason+": "+Integer.toHexString(actual));
    }
    private static void require(boolean condition,String reason) {if(!condition) throw new AssertionError(reason);}
}
