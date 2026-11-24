import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.Version;
import com.mojang.util.QueueLogAppender;

public final class MyaulexRuntimeProbe {
    public static void main(String[] args) {
        Logger logger = LogManager.getLogger("Myaulex-RuntimeProbe");
        logger.info("Standalone Java 21 logging smoke check");
        String queued = QueueLogAppender.getNextLogEvent("ServerGuiConsole");
        if (queued == null || !queued.contains("Standalone Java 21 logging smoke check")) {
            throw new AssertionError("Server GUI logging queue did not receive the event");
        }
        var nativeMemory=org.lwjgl.system.MemoryUtil.memAlloc(1);
        org.lwjgl.system.MemoryUtil.memFree(nativeMemory);
        String glfw=org.lwjgl.glfw.GLFW.glfwGetVersionString();
        if(org.lwjgl.opengl.GL.getFunctionProvider()==null || org.lwjgl.openal.ALC.getFunctionProvider()==null)
            throw new AssertionError("OpenGL/OpenAL native bindings did not load");
        System.out.println("LWJGL native loaded: " + Version.getVersion() + "; GLFW " + glfw);
        System.out.println("Java runtime: " + System.getProperty("java.version"));
        var versions = io.netty.util.Version.identify();
        if (versions.isEmpty()) throw new AssertionError("Netty version metadata is missing");
        String version = versions.values().iterator().next().artifactVersion();
        if (versions.values().stream().anyMatch(entry -> !version.equals(entry.artifactVersion()))) {
            throw new AssertionError("Mixed Netty versions: " + versions);
        }
        boolean epoll = io.netty.channel.epoll.Epoll.isAvailable();
        if (System.getProperty("os.name").equals("Linux")
                && System.getProperty("os.arch").equals("amd64") && !epoll) {
            throw new AssertionError("Linux x64 epoll failed to load", io.netty.channel.epoll.Epoll.unavailabilityCause());
        }
        System.out.println("Netty runtime: " + version + ", epoll available: " + epoll);
        System.out.println("Netty Bootstrap: " + io.netty.bootstrap.Bootstrap.class
                .getProtectionDomain().getCodeSource().getLocation());
        try (var text = new myau.render.font.TextEngine()) {
            var bitmap = text.rasterize("Myaulex native typography",
                    new myau.render.font.TextEngine.Style("sn-pro",12,java.util.Map.of("wght",400f)),1);
            if(bitmap.advance()<=0 || !text.axes("google-sans-flex").containsKey("ROND"))
                throw new AssertionError("Packaged native text engine failed");
            System.out.println("Native text runtime: HarfBuzz / FreeType, real variable-font rasterization passed");
        }
        LogManager.shutdown();
    }
}
