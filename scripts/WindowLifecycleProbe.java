import myau.platform.*;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

/** Hidden-window backend selection, failure recovery and native teardown checks. */
public final class WindowLifecycleProbe {
    public static void main(String[] args) throws Exception {
        if(args.length>0 && args[0].equals("context-failure")) {
            try {Display.createHidden(320,240);throw new AssertionError("Invalid GL binding configuration must fail");}
            catch(WindowException expected){ }
            require(!Display.isCreated() && !Keyboard.isCreated() && !Mouse.isCreated(),"failed context retained window/input");
            Display.destroy();
            System.out.println("OpenGL binding failure released the native window and platform state");return;
        }
        if(args.length>0 && args[0].equals("failure")) {
            try {Display.createHidden(320,240);throw new AssertionError("Forced unavailable backend must fail");}
            catch(WindowException expected){ }
            require(!Display.isCreated() && !Keyboard.isCreated() && !Mouse.isCreated(),"failed startup retained state");
            System.setProperty("myau.window.backend","x11");
        }
        try {Display.createHidden(0,240);throw new AssertionError("Invalid window size must fail");}
        catch(WindowException expectedFailure){ }
        require(!Display.isCreated() && !Keyboard.isCreated() && !Mouse.isCreated(),"failed window creation retained state");
        String expected=System.getProperty("myau.probe.expectedBackend");
        for(int i=0;i<3;i++) {
            Display.createHidden(320,240);
            try {
                require(Display.isCreated() && GL.getCapabilities().OpenGL11,"missing window/capabilities");
                if(expected!=null) require(expected.equals(Display.backendName()),"unexpected backend: "+Display.backendName());
                GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glPushMatrix();GL11.glLoadIdentity();GL11.glPopMatrix();
                require(GL11.glGetError()==GL11.GL_NO_ERROR,"legacy rendering requires a compatibility context");
                try{Display.create();throw new AssertionError("Duplicate create must fail");}
                catch(WindowException correct){require(Display.isCreated(),"duplicate create destroyed the existing window");}
            } finally {Display.destroy();}
            require(!Display.isCreated() && !Keyboard.isCreated() && !Mouse.isCreated(),"window state survived shutdown");
            try {GL.getCapabilities();throw new AssertionError("GL capabilities survived shutdown");}
            catch(IllegalStateException correct){ }
        }
        DisplayMode desktop=Display.getDesktopDisplayMode();
        try {Display.setFullscreen(true);require(desktop.equals(Display.getDisplayMode()),"initial fullscreen must select the desktop mode");}
        finally {Display.destroy();}
        verifyMinecraftInitialMode();
        System.out.println("Window lifecycle passed: selection, saved/launcher fullscreen before creation, three context cycles and clean teardown");
    }
    private static void verifyMinecraftInitialMode() throws Exception {
        var unsafeField=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");unsafeField.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)unsafeField.get(null);
        var fullscreen=Minecraft.class.getDeclaredField("fullscreen");fullscreen.setAccessible(true);
        var initialMode=Minecraft.class.getDeclaredMethod("setInitialDisplayMode");initialMode.setAccessible(true);
        var displayFullscreen=Display.class.getDeclaredField("fullscreen");displayFullscreen.setAccessible(true);
        for(boolean launcher:new boolean[]{false,true}) for(boolean saved:new boolean[]{false,true}) {
            Minecraft client=(Minecraft)unsafe.allocateInstance(Minecraft.class);
            client.displayWidth=640;client.displayHeight=360;
            client.gameSettings=new GameSettings();client.gameSettings.fullScreen=saved;
            fullscreen.setBoolean(client,launcher);
            try {
                initialMode.invoke(client);
                boolean expected=launcher||saved;
                require(!Display.isCreated(),"initial mode must precede the first window");
                require(client.isFullScreen()==expected&&displayFullscreen.getBoolean(null)==expected,
                        "saved and launcher fullscreen must reach native creation intent");
                DisplayMode wanted=expected?Display.getDesktopDisplayMode():new DisplayMode(640,360);
                require(wanted.equals(Display.getDisplayMode()),"initial window dimensions match fullscreen intent");
                require(client.displayWidth==wanted.width()&&client.displayHeight==wanted.height(),"initial framebuffer dimensions");
                require(client.gameSettings.fullScreen==saved,"startup must not rewrite saved fullscreen preference");
            } finally {Display.destroy();}
        }
    }

    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
