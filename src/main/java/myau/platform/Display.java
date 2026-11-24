package myau.platform;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.Version;
import org.lwjgl.glfw.Callbacks;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.glfw.GLFWImage;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.JNI;
import org.lwjgl.system.linux.LinuxLibrary;
import static org.lwjgl.system.MemoryUtil.memAddress;
import static org.lwjgl.glfw.GLFW.*;

/** Owns the client's single GLFW window and desktop OpenGL compatibility context. */
public final class Display {
    private static final Logger LOGGER=LogManager.getLogger("Myaulex-Window");
    private static long window;
    private static boolean driverPrepared, initialized, fullscreen, resizable=true, visible=true, focused, resized, focusLost;
    private static int width=854, height=480, logicalWidth=854, logicalHeight=480, windowX=80, windowY=80;
    private static DisplayMode mode=new DisplayMode(width,height);
    private static String title="Minecraft 1.8.9", lastError="Unknown GLFW error";
    private static GLFWErrorCallback errorCallback;
    private static List<Integer> attempts;
    private static int attempt;
    private static Thread owner;
    private static long frameDeadline;
    private Display() {}
    public static long handle() { return window; }
    public static boolean isCreated() { return window != 0; }
    public static boolean isActive() { return isCreated() && focused; }
    public static boolean isWayland() { return initialized && glfwGetPlatform() == GLFW_PLATFORM_WAYLAND; }
    public static int getWidth() { return width; }
    public static int getHeight() { return height; }
    public static int windowWidth() { return logicalWidth; }
    public static int windowHeight() { return logicalHeight; }
    public static boolean isCloseRequested() { return isCreated() && glfwWindowShouldClose(window); }
    public static boolean wasResized() { boolean result=resized; resized=false; return result; }
    public static boolean consumeFocusLost() { boolean result=focusLost; focusLost=false; return result; }
    public static DisplayMode getDisplayMode() { return mode; }
    public static void setTitle(String value) { title=value; if (isCreated()) glfwSetWindowTitle(window,value); }
    public static void setResizable(boolean value) { resizable=value; if (isCreated()) glfwSetWindowAttrib(window,GLFW_RESIZABLE,value?GLFW_TRUE:GLFW_FALSE); }

    private static void initialize() throws WindowException {
        if (initialized) return;
        if (errorCallback == null) errorCallback=GLFWErrorCallback.create((code,description)-> {
            lastError=GLFWErrorCallback.getDescription(description);
            LOGGER.warn("GLFW {}: {}",code,lastError);
        }).set();
        if (attempts == null) {
            String backend=System.getProperty("myau.window.backend",System.getenv().getOrDefault("MYAULEX_WINDOW_BACKEND","auto"));
            boolean connection=System.getenv("WAYLAND_DISPLAY") != null || System.getenv("WAYLAND_SOCKET") != null;
            attempts=WindowBackend.attempts(backend,System.getProperty("os.name").equals("Linux"),connection);
        }
        prepareWaylandDriver();
        while (attempt < attempts.size()) {
            glfwInitHint(GLFW_PLATFORM,attempts.get(attempt));
            glfwInitHint(GLFW_WAYLAND_LIBDECOR,visible?GLFW_WAYLAND_PREFER_LIBDECOR:GLFW_WAYLAND_DISABLE_LIBDECOR);
            if (glfwInit()) { initialized=true; return; }
            glfwTerminate(); attempt++;
            if (attempt < attempts.size()) LOGGER.warn("Native Wayland initialization failed; retrying X11/XWayland");
        }
        throw new WindowException("Could not initialize the selected window backend: "+lastError);
    }
    private static void prepareWaylandDriver() throws WindowException {
        if (!attempts.contains(GLFW_PLATFORM_WAYLAND)) return;
        String threading=System.getenv("__GL_THREADED_OPTIMIZATIONS");
        if ("1".equals(threading) && java.nio.file.Files.isRegularFile(java.nio.file.Path.of("/proc/driver/nvidia/version"))) {
            if (attempts.size()==1)
                throw new WindowException("Native Wayland with NVIDIA requires __GL_THREADED_OPTIMIZATIONS=0; unset it or use x11");
            // Entering the broken EGL path can also poison the subsequent GLX fallback.
            attempts=List.of(GLFW_PLATFORM_X11);
            LOGGER.warn("NVIDIA threading was explicitly enabled; selecting X11/XWayland before EGL initialization");
            return;
        }
        if (driverPrepared || threading != null) return;
        // NVIDIA's Java/EGL threading heuristic breaks Wayland context teardown (GLFW #2680).
        try (LinuxLibrary libc=new LinuxLibrary("libc.so.6"); MemoryStack stack=MemoryStack.stackPush()) {
            long setenv=libc.getFunctionAddress("setenv");
            if (setenv==0 || JNI.invokePPI(memAddress(stack.ASCII("__GL_THREADED_OPTIMIZATIONS")),
                    memAddress(stack.ASCII("0")),0,setenv)!=0)
                throw new WindowException("Could not apply the process-local NVIDIA Wayland workaround");
            driverPrepared=true;
            LOGGER.info("Wayland driver default: __GL_THREADED_OPTIMIZATIONS=0 (explicit environment overrides are respected)");
        }
    }
    public static void create() throws WindowException { create(8); }
    public static void create(int depthBits) throws WindowException {
        if (isCreated()) throw new WindowException("Window already exists");
        owner=Thread.currentThread();
        while (true) {
            try {
                initialize();
                glfwDefaultWindowHints();
                glfwWindowHint(GLFW_VISIBLE,visible?GLFW_TRUE:GLFW_FALSE);
                glfwWindowHint(GLFW_RESIZABLE,resizable?GLFW_TRUE:GLFW_FALSE);
                glfwWindowHint(GLFW_RED_BITS,8); glfwWindowHint(GLFW_GREEN_BITS,8); glfwWindowHint(GLFW_BLUE_BITS,8);
                glfwWindowHint(GLFW_ALPHA_BITS,0); glfwWindowHint(GLFW_DEPTH_BITS,depthBits);
                if (isWayland()) glfwWindowHintString(GLFW_WAYLAND_APP_ID,"myau.Myaulex-V2");
                // Default desktop context hints retain legacy matrix stacks, arrays and display lists.
                glfwGetError(null);
                window=glfwCreateWindow(mode.width(),mode.height(),title,fullscreen?primaryMonitor():0,0);
                if (window == 0 || glfwGetError(null)!=GLFW_NO_ERROR) throw new WindowException("Could not create an OpenGL window: "+lastError);
                glfwMakeContextCurrent(window);
                if (glfwGetError(null)!=GLFW_NO_ERROR || glfwGetCurrentContext()!=window)
                    throw new WindowException("Could not make the OpenGL context current: "+lastError);
                GL.createCapabilities();
                logicalWidth=mode.width(); logicalHeight=mode.height(); width=logicalWidth; height=logicalHeight;
                refreshSize(); focused=glfwGetWindowAttrib(window,GLFW_FOCUSED)==GLFW_TRUE;
                installCallbacks();
                LOGGER.info("LWJGL {}, backend {}, OpenGL {} / {}",Version.getVersion(),backendName(),
                        GL11.glGetString(GL11.GL_VERSION),GL11.glGetString(GL11.GL_RENDERER));
                return;
            } catch (RuntimeException | LinkageError | WindowException failure) {
                releaseWindow();
                if (initialized) glfwTerminate(); initialized=false;
                attempt++;
                if (attempts != null && attempt < attempts.size()) {
                    LOGGER.warn("Native Wayland window/context creation failed; retrying X11/XWayland",failure);
                    continue;
                }
                destroy();
                if (failure instanceof WindowException exception) throw exception;
                throw new WindowException("Could not create the window/context",failure);
            }
        }
    }
    public static void createHidden(int w,int h) throws WindowException {
        visible=false; mode=new DisplayMode(w,h); create(24);
    }
    private static void installCallbacks() {
        glfwSetFramebufferSizeCallback(window,(handle,w,h)-> { if (w>0 && h>0) {width=w;height=h;resized=true;} });
        glfwSetWindowSizeCallback(window,(handle,w,h)-> {if(w>0 && h>0){logicalWidth=w;logicalHeight=h;resized=true;}});
        glfwSetWindowContentScaleCallback(window,(handle,x,y)-> {refreshSize();resized=true;});
        glfwSetWindowFocusCallback(window,(handle,value)-> {
            focused=value; Keyboard.reset(); Mouse.reset();
            if (!value) { Mouse.setGrabbed(false); focusLost=true; }
        });
        glfwSetKeyCallback(window,(handle,key,scan,action,mods)-> { if(focused) Keyboard.keyEvent(key,scan,action); });
        glfwSetCharCallback(window,(handle,codePoint)-> { if(focused) Keyboard.characterEvent(codePoint); });
        glfwSetCursorPosCallback(window,(handle,x,y)-> Mouse.cursorEvent(x,y));
        glfwSetCursorEnterCallback(window,(handle,entered)-> Mouse.enterEvent(entered));
        glfwSetMouseButtonCallback(window,(handle,button,action,mods)-> {if(focused) Mouse.buttonEvent(button,action);});
        glfwSetScrollCallback(window,(handle,x,y)-> {if(focused) Mouse.scrollEvent(y);});
    }
    private static void refreshSize() {
        if (!isCreated()) return;
        try (MemoryStack stack=MemoryStack.stackPush()) {
            var w=stack.mallocInt(1); var h=stack.mallocInt(1);
            glfwGetFramebufferSize(window,w,h); if(w.get(0)>0 && h.get(0)>0){width=w.get(0);height=h.get(0);}
            glfwGetWindowSize(window,w,h); if(w.get(0)>0 && h.get(0)>0){logicalWidth=w.get(0);logicalHeight=h.get(0);}
        }
    }
    public static String backendName() {
        if (!initialized) return "uninitialized";
        return switch(glfwGetPlatform()) {case GLFW_PLATFORM_WAYLAND->"wayland"; case GLFW_PLATFORM_X11->"x11";
            case GLFW_PLATFORM_WIN32->"win32"; case GLFW_PLATFORM_COCOA->"cocoa"; default->"unknown";};
    }
    private static long primaryMonitor() throws WindowException {
        initialize(); long monitor=glfwGetPrimaryMonitor();
        if(monitor==0) throw new WindowException("No monitor is available");
        return monitor;
    }
    private static DisplayMode videoMode(GLFWVidMode value) throws WindowException {
        if(value==null) throw new WindowException("No monitor video mode is available");
        return new DisplayMode(value.width(),value.height(),value.redBits()+value.greenBits()+value.blueBits()+8,value.refreshRate());
    }
    public static DisplayMode getDesktopDisplayMode() throws WindowException { return videoMode(glfwGetVideoMode(primaryMonitor())); }
    public static DisplayMode[] getAvailableDisplayModes() throws WindowException {
        long monitor=primaryMonitor();
        if(isWayland()) return new DisplayMode[]{getDesktopDisplayMode()};
        var modes=glfwGetVideoModes(monitor);
        if(modes==null) return new DisplayMode[]{getDesktopDisplayMode()};
        DisplayMode[] result=new DisplayMode[modes.remaining()];
        for(int i=0;i<result.length;i++) result[i]=videoMode(modes.get(i));
        return result;
    }
    public static void setDisplayMode(DisplayMode value) throws WindowException {
        if(value.width()<=0 || value.height()<=0) throw new WindowException("Invalid window dimensions");
        mode=value;
        if (!isCreated()) {width=logicalWidth=value.width();height=logicalHeight=value.height();return;}
        if (!fullscreen) glfwSetWindowSize(window,value.width(),value.height());
    }
    public static void setFullscreen(boolean value) throws WindowException {
        if (!isCreated()) {
            if (value) setDisplayMode(getDesktopDisplayMode());
            fullscreen=value;
            return;
        }
        if (fullscreen==value) return;
        if (value) {
            if (!isWayland()) try(MemoryStack stack=MemoryStack.stackPush()) {
                var x=stack.mallocInt(1);var y=stack.mallocInt(1);glfwGetWindowPos(window,x,y);windowX=x.get(0);windowY=y.get(0);
            }
            DisplayMode target=isWayland()?getDesktopDisplayMode():mode;
            glfwSetWindowMonitor(window,primaryMonitor(),0,0,target.width(),target.height(),target.frequency()>0?target.frequency():GLFW_DONT_CARE);
        } else glfwSetWindowMonitor(window,0,windowX,windowY,mode.width(),mode.height(),GLFW_DONT_CARE);
        fullscreen=value; refreshSize(); resized=true;
    }
    public static void setVSyncEnabled(boolean value) { if(isCreated()){checkOwner();glfwSwapInterval(value?1:0);} }
    public static void setIcon(ByteBuffer[] buffers) {
        if(!isCreated() || isWayland()) return;
        try(GLFWImage.Buffer icons=GLFWImage.calloc(buffers.length)) {
            for(int i=0;i<buffers.length;i++){int size=(int)Math.sqrt(buffers[i].remaining()/4);icons.get(i).set(size,size,buffers[i]);}
            glfwSetWindowIcon(window,icons);
        }
    }
    public static String getClipboardString() {
        if(!isCreated()) return "";
        String value=glfwGetClipboardString(window); return value==null?"":value;
    }
    public static void setClipboardString(String value) { if(isCreated() && value!=null && !value.isEmpty()) glfwSetClipboardString(window,value); }
    public static void update() {
        if(!isCreated()) return; checkOwner(); glfwSwapBuffers(window); glfwPollEvents();
    }
    public static void sync(int fps) {
        if(fps<=0){frameDeadline=0;return;}
        long now=System.nanoTime(),period=1_000_000_000L/fps;
        if(frameDeadline==0 || now-frameDeadline>period) frameDeadline=now;
        while((now=System.nanoTime())<frameDeadline) LockSupport.parkNanos(frameDeadline-now);
        frameDeadline=Math.max(now,frameDeadline)+period;
    }
    private static void checkOwner() { if(Thread.currentThread()!=owner) throw new IllegalStateException("Window/context belongs to the client thread"); }
    private static void releaseWindow() {
        if(window!=0) {
            Callbacks.glfwFreeCallbacks(window);
            // Failed GL binding initialization must still release GLFW's already-created window.
            try {GL.setCapabilities(null);} catch(LinkageError unavailable) { }
            glfwMakeContextCurrent(0);glfwDestroyWindow(window);window=0;
        }
        Keyboard.reset();Mouse.destroy();focused=false;focusLost=false;resized=false;frameDeadline=0;
    }
    public static void destroy() {
        if(isCreated()) checkOwner();
        releaseWindow();
        if(initialized) glfwTerminate(); initialized=false;
        if(errorCallback!=null){glfwSetErrorCallback(null);errorCallback.free();errorCallback=null;}
        attempts=null;attempt=0;owner=null;visible=true;fullscreen=false;
    }
}
