package myau.platform;

import java.util.ArrayDeque;
import java.util.Arrays;
import static org.lwjgl.glfw.GLFW.*;

/** Queued GLFW mouse input in framebuffer pixels, with the legacy bottom-left origin. */
public final class Mouse {
    private static final boolean[] down = new boolean[16], eventDown = new boolean[16];
    private static final ArrayDeque<Event> events = new ArrayDeque<>();
    private static final FractionalDelta dx = new FractionalDelta(), dy = new FractionalDelta();
    private static final FractionalDelta wheelEvents = new FractionalDelta(), wheelPoll = new FractionalDelta();
    private static double x, y;
    private static boolean positioned, grabbed, inside;
    private static Event current;
    private record Event(int button, boolean pressed, int wheel, int x, int y) {}
    private Mouse() {}
    public static boolean isCreated() { return Display.isCreated(); }
    public static int getButtonCount() { return GLFW_MOUSE_BUTTON_LAST + 1; }
    public static boolean isButtonDown(int button) { return button >= 0 && button < down.length && (current == null ? down[button] : eventDown[button]); }
    public static boolean isInsideWindow() { return inside; }
    public static int getX() { return framebufferX(x,Display.windowWidth(),Display.getWidth()); }
    public static int getY() { return framebufferY(y,Display.windowHeight(),Display.getHeight()); }
    public static int framebufferX(double x, int logicalWidth, int pixels) {
        return (int)Math.floor(x * pixels / Math.max(1,logicalWidth));
    }
    public static int framebufferY(double y, int logicalHeight, int pixels) {
        return pixels - 1 - (int)Math.floor(y * pixels / Math.max(1,logicalHeight));
    }
    public static int getDX() { return dx.take(); }
    public static int getDY() { return dy.take(); }
    public static int getDWheel() { return wheelPoll.take(); }
    public static boolean next() { current = events.poll(); if (current != null && current.button >= 0) eventDown[current.button] = current.pressed; return current != null; }
    public static int getEventButton() { return current == null ? -1 : current.button; }
    public static boolean getEventButtonState() { return current != null && current.pressed; }
    public static int getEventDWheel() { return current == null ? 0 : current.wheel; }
    public static int getEventX() { return current == null ? getX() : current.x; }
    public static int getEventY() { return current == null ? getY() : current.y; }
    public static void cursorEvent(double nextX, double nextY) {
        if (grabbed && positioned) {
            dx.add(nextX-x);
            dy.add(y-nextY);
        }
        x=nextX; y=nextY; positioned=true;
        events.add(new Event(-1,false,0,getX(),getY()));
    }
    public static void buttonEvent(int button, int action) {
        if (button < 0 || button >= down.length) return;
        down[button]=action != GLFW_RELEASE;
        events.add(new Event(button,down[button],0,getX(),getY()));
    }
    public static void scrollEvent(double amount) {
        wheelEvents.add(amount*120); wheelPoll.add(amount*120);
        int step=wheelEvents.take();
        if (step != 0) events.add(new Event(-1,false,step,getX(),getY()));
    }
    public static void enterEvent(boolean entered) { inside=entered; }
    public static void setGrabbed(boolean value) {
        if (!isCreated()) return;
        glfwSetInputMode(Display.handle(),GLFW_CURSOR,value ? GLFW_CURSOR_DISABLED : GLFW_CURSOR_NORMAL);
        grabbed=value; positioned=false; dx.clear(); dy.clear();
    }
    public static void setCursorPosition(int px, int py) {
        if (!isCreated() || Display.isWayland() || !Display.isActive()) return;
        glfwSetCursorPos(Display.handle(),px*(double)Display.windowWidth()/Math.max(1,Display.getWidth()),
                (Display.getHeight()-1-py)*(double)Display.windowHeight()/Math.max(1,Display.getHeight()));
        positioned=false;
    }
    public static void reset() {
        Arrays.fill(down,false); Arrays.fill(eventDown,false); events.clear(); current=null;
        dx.clear(); dy.clear(); wheelEvents.clear(); wheelPoll.clear(); positioned=false;
    }
    public static void destroy() { reset(); grabbed=false; inside=false; }
}
