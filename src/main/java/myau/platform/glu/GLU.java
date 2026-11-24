package myau.platform.glu;

/** Required legacy projection API; the algorithms remain in Project. */
public final class GLU extends Project {
    public static final float PI = 3.1415927f;
    public static String gluErrorString(int error) {
        return switch (error) {
            case 0 -> "No error";
            case 0x0500 -> "Invalid enum";
            case 0x0501 -> "Invalid value";
            case 0x0502 -> "Invalid operation";
            case 0x0503 -> "Stack overflow";
            case 0x0504 -> "Stack underflow";
            case 0x0505 -> "Out of memory";
            case 0x0506 -> "Invalid framebuffer operation";
            default -> "Unknown OpenGL error " + error;
        };
    }
}
