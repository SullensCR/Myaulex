package myau.render.character.preview;

import org.junit.Test;
import static org.junit.Assert.*;

public class PreviewArgsTest {
    @Test public void parsesDeterministicCaptureOptions() {
        PreviewArgs args = PreviewArgs.parse(new String[]{"--animation-sequence", "out", "--clip", "walk",
                "--action", "sword", "--animation-time", "0.5", "--animation-duration", "2",
                "--animation-frames", "16", "--look-yaw", "30", "--item", "diamond_sword"});
        assertEquals("out", args.animationSequence.toString());
        assertEquals("walk", args.clip);
        assertEquals("sword", args.action);
        assertEquals(.5f, args.time, 0);
        assertEquals(16, args.animationFrames);
        assertEquals(30, args.lookYaw, 0);
        assertEquals("out.png", PreviewArgs.parse(new String[]{"--capture=out.png", "--zoom=1.5"}).capture.toString());
    }

    @Test public void rejectsConflictingAndInvalidCaptureArguments() {
        assertThrows(IllegalArgumentException.class, () -> PreviewArgs.parse(new String[]{"--capture", "x.png", "--sequence", "out"}));
        assertThrows(IllegalArgumentException.class, () -> PreviewArgs.parse(new String[]{"--capture", "x.jpg"}));
        assertThrows(IllegalArgumentException.class, () -> PreviewArgs.parse(new String[]{"--animation-time", "NaN"}));
        assertThrows(IllegalArgumentException.class, () -> PreviewArgs.parse(new String[]{"--zoom", "0"}));
        assertThrows(IllegalArgumentException.class, () -> PreviewArgs.parse(new String[]{"--animation-frames", "121"}));
        assertThrows(IllegalArgumentException.class, () -> PreviewArgs.parse(new String[]{"--item", "diamond_axe"}));
    }

    @Test public void helpDoesNotOpenTheGraphicsRuntime() {
        assertTrue(PreviewArgs.parse(new String[]{"--help"}).help);
    }
}
