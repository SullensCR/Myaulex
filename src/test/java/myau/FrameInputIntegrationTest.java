package myau;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.events.FrameEvent;
import net.minecraft.client.Minecraft;
import org.junit.*;

public class FrameInputIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private final List<FrameEvent> frames = new ArrayList<>();

    @BeforeClass public static void createMinecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Before public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        EventManager.register(new Object() {
            @EventTarget public void frame(FrameEvent event) { frames.add(event); }
        });
    }

    @After public void cleanup() { fixture.cleanup(); }

    private void elapsed(long nanos) throws Exception {
        var field = Myau.class.getDeclaredField("lastFrameNanos");
        field.setAccessible(true);
        field.setLong(null, System.nanoTime() - nanos);
    }

    @Test public void manualDeltasAccumulateAcrossSkippedFramesAndClearAfterDispatch() throws Exception {
        Myau.mouseMotion(1, 2);
        elapsed(-1_000_000_000L);
        Myau.frame(0.5F);
        assertTrue(frames.isEmpty());
        Myau.mouseMotion(2, -1);
        elapsed(50_000_000);
        Myau.frame(0.5F);
        assertEquals(1, frames.size());
        assertEquals(3, frames.get(0).manualYaw(), 0);
        assertEquals(1, frames.get(0).manualPitch(), 0);
        elapsed(50_000_000);
        Myau.frame(1);
        assertEquals(0, frames.get(1).manualYaw(), 0);
        assertEquals(0, frames.get(1).manualPitch(), 0);
    }

    @Test public void actualElapsedReachesConsumerForStallProtection() throws Exception {
        elapsed(1_000_000_000);
        Myau.frame(1);
        assertEquals(1, frames.size());
        assertTrue(frames.get(0).elapsedSeconds() >= 1);
    }

    @Test public void immediateCameraStepHonorsPriorityAndDoesNotApplyAgainAtNextTick() {
        var player = Minecraft.getMinecraft().thePlayer;
        assertTrue(Myau.rotations().applyCameraRotation(this, 90, 30, 0));
        Myau.rotations().frame(0.5F);
        assertEquals(90, player.rotationYaw, 0);
        assertEquals(30, player.rotationPitch, 0);
        Myau.tick(true);
        assertEquals(90, player.rotationYaw, 0);
        Object other = new Object();
        assertTrue(Myau.rotations().requestRotation(other, 120, 40, 1, true));
        assertFalse(Myau.rotations().applyCameraRotation(this, 180, 50, 0));
        assertEquals(90, player.rotationYaw, 0);
    }
}
