package myau.render.ui;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import myau.platform.GlfwProbeContext;

/** Offscreen animation/state/lifecycle checks, without launching Minecraft. */
public final class GlowSquidProbe {
    private static final int WIDTH = 1100, HEIGHT = 720;

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length == 0 ? "target/glow-squid-probe" : args[0]);
        Files.createDirectories(output);
        GlfwProbeContext buffer=new GlfwProbeContext(WIDTH,HEIGHT);
        try {
            buffer.makeCurrent(); OpenGlHelper.initializeTextures();
            try (GlowSquidBackground background = new GlowSquidBackground()) {
                // Fixed fixture seed makes captures comparable across native window backends.
                var seed=GlowSquidBackground.class.getDeclaredField("seed");seed.setAccessible(true);seed.setFloat(background,.5f);
                int[] first = capture(background, WIDTH, HEIGHT, 1, output.resolve("squids-1s.png"));
                int[] repeat = capture(background, WIDTH, HEIGHT, 1, output.resolve("squids-repeat.png"));
                require(Arrays.equals(first, repeat), "same elapsed time must render the same frame");
                int[] later = capture(background, WIDTH, HEIGHT, 12, output.resolve("squids-12s.png"));
                int changed = 0;
                for (int i = 0; i < first.length; i++) if (first[i] != later[i]) changed++;
                require(changed > 500, "swimming/animation did not advance");
                capture(background, 640, 480, 20, output.resolve("squids-resized.png"));
                verifyState(background);
                verifyRelease(background);
                capture(background, WIDTH, HEIGHT, 21, output.resolve("squids-reopened.png"));
                verifyRelease(background);
            }
            checkError();
            System.out.println("Glow Squid probe passed: animation, resize, state restoration, release/reopen; "
                    + GL11.glGetString(GL11.GL_RENDERER));
        } finally { buffer.destroy(); }
    }

    private static int[] capture(GlowSquidBackground background, int width, int height, float seconds, Path file)
            throws Exception {
        require(background.render(width, height, seconds), "renderer fell back");
        checkError();
        ByteBuffer pixels = BufferUtils.createByteBuffer(width * height * 4);
        GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] colors = new int[width * height];
        int visible = 0;
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int at = ((height - 1 - y) * width + x) * 4;
            int r = pixels.get(at) & 255, g = pixels.get(at + 1) & 255, b = pixels.get(at + 2) & 255;
            int color = 0xff000000 | r << 16 | g << 8 | b;
            colors[y * width + x] = color; image.setRGB(x, y, color);
            if (r + g + b > 50) visible++;
        }
        require(visible > 500, "no visible squid sprites");
        require(visible < width * height / 2, "background is not predominantly black");
        ImageIO.write(image, "png", file.toFile());
        java.nio.FloatBuffer depth = BufferUtils.createFloatBuffer(width * height);
        GL11.glReadPixels(0, 0, width, height, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, depth);
        for (int i = 0; i < depth.capacity(); i++)
            require(depth.get(i) == 1, "sprite depth would obscure menu foreground");
        return colors;
    }

    private static void verifyState(GlowSquidBackground background) {
        int texture = GL11.glGenTextures();
        try (UiShader previous = new UiShader(UiShader.SHAPE)) {
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE1); GlStateManager.bindTexture(texture);
            GlStateManager.enableBlend(); GlStateManager.disableDepth(); GlStateManager.depthMask(false);
            GlStateManager.color(.2f, .4f, .6f, .8f);
            GL11.glViewport(5, 6, 900, 600); GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(9, 10, 800, 500); GL11.glMatrixMode(GL11.GL_TEXTURE);
            GL13.glClientActiveTexture(GL13.GL_TEXTURE3); GL20.glUseProgram(previous.id);
            require(background.render(WIDTH, HEIGHT, 4), "state test fell back");
            require(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE) == GL13.GL_TEXTURE1, "active texture");
            require(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == texture, "texture binding");
            require(GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE) == GL13.GL_TEXTURE3, "client texture");
            require(GL11.glGetInteger(GL11.GL_MATRIX_MODE) == GL11.GL_TEXTURE, "matrix mode");
            require(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == previous.id, "shader program");
            require(GL11.glIsEnabled(GL11.GL_BLEND) && !GL11.glIsEnabled(GL11.GL_DEPTH_TEST), "blend/depth");
            require(!GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK), "depth mask");
            IntBuffer values = BufferUtils.createIntBuffer(16);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, values);
            require(values.get(0) == 5 && values.get(1) == 6 && values.get(2) == 900 && values.get(3) == 600, "viewport");
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, values);
            require(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST) && values.get(0) == 9 && values.get(1) == 10
                    && values.get(2) == 800 && values.get(3) == 500, "scissor");
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE1); GlStateManager.bindTexture(texture);
            GlStateManager.enableBlend(); GlStateManager.disableDepth(); GlStateManager.depthMask(false);
            require(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == texture, "Minecraft texture cache");
            checkError();
        } finally {
            GL20.glUseProgram(0); GlStateManager.bindTexture(0); GL11.glDeleteTextures(texture);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0); GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
            GL11.glDisable(GL11.GL_SCISSOR_TEST); GL11.glMatrixMode(GL11.GL_MODELVIEW);
        }
    }

    private static void verifyRelease(GlowSquidBackground background) throws Exception {
        var shaderField = GlowSquidBackground.class.getDeclaredField("shader"); shaderField.setAccessible(true);
        var textureField = GlowSquidBackground.class.getDeclaredField("texture"); textureField.setAccessible(true);
        int program = ((UiShader)shaderField.get(background)).id, texture = textureField.getInt(background);
        background.close(); background.close();
        require(!GL20.glIsProgram(program) && !GL11.glIsTexture(texture), "GPU resources leaked after close");
        checkError();
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError("Glow Squid probe: " + message);
    }
    private static void checkError() {
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) throw new AssertionError("GL error 0x" + Integer.toHexString(error));
    }
}
