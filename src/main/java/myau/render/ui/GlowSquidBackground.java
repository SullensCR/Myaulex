package myau.render.ui;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;
import javax.imageio.ImageIO;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL;

/** Screen-owned port of Minecraft Plus!'s squid sprites and swimming shader. */
public final class GlowSquidBackground implements AutoCloseable {
    static final String ASSETS = "/assets/myau/renderer/glowsquid/";
    private final float seed = ThreadLocalRandom.current().nextFloat();
    private final long started = System.nanoTime();
    private UiShader shader;
    private int texture, timeUniform, viewportUniform, seedUniform, instanceUniform;
    private boolean failed;

    public boolean render(int width, int height) {
        return render(width, height, (float)((System.nanoTime() - started) / 1_000_000_000.0));
    }

    boolean render(int width, int height, float seconds) {
        if (width <= 0 || height <= 0 || failed) return false;
        if (!GL.getCapabilities().OpenGL20) return false;
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int previousTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_ALL_ATTRIB_BITS);
        try {
            // Raw GL stays inside this boundary so Minecraft's cached state remains valid.
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (shader == null) initialize();
            GL11.glViewport(0, 0, width, height);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LESS);
            GL11.glDepthMask(true);
            GL11.glDepthRange(0, 1);
            GL11.glColorMask(true, true, true, true);
            GL11.glClearColor(0, 0, 0, 1);
            GL11.glClearDepth(1);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL20.glUseProgram(shader.id);
            GL20.glUniform1f(timeUniform, seconds);
            GL20.glUniform2f(viewportUniform, width, height);
            GL20.glUniform1f(seedUniform, seed);
            for (int i = 0; i < 32; i++) {
                GL20.glUniform1i(instanceUniform, i);
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glTexCoord2f(0, 0); GL11.glVertex2f(-32, -32);
                GL11.glTexCoord2f(1, 0); GL11.glVertex2f(32, -32);
                GL11.glTexCoord2f(1, 1); GL11.glVertex2f(32, 32);
                GL11.glTexCoord2f(0, 1); GL11.glVertex2f(-32, 32);
                GL11.glEnd();
            }
            // Sprite depth orders the squids, then must leave room for the menu foreground.
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            return true;
        } catch (IOException | RuntimeException failure) {
            close();
            failed = true;
            LogManager.getLogger("Myaulex").warn("Glow Squid background unavailable; using panorama", failure);
            return false;
        } finally {
            GL20.glUseProgram(previousProgram);
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
            GL13.glActiveTexture(previousTexture);
        }
    }

    private void initialize() throws IOException {
        BufferedImage image;
        try (InputStream input = resource("squids.png")) { image = ImageIO.read(input); }
        if (image == null || image.getWidth() != 128 || image.getHeight() != 640)
            throw new IOException("Expected the 2-column, 10-frame squid sprite sheet");
        shader = new UiShader(shaderSource("squid.vert"), shaderSource("squid.frag"));
        timeUniform = shader.uniform("time");
        viewportUniform = shader.uniform("viewport");
        seedUniform = shader.uniform("seed");
        instanceUniform = shader.uniform("instanceId");
        ByteBuffer pixels = BufferUtils.createByteBuffer(128 * 640 * 4);
        for (int y = 0; y < 640; y++) for (int x = 0; x < 128; x++) {
            int argb = image.getRGB(x, y);
            pixels.put((byte)(argb >> 16)).put((byte)(argb >> 8)).put((byte)argb).put((byte)(argb >> 24));
        }
        pixels.flip();
        texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 128, 640, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        GL20.glUseProgram(shader.id);
        GL20.glUniform1i(shader.uniform("squid"), 0);
    }

    private static String shaderSource(String name) throws IOException {
        try (InputStream input = resource(name)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static InputStream resource(String name) throws IOException {
        InputStream input = GlowSquidBackground.class.getResourceAsStream(ASSETS + name);
        if (input == null) throw new IOException("Missing Glow Squid resource: " + name);
        return input;
    }

    @Override public void close() {
        if (shader != null) { shader.close(); shader = null; }
        if (texture != 0) { GL11.glDeleteTextures(texture); texture = 0; }
        failed = false;
    }
}
