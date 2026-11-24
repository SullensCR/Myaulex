package myau;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import myau.config.Config;
import myau.platform.GlfwProbeContext;
import myau.render.menu.MenuScene;
import myau.render.menu.MenuState;
import myau.render.boot.BootScene;
import myau.render.ui.UiRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** The actual menu shaders/assets/fonts in a hidden framebuffer, with isolated client state. */
public final class MenuProbe {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length == 0 ? "target/menu" : args[0]);
        Files.createDirectories(output);
        Path config = Files.createTempDirectory("myau-menu-probe-");
        Myau.initializeServices(config, Runnable::run);
        try (GlfwProbeContext context = new GlfwProbeContext(1920, 1080); UiRenderer ui = new UiRenderer()) {
            OpenGlHelper.initializeTextures();
            MenuState state = new MenuState(Myau.settings());
            MenuScene scene = new MenuScene();
            state.enter(0);
            require(!state.loggedIn(), "fresh client starts at Welcome");
            render(ui, scene, state, 352, 480, -1, -1, 0, output.resolve("welcome-entry.png"));
            render(ui, scene, state, 352, 480, -1, -1, 90_000_000L, output.resolve("welcome-entry-mid.png"));
            render(ui, scene, state, 352, 480, -1, -1, 180_000_000L, output.resolve("welcome.png"));
            render(ui, scene, state, 704, 960, -1, -1, 180_000_000L, output.resolve("welcome-2x.png"));
            var welcome=state.layout(704,960);var login=welcome.controls().getFirst().bounds();
            render(ui,scene,state,704,960,login.x()+login.width()/2,login.y()+login.height()/2,180_000_000L,output.resolve("welcome-hover.png"));
            render(ui,scene,state,704,960,login.x()+login.width()/2,login.y()+login.height()/2,300_000_000L,output.resolve("welcome-hover.png"));
            int masks = ui.maskUploads(), images = ui.imageUploads();
            render(ui, scene, state, 704, 960, -1, -1, 180_000_000L, output.resolve("welcome-warm.png"));
            require(masks == ui.maskUploads() && images == ui.imageUploads(), "warm welcome reuses glyph/glow/icon uploads");
            Myau.settings().setWelcomeCompleted(true);
            Config.savePersistent();
            state.beginAccountSwap(true, Myau.settings().username(), 180_000_000L);
            state.update(260_000_000L);
            render(ui, scene, state, 352, 480, -1, -1, 260_000_000L, output.resolve("main-entry.png"));
            render(ui, scene, state, 352, 480, -1, -1, 310_000_000L, output.resolve("main-entry-mid.png"));
            render(ui, scene, state, 352, 480, -1, -1, 360_000_000L, output.resolve("main-menu.png"));
            render(ui, scene, state, 704, 960, -1, -1, 360_000_000L, output.resolve("main-menu-2x.png"));
            var layout = state.layout(704, 960);
            var play = layout.controls().stream().filter(c -> c.action() == MenuState.Action.PLAY).findFirst().orElseThrow();
            float playX = play.bounds().x() + play.bounds().width() / 2, playY = play.bounds().y() + play.bounds().height() / 2;
            render(ui, scene, state, 704, 960, playX, playY, 360_000_000L, output.resolve("main-menu-hover-start.png"));
            render(ui, scene, state, 704, 960, playX, playY, 420_000_000L, output.resolve("main-menu-hover-mid.png"));
            render(ui, scene, state, 704, 960, playX, playY, 480_000_000L, output.resolve("main-menu-hover.png"));
            state.click(layout, playX, playY, 0, 480_000_000L);
            render(ui, scene, state, 704, 960, playX, playY, 510_000_000L, output.resolve("main-menu-press-mid.png"));
            state.releasePress(510_000_000L);
            render(ui, scene, state, 704, 960, playX, playY, 560_000_000L, output.resolve("main-menu-press-release-mid.png"));
            var account = layout.controls().stream().filter(c -> c.action() == MenuState.Action.LOGOUT).findFirst().orElseThrow();
            render(ui, scene, state, 704, 960, account.bounds().x()+10, account.bounds().y()+9, 600_000_000L,
                    output.resolve("main-menu-logout-delay.png"));
            render(ui,scene,state,704,960,account.bounds().x()+10,account.bounds().y()+9,900_000_000L,output.resolve("main-menu-logout.png"));
            render(ui,scene,state,704,960,account.bounds().x()+10,account.bounds().y()+9,1_000_000_000L,output.resolve("main-menu-logout.png"));
            for (int[] size : new int[][]{{1920,1080},{320,180},{200,600}})
                render(ui, scene, state, size[0], size[1], -1, -1, 600_000_000L, output.resolve("main-menu-"+size[0]+"x"+size[1]+".png"));
            require(Config.readObject(config.resolve("client.json")).getAsJsonObject("client")
                    .get("welcome-completed").getAsBoolean(), "welcome choice is saved");
            verifyBrandHandoff(ui,scene,state,output);
            require(GL11.glGetError() == GL11.GL_NO_ERROR, "menu leaves GL clean");
            System.out.println("Menu probe passed: " + GL11.glGetString(GL11.GL_RENDERER));
            System.out.println(ui.stats());
        } finally { Myau.shutdown(); }
    }

    private static BufferedImage render(UiRenderer ui, MenuScene scene, MenuState state, int w, int h, float mx, float my, Path output) throws Exception {
        return render(ui, scene, state, w, h, mx, my, 180_000_000L, output);
    }
    private static BufferedImage render(UiRenderer ui, MenuScene scene, MenuState state, int w, int h, float mx, float my, long nowNanos, Path output) throws Exception {
        GL11.glClearColor(0,0,0,1); GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        state.update(nowNanos);
        var layout = state.layout(w,h);
        ui.enterSurface(UiRenderer.Surface.SCREEN, state);
        try {
            ui.beginFrame(w,h,layout.width(),layout.height());
            try { scene.render(ui,state,layout,mx,my,nowNanos); }
            finally { ui.endFrame(); }
        } finally { ui.leaveSurface(); }
        require(GL11.glGetError() == GL11.GL_NO_ERROR,"GL error in " + output.getFileName());
        BufferedImage image=capture(w,h);
        int bright=0;
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
            int color=image.getRGB(x,y);
            if((color>>16&255)>80&&(color&255)>120) bright++;
        }
        require(bright>30,"visible menu glyphs and artwork");
        near(image.getRGB(w-1,0),0xff191b2a,1,"top gradient");
        near(image.getRGB(w-1,h-1),0xff141628,1,"bottom gradient");
        ImageIO.write(image,"png",output.toFile());
        return image;
    }

    private static BufferedImage capture(int w,int h) {
        ByteBuffer pixels = BufferUtils.createByteBuffer(w*h*4);
        GL11.glReadPixels(0,0,w,h,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        BufferedImage image = new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) {
            int at=((h-1-y)*w+x)*4;
            int r=pixels.get(at)&255,g=pixels.get(at+1)&255,b=pixels.get(at+2)&255;
            image.setRGB(x,y,0xff000000|r<<16|g<<8|b);
        }
        return image;
    }

    private static void verifyBrandHandoff(UiRenderer ui,MenuScene scene,MenuState state,Path output) throws Exception {
        for(int[] size:new int[][]{{352,480},{1920,1080},{320,180},{200,600}}) {
            int w=size[0],h=size[1];
            ui.enterSurface(UiRenderer.Surface.BOOT,state);
            try {BootScene.render(ui,w,h,"Starting Minecraft",100,0,0);}
            finally {ui.leaveSurface();BootScene.release();}
            BufferedImage boot=capture(w,h);
            ImageIO.write(boot,"png",output.resolve("handoff-boot-"+w+"x"+h+".png").toFile());
            BufferedImage menu=render(ui,scene,state,w,h,-1,-1,600_000_000L,output.resolve("handoff-menu-"+w+"x"+h+".png"));
            var layout=BootScene.layout(w,h);
            float scale=layout.scale();
            int left=Math.max(0,(int)((layout.centerX()-55)*scale)),right=Math.min(w,(int)Math.ceil((layout.centerX()+55)*scale));
            int top=Math.max(0,(int)((layout.catY()-10)*scale)),bottom=Math.min(h,(int)Math.ceil((layout.catY()+165)*scale));
            int compared=0;
            for(int y=top;y<bottom;y++) for(int x=left;x<right;x++) {
                int pixel=boot.getRGB(x,y),background=boot.getRGB(0,y);
                if(difference(pixel,background)>3) {near(menu.getRGB(x,y),pixel,2,"cat must not move or resize at handoff");compared++;}
            }
            require(compared>30,"visible unchanged cat pixels");
            top=Math.max(0,(int)((layout.footerBaseline()-10)*scale));
            bottom=Math.min(h,(int)Math.ceil((layout.footerBaseline()+4)*scale));
            left=Math.max(0,(int)((layout.centerX()-50)*scale));right=Math.min(w,(int)Math.ceil((layout.centerX()+50)*scale));
            for(int y=top;y<bottom;y++) for(int x=left;x<right;x++)
                near(menu.getRGB(x,y),boot.getRGB(x,y),2,"version must not move or resize at handoff");
        }
    }
    private static int difference(int a,int b) {
        int result=0;
        for(int shift:new int[]{0,8,16}) result=Math.max(result,Math.abs((a>>shift&255)-(b>>shift&255)));
        return result;
    }
    private static void near(int a,int b,int tolerance,String message) {
        for(int shift:new int[]{0,8,16}) require(Math.abs((a>>shift&255)-(b>>shift&255))<=tolerance,message);
    }
    private static void require(boolean value,String message) { if(!value) throw new AssertionError(message); }
}
