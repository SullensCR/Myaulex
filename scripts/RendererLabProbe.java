import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.imageio.ImageIO;
import myau.render.font.TextEngine;
import myau.render.lab.LabUiState;
import myau.render.lab.RendererLabScene;
import myau.render.ui.UiCorners;
import myau.render.ui.UiRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import myau.platform.GlfwProbeContext;

/** Real offscreen GL verification; does not initialize or launch a Minecraft game. */
public final class RendererLabProbe {
    private static final int WIDTH=1100, HEIGHT=720;
    public static void main(String[] args) throws Exception {
        Path output=Path.of(args.length==0?"target/renderer-lab":args[0]); Files.createDirectories(output);
        GlfwProbeContext buffer=new GlfwProbeContext(WIDTH,HEIGHT);
        try {
            buffer.makeCurrent(); OpenGlHelper.initializeTextures();
            try(UiRenderer ui=new UiRenderer()) {
                long now=1_000_000_000L;
                LabUiState state=new LabUiState();
                render(ui,state,1,now,output.resolve("lab-scale1.png"));
                render(ui,state,1,now,output.resolve("lab-warm.png"));
                int warmUploads=ui.maskUploads();
                render(ui,state,1,now,output.resolve("lab-warm.png"));
                require(ui.maskUploads()==warmUploads,"warm-frame mask cache reuse");
                state.scrollBy(state.layout(WIDTH,HEIGHT,now).scrollMax(),state.layout(WIDTH,HEIGHT,now));
                render(ui,state,1,now,output.resolve("lab-text-alignment.png"));
                state=new LabUiState();
                LabUiState.Layout fractionalLayout=state.layout(WIDTH/1.25f,HEIGHT/1.25f,now);
                state.scrollBy(fractionalLayout.scrollMax(),fractionalLayout);
                render(ui,state,1.25f,now,output.resolve("lab-text-alignment-scale1.25.png"));
                state=new LabUiState();
                render(ui,state,2,now+1_000_000_000L,output.resolve("lab-scale2.png"));
                render(ui,state,4,now+2_000_000_000L,output.resolve("lab-scale4.png"));
                state=new LabUiState();
                state.activate("modal-open",0,state.layout(WIDTH,HEIGHT,now),now);
                require(state.modalProgress(now+500_000_000L)>.99f,"modal probe setup");
                render(ui,state,1,now+500_000_000L,output.resolve("lab-modal.png"));
                verifyComposition(ui,output);
                verifyModalZoom(ui);
                verifyTextAlignment(ui);
                verifyLongText(ui);
                verifyShadow(ui);
                verifyAntialiasFringeAndGradient(ui);
                verifyRoundedClipping(ui);
                verifyHighlightBorder(ui);
                verifyStateRestoration(ui);
                System.out.println("Renderer probe passed: "+GL11.glGetString(GL11.GL_RENDERER));
                System.out.println(ui.stats());
            }
            checkError("resource shutdown");
        } finally { buffer.destroy(); }
    }
    private static void render(UiRenderer ui,LabUiState state,float scale,long now,Path file) throws Exception {
        GL11.glViewport(0,0,WIDTH,HEIGHT); GL11.glClearColor(0,0,0,1); GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        ui.enterSurface(UiRenderer.Surface.SCREEN,state);
        try {
            ui.beginFrame(WIDTH,HEIGHT,WIDTH/scale,HEIGHT/scale);
            try {RendererLabScene.render(ui,state,WIDTH/scale,HEIGHT/scale,now,0,0);}
            finally {ui.endFrame();}
        } finally {ui.leaveSurface();}
        checkError(file.getFileName().toString());
        ByteBuffer pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
        GL11.glReadPixels(0,0,WIDTH,HEIGHT,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        BufferedImage image=new BufferedImage(WIDTH,HEIGHT,BufferedImage.TYPE_INT_ARGB);
        int bright=0;
        for(int y=0;y<HEIGHT;y++) for(int x=0;x<WIDTH;x++) {
            int at=((HEIGHT-1-y)*WIDTH+x)*4;
            int r=pixels.get(at)&255,g=pixels.get(at+1)&255,b=pixels.get(at+2)&255;
            image.setRGB(x,y,0xff000000|r<<16|g<<8|b);
            if(r>150 && g>150 && b>150) bright++;
        }
        if(bright<100) throw new AssertionError("No visible text/icon output in "+file);
        ImageIO.write(image,"png",file.toFile());
    }
    private static void verifyComposition(UiRenderer ui,Path output) throws Exception {
        for(float scale:new float[]{1,1.25f,2}) {
            ByteBuffer reference=compositionFrame(ui,scale,1,false);
            int uploads=ui.maskUploads();
            for(float alpha:new float[]{0,.5f,.25f,1}) {
                ByteBuffer actual=compositionFrame(ui,scale,alpha,false);
                int maximum=0;
                for(int y=20;y<180;y++) for(int x=20;x<600;x++) for(int c=0;c<3;c++)
                    maximum=Math.max(maximum,Math.abs(component(actual,x,y,c)-Math.round(component(reference,x,y,c)*alpha)));
                require(maximum<=2,"group opacity/text sharpness scale "+scale+" alpha "+alpha+" diff "+maximum);
                require(ui.maskUploads()==uploads,"composition must reuse unchanged text masks");
            }
            compositionFrame(ui,scale,.5f,true);
            int allocated=ui.compositionAllocations();
            for(int i=0;i<8;i++) compositionFrame(ui,scale,.5f,true);
            require(ui.compositionTargets()==3 && ui.compositionAllocations()==allocated,"three native targets reused");
        }
        // Save deterministic opening/midpoint/reversal/settled frames of the real Lab modal.
        long now=1_000_000_000L;
        LabUiState state=new LabUiState(); state.showModal(true,now);
        for(float scale:new float[]{1,1.25f}) {
            state=new LabUiState();state.showModal(true,now);
            render(ui,state,scale,now,output.resolve("motion-"+scale+"-opening.png"));
            render(ui,state,scale,now+90_000_000L,output.resolve("motion-"+scale+"-midpoint.png"));
            state.showModal(false,now+90_000_000L);
            render(ui,state,scale,now+120_000_000L,output.resolve("motion-"+scale+"-reversal.png"));
            state.showModal(true,now+120_000_000L);
            render(ui,state,scale,now+500_000_000L,output.resolve("motion-"+scale+"-settled.png"));
        }
        ui.resized();require(ui.compositionTargets()==0,"composition released on resize");
        compositionFrame(ui,1,.5f,true);
        ui.invalidateResources();require(ui.compositionTargets()==0,"composition released on reload");
        boolean framebufferSupported=OpenGlHelper.framebufferSupported;
        try {
            OpenGlHelper.framebufferSupported=false;
            ui.beginFrame(WIDTH,HEIGHT,WIDTH,HEIGHT);
            try {ui.beginComposite(.5f);ui.rect(20,20,30,30,0,0xffffffff);ui.endComposite();}
            finally {ui.endFrame();}
        } finally {OpenGlHelper.framebufferSupported=framebufferSupported;}
        ui.beginFrame(WIDTH,HEIGHT,WIDTH,HEIGHT);
        ui.beginComposite(1);ui.beginComposite(1);ui.beginComposite(1);ui.beginComposite(1);
        boolean bounded=false;
        try {ui.beginComposite(1);} catch(IllegalStateException expected) {bounded=true;}
        require(bounded,"composition nesting bounded at four");
        ui.endComposite();ui.endComposite();ui.endComposite();ui.endComposite();ui.endFrame();
        int parent=GL11.glGetInteger(0x8CA6);
        ui.beginFrame(WIDTH,HEIGHT,WIDTH,HEIGHT);ui.beginComposite(.5f);
        boolean rejected=false;
        try {ui.endFrame();} catch(IllegalStateException expected) {rejected=true;}
        require(rejected && GL11.glGetInteger(0x8CA6)==parent,"unfinished group restores external state");
        checkError("nested native group composition");
    }
    private static ByteBuffer compositionFrame(UiRenderer ui,float scale,float opacity,boolean nested) {
        ui.beginFrame(WIDTH,HEIGHT,WIDTH/scale,HEIGHT/scale);
        try {
            ui.rect(0,0,WIDTH/scale,HEIGHT/scale,0,0xff000000);
            ui.beginComposite(opacity);
            ui.pushRoundedClip(10/scale,10/scale,800/scale,600/scale,8/scale);
            ui.rect(30/scale,30/scale,100/scale,100/scale,0,0xffff0000);
            ui.rect(80/scale,30/scale,100/scale,100/scale,0,0xff0000ff);
            ui.text("Sullens · Pixel aligned",220.35f/scale,84.35f/scale,
                    new TextEngine.Style("sn-pro",12,Map.of("wght",560f)),0xffffffff);
            if(nested) {
                ui.beginComposite(.5f);
                ui.blur(30/scale,200/scale,300/scale,120/scale,12/scale,3,1);
                ui.rect(30/scale,200/scale,100/scale,100/scale,0,0xff00ff00);
                ui.beginComposite(.5f);
                ui.rect(30/scale,200/scale,100/scale,100/scale,0,0xff0000ff);
                ui.endComposite();ui.endComposite();
            }
            ui.popClip();ui.endComposite();
        } finally {ui.endFrame();}
        ByteBuffer pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
        GL11.glReadPixels(0,0,WIDTH,HEIGHT,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        require(component(pixels,100,70,0)<=1,"overlapping children fade as one, not separately");
        require(Math.abs(component(pixels,100,70,2)-Math.round(255*opacity))<=1,"composition orientation and coverage");
        if(nested) {
            require(Math.abs(component(pixels,70,240,1)-32)<=2,"nested blur/group green coverage");
            require(Math.abs(component(pixels,70,240,2)-32)<=2,"nested blur/group blue coverage");
        }
        return pixels;
    }
    private static void verifyModalZoom(UiRenderer ui) {
        for(float displayScale:new float[]{1,1.25f,2}) for(float zoom:new float[]{.90f,.975f,1,1.075f,1.10f}) {
            ui.beginFrame(WIDTH,HEIGHT,WIDTH/displayScale,HEIGHT/displayScale);
            try {
                ui.gradient(0,0,WIDTH/displayScale,HEIGHT/displayScale,0,0xff000000,0xff808080);
                ui.beginComposite(.5f,zoom);
                ui.pushClip(300/displayScale,200/displayScale,500/displayScale,300/displayScale);
                ui.rect(300/displayScale,200/displayScale,500/displayScale,300/displayScale,0,0xffff0000);
                ui.rect(400/displayScale,250/displayScale,200/displayScale,100/displayScale,0,0xff0000ff);
                ui.popClip();ui.endComposite();
            } finally {ui.endFrame();}
            ByteBuffer pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
            GL11.glReadPixels(0,0,WIDTH,HEIGHT,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
            for(int y:new int[]{30,150,550,690}) for(int x:new int[]{30,200,900,1070}) {
                int expected=Math.round(128f*(y+.5f)/HEIGHT);
                for(int c=0;c<3;c++) require(Math.abs(component(pixels,x,y,c)-expected)<=2,"zoom leaves captured background stationary");
            }
            int left=Math.round(WIDTH/2f+(300-WIDTH/2f)*zoom);
            require(component(pixels,left-3,300,0)<80,"zoomed panel begins at scaled edge");
            require(component(pixels,left+3,300,0)>140,"zoomed panel is visible inside scaled edge");
            require(Math.abs(component(pixels,550,300,2)-154)<=2,"overlapping controls fade with the panel");
        }
        checkError("modal zoom with stable backdrop and clips");
    }
    private static void verifyHighlightBorder(UiRenderer ui) {
        for(float scale:new float[]{1,1.25f,2}) {
            ui.beginFrame(WIDTH,HEIGHT,WIDTH/scale,HEIGHT/scale);
            try {
                ui.rect(0,0,WIDTH/scale,HEIGHT/scale,0,0xff000000);
                ui.highlightBorder(100/scale,100/scale,360/scale,400/scale,20/scale,2/scale,0xffffffff);
                ui.border(600/scale,100/scale,100/scale,100/scale,10/scale,2/scale,0xffffffff);
            } finally {ui.endFrame();}
            ByteBuffer pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
            GL11.glReadPixels(0,0,WIDTH,HEIGHT,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
            int top=component(pixels,145,100,0),bottom=component(pixels,415,499,0);
            int leftMiddle=component(pixels,100,300,0),rightMiddle=component(pixels,459,300,0);
            require(top>220 && bottom>220,"popup opposing corner highlights scale "+scale);
            require(leftMiddle<top*.75 && rightMiddle<bottom*.75,"popup sides fade through midpoint scale "+scale);
            require(component(pixels,280,300,0)==0,"highlight border has no fill");
            require(component(pixels,650,100,0)>240,"ordinary border remains solid");
            require(Math.abs(component(pixels,100,220,0)-component(pixels,459,379,0))<5,"opposing highlight symmetry");
        }
        checkError("popup highlight stroke");
    }
    private static void verifyTextAlignment(UiRenderer ui) {
        for(String font:new String[]{"sn-pro","google-sans-flex"}) {
            for(float scale:new float[]{1,1.25f,1.5f,2,4}) {
                for(float size:new float[]{10,12,16}) {
                    TextEngine.Style style=new TextEngine.Style(font,size,Map.of("wght",560f));
                    ByteBuffer reference=alignmentFrame(ui,scale,style,false,0,false);
                    int uploads=ui.maskUploads();
                    ByteBuffer snapped=alignmentFrame(ui,scale,style,true,.35f,false);
                    ByteBuffer fractional=alignmentFrame(ui,scale,style,false,.35f,false);
                    int maxDifference=0,changed=0,antialiased=0;
                    for(int y=0;y<120;y++) for(int x=0;x<800;x++) {
                        int expected=component(reference,x,y,0),actual=component(snapped,x,y,0);
                        maxDifference=Math.max(maxDifference,Math.abs(expected-actual));
                        if(Math.abs(expected-component(fractional,x,y,0))>4) changed++;
                        if(actual>8 && actual<247) antialiased++;
                    }
                    String context=font+" size "+size+" scale "+scale;
                    require(maxDifference<=1,"aligned text must match physical-pixel reference: "+context+" diff "+maxDifference);
                    require(changed>20,"Lab reference must retain fractional placement: "+context);
                    require(antialiased>20,"alignment must retain grayscale antialiasing: "+context);
                    require(ui.maskUploads()==uploads,"alignment must reuse the same text mask: "+context);
                }
            }
        }
        TextEngine.Style welcome=new TextEngine.Style("sn-pro",20,Map.of("wght",700f));
        for(float scale:new float[]{1,1.25f,1.5f,2,4}) {
            ByteBuffer reference=alignmentFrame(ui,scale,welcome,true,0,true);
            int uploads=ui.maskUploads();
            ByteBuffer snapped=alignmentFrame(ui,scale,welcome,true,.35f,true);
            int maxDifference=0;
            for(int i=0;i<reference.capacity();i++)
                maxDifference=Math.max(maxDifference,Math.abs((reference.get(i)&255)-(snapped.get(i)&255)));
            require(maxDifference<=1,"text glow must follow the foreground's pixel alignment at scale "+scale+" diff "+maxDifference);
            require(ui.maskUploads()==uploads,"text glow alignment must reuse cached masks");
        }
        checkError("physical-pixel text and glow alignment");
    }
    private static ByteBuffer alignmentFrame(UiRenderer ui,float scale,TextEngine.Style style,boolean aligned,float offset,boolean shadow) {
        ui.beginFrame(WIDTH,HEIGHT,WIDTH/scale,HEIGHT/scale);
        try {
            ui.rect(0,0,WIDTH/scale,HEIGHT/scale,0,0xff000000);
            float x=(48+offset)/scale,y=(84+offset)/scale;
            String sample="Sullens · AV fi · cafe\u0301";
            if(shadow) ui.textShadow(sample,x,y,style,5.5f,0x87d5d7ff);
            if(aligned) ui.text(sample,x,y,style,0xffffffff);
            else ui.textFractional(sample,x,y,style,0xffffffff);
        } finally {ui.endFrame();}
        ByteBuffer pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
        GL11.glReadPixels(0,0,WIDTH,HEIGHT,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        return pixels;
    }
    private static void verifyLongText(UiRenderer ui) {
        ui.beginFrame(WIDTH,HEIGHT,WIDTH/4f,HEIGHT/4f);
        try {ui.text("Long shaped raster at scale four: "+"PacketAnalyzer ".repeat(18),4,30,
                new TextEngine.Style("sn-pro",12,Map.of("wght",400f)),0xffffffff);}
        finally {ui.endFrame();}
        checkError("oversized shaped text tiling");
    }
    private static void verifyShadow(UiRenderer ui) {
        ui.beginFrame(WIDTH,HEIGHT,WIDTH,HEIGHT);
        try {
            ui.rect(0,0,WIDTH,HEIGHT,0,0xffffffff);
            ui.shadow(80,80,120,80,12,0,12,0,0,0xff000000);
        } finally {ui.endFrame();}
        ByteBuffer pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
        GL11.glReadPixels(0,0,WIDTH,HEIGHT,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        int edge=pixels.get(((HEIGHT-1-120)*WIDTH+200)*4)&255;
        int near=pixels.get(((HEIGHT-1-120)*WIDTH+212)*4)&255;
        int far=pixels.get(((HEIGHT-1-120)*WIDTH+228)*4)&255;
        require(edge>90&&edge<170&&near>edge&&far>near&&far>245,"soft shadow falloff: "+edge+","+near+","+far);
        checkError("procedural soft shadow");
    }
    private static void verifyAntialiasFringeAndGradient(UiRenderer ui) {
        ui.beginFrame(WIDTH,HEIGHT,WIDTH,HEIGHT);
        try {
            ui.rect(0,0,WIDTH,HEIGHT,0,0xffffffff);
            ui.rect(80.75f,80.75f,40,40,0,0xff000000);
            ui.horizontalGradient(180.75f,80.75f,100,40,0,0xffff0000,0xff0000ff);
            ui.line(380.75f,80.75f,380.75f,120.75f,20,0xff000000);
        } finally {ui.endFrame();}
        ByteBuffer pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
        GL11.glReadPixels(0,0,WIDTH,HEIGHT,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        int edge=component(pixels,80,100,0),horizontalEdge=component(pixels,180,100,1);
        require(edge>150&&edge<250,"fractional shape antialias fringe "+edge);
        require(horizontalEdge>150&&horizontalEdge<250,"fractional horizontal gradient fringe "+horizontalEdge);
        int lineEdge=component(pixels,370,100,0);
        require(lineEdge>150&&lineEdge<250,"fractional line fringe "+lineEdge);
        require(component(pixels,200,100,0)>component(pixels,200,100,2),"gradient left endpoint");
        require(component(pixels,260,100,2)>component(pixels,260,100,0),"gradient right endpoint");
        require(Math.abs(component(pixels,200,90,0)-component(pixels,200,110,0))<=1,"horizontal gradient must not vary vertically");
        for(int x=201;x<260;x++) require(Math.abs(component(pixels,x,100,0)-component(pixels,x-1,100,0))<=4,"smooth gradient interpolation");
        checkError("antialias fringe and gradient direction");
    }

    private static void verifyRoundedClipping(UiRenderer ui) {
        BufferedImage image=new BufferedImage(4,4,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<4;y++) for(int x=0;x<4;x++) image.setRGB(x,y,0xff000000);
        ui.beginFrame(WIDTH,HEIGHT,WIDTH,HEIGHT);
        try {
            ui.rect(0,0,WIDTH,HEIGHT,0,0xffffffff);
            for(int type=0;type<3;type++) {
                float x=80.25f+type*120;
                ui.pushRoundedClip(x,180.25f,80,80,24);
                ui.pushClip(x,180.25f,80,80);
                if(type==0) ui.rect(x-20,160,120,120,0,0xff000000);
                else if(type==1) ui.image(image,x-20,160,120,120,0);
                else ui.text("MMM\nMMM",x-3,205,new TextEngine.Style("sn-pro",32,Map.of("wght",700f)),0xff000000);
                ui.popClip(); ui.popClip();
            }
            ui.pushRoundedClip(440.25f,180.25f,80,80,24);
            ui.pushRoundedClip(460.25f,180.25f,80,80,24);
            ui.rect(420,160,140,120,0,0xff000000);
            ui.popClip(); ui.popClip();
            ui.pushClip(600.25f,180.25f,0,80);
            ui.line(580,220,640,220,20,0xff000000);
            ui.popClip();
        } finally {ui.endFrame();}
        ByteBuffer pixels=BufferUtils.createByteBuffer(WIDTH*HEIGHT*4);
        GL11.glReadPixels(0,0,WIDTH,HEIGHT,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        float curve=UiCorners.effective(UiCorners.SMOOTHING,24,40,40);
        for(int type=0;type<3;type++) {
            int left=80+type*120,visible=0;
            for(int y=180;y<261;y++) for(int x=left;x<left+81;x++) {
                float qx=(float)Math.max(0,Math.abs(x+.5-(left+40.25))-16);
                float qy=(float)Math.max(0,Math.abs(y+.5-220.25)-16);
                double distance=UiCorners.span(qx,qy,curve)-24;
                int value=component(pixels,x,y,0);
                if(distance>2) require(value>250,"rounded clip leaked shader type "+type+" at "+x+","+y);
                if(value<150) visible++;
            }
            require(visible>100,"rounded clip hid shader type "+type);
        }
        require(component(pixels,465,185,0)<5,"nested continuous corners must fill the inner diagonal");
        require(component(pixels,461,181,0)>250,"nested rounded clips must retain the inner corner");
        require(component(pixels,480,220,0)<5,"nested rounded clip interior");
        require(component(pixels,600,220,0)>250,"empty fractional clip must draw nothing");
        checkError("rounded clips for shapes, images and text");
    }

    private static int component(ByteBuffer pixels,int x,int y,int channel) {
        return pixels.get(((HEIGHT-1-y)*WIDTH+x)*4+channel)&255;
    }

    private static void verifyStateRestoration(UiRenderer ui) {
        int beforeFramebuffer=GL11.glGetInteger(0x8CA6);
        int texture=GL11.glGenTextures(),vbo=GL15.glGenBuffers();
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE1);
        GlStateManager.bindTexture(texture); GlStateManager.enableTexture2D();
        GlStateManager.disableBlend(); GlStateManager.enableDepth(); GlStateManager.depthMask(true);
        GlStateManager.color(.2f,.4f,.6f,.8f);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,vbo);
        GL11.glViewport(5,6,900,600); GL11.glEnable(GL11.GL_SCISSOR_TEST); GL11.glScissor(9,10,800,500);
        GL13.glClientActiveTexture(GL13.GL_TEXTURE3);
        GL11.glMatrixMode(GL11.GL_TEXTURE);
        int beforeTexture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        ui.beginFrame(WIDTH,HEIGHT,WIDTH,HEIGHT);
        try {
            ui.rect(0,0,100,100,12,0x80ffffff);
            ui.beginComposite(.5f);
            ui.icon(30,30,28,0xffffffff,true);
            ui.beginComposite(.5f);
            ui.blur(0,0,100,100,12,3,.8f);
            ui.endComposite();ui.endComposite();
        } finally {ui.endFrame();}
        require(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)==GL13.GL_TEXTURE1,"active texture");
        require(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)==beforeTexture,"texture binding");
        require(GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)==vbo,"array buffer");
        require(GL11.glGetInteger(GL11.GL_MATRIX_MODE)==GL11.GL_TEXTURE,"matrix mode");
        require(GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE)==GL13.GL_TEXTURE3,"client texture unit");
        java.nio.IntBuffer viewport=BufferUtils.createIntBuffer(16),scissor=BufferUtils.createIntBuffer(16);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport); GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
        require(viewport.get(0)==5&&viewport.get(1)==6&&viewport.get(2)==900&&viewport.get(3)==600,"viewport");
        require(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)&&scissor.get(0)==9&&scissor.get(1)==10&&scissor.get(2)==800&&scissor.get(3)==500,"scissor");
        require(GL11.glGetInteger(0x8CA6)==beforeFramebuffer,"framebuffer binding");
        require(!GL11.glIsEnabled(GL11.GL_BLEND)&&GL11.glIsEnabled(GL11.GL_DEPTH_TEST),"blend/depth");
        require(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),"depth write mask");
        require(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)==0,"shader program");
        // Reusing cached game calls must still agree with the restored driver state.
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE1); GlStateManager.bindTexture(texture);
        GlStateManager.disableBlend(); GlStateManager.enableDepth(); GlStateManager.depthMask(true);
        require(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)==texture,"Minecraft texture cache");
        checkError("graphics state restoration");
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0); GL15.glDeleteBuffers(vbo);
        GlStateManager.bindTexture(0); GL11.glDeleteTextures(texture);
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0); GL13.glClientActiveTexture(GL13.GL_TEXTURE0); GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }
    private static void require(boolean value,String field) {if(!value) throw new AssertionError("UI leaked "+field);}
    private static void checkError(String phase) {
        int error=GL11.glGetError(); if(error!=GL11.GL_NO_ERROR) throw new AssertionError(phase+": GL error 0x"+Integer.toHexString(error));
    }
}
