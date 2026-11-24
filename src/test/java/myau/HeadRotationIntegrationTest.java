package myau;

import static org.junit.Assert.*;

import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.UpdateEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelRenderer;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/** Real walking completion and render-pose boundary, without a graphics context. */
public class HeadRotationIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;

    @BeforeClass
    public static void createMinecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Before
    public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        mc = Minecraft.getMinecraft();
        mc.thePlayer.prevRotationYawHead = 12;
        mc.thePlayer.rotationYawHead = 18;
        mc.thePlayer.prevRotationPitch = 6;
        mc.thePlayer.rotationPitch = 7;
        mc.thePlayer.prevRenderYawOffset = 20;
        mc.thePlayer.renderYawOffset = 25;
    }

    @After
    public void cleanup() {
        fixture.cleanup();
    }

    private void walk(Object owner, float yaw, float pitch) {
        Object listener = new Object() {
            // Inject the fixture pose after the module's own PRE handler.
            @EventTarget(myau.event.types.Priority.LOWEST)
            public void update(UpdateEvent event) {
                if (event.getType() == EventType.PRE) event.requestRotation(owner, yaw, pitch, 1);
            }
        };
        EventManager.register(listener);
        try {
            mc.thePlayer.onUpdateWalkingPlayer();
        } finally {
            EventManager.unregister(listener);
        }
        assertFalse("Rendering must not extend the movement lease", Myau.rotationState().active());
    }

    @Test
    public void defaultShowsOnlyHeadAndRestoresCameraAndBodyAfterDrawing() {
        assertTrue(Myau.settings().rotations.getValue());
        assertEquals("Rotations", Myau.settings().rotations.getDisplayName());
        assertNull(Myau.beginHeadRender(null, 1));
        walk(this, 90, 35);
        try (var pose = Myau.beginHeadRender(mc.thePlayer, 1)) {
            assertNotNull(pose);
            ModelBiped model = model(false, false);
            assertHead(model, 65, 35);
            assertNormalPose();
        }
        assertNormalPose();
        assertHead(model(false, false), -7, 7);
        assertNull("Remote player models use vanilla angles",
                Myau.beginHeadRender(mc.theWorld.getEntityByID(73), 1));
    }

    @Test
    public void hiddenModeStillCapturesCurrentModuleRotationWithoutChangingGameplay() {
        Myau.settings().rotations.setValue(false);
        walk(this, -90, -25);
        assertNull(Myau.beginHeadRender(mc.thePlayer, 1));
        assertNormalPose();
        Myau.settings().rotations.setValue(true);
        try (var pose = Myau.beginHeadRender(mc.thePlayer, 1)) {
            assertNotNull(pose);
            assertHead(model(false, false), -115, -25);
            assertNormalPose();
        }
        assertNormalPose();
    }

    @Test
    public void drawFailureRestoresPoseEvenWhenSettingAndOwnershipChange() {
        walk(this, 90, 35);
        try (var pose = Myau.beginHeadRender(mc.thePlayer, 1)) {
            assertNotNull(pose);
            Myau.settings().rotations.setValue(false);
            Myau.releaseOwner(this);
            throw new IllegalStateException("draw fixture failure");
        } catch (IllegalStateException expected) {
            assertEquals("draw fixture failure", expected.getMessage());
        }
        assertNormalPose();
        Myau.settings().rotations.setValue(true);
        assertNull(Myau.beginHeadRender(mc.thePlayer, 1));
    }

    @Test
    public void successiveTicksRetainInterpolationThenClearOnUnrotatedUpdateAndSessionReset() {
        walk(this, 179, 35);
        walk(this, -179, -25);
        try (var pose = Myau.beginHeadRender(mc.thePlayer, 0.5F)) {
            assertNotNull(pose);
            ModelBiped model = new ModelBiped();
            model.setRotationAngles(1, 0.5F, 10, -7.5F, 6.5F, 0.0625F, mc.thePlayer);
            assertHead(model, 157.5F, 5);
            assertNormalPose();
        }
        mc.thePlayer.onUpdateWalkingPlayer();
        assertNull(Myau.beginHeadRender(mc.thePlayer, 1));
        walk(this, 90, 35);
        Myau.resetSession();
        assertNull(Myau.beginHeadRender(mc.thePlayer, 1));
    }

    @Test
    public void scaffoldDisableKeepsHeadPoseUntilReturnRotationTakesOver() {
        var scaffold = Myau.modules().getModule(myau.module.modules.player.Scaffold.class);
        scaffold.rotationMode.setValue(2);
        scaffold.setEnabled(true);
        walk(scaffold, 90, 35);

        scaffold.setEnabled(false);
        try (var pose = Myau.beginHeadRender(mc.thePlayer, 1)) {
            assertNotNull("Disabling must not drop the pose before the next walking update", pose);
            assertEquals(90, pose.yaw(), 0);
            assertEquals(35, pose.pitch(), 0);
        }
        assertFalse(Myau.rotationState().active());

        mc.thePlayer.onUpdateWalkingPlayer();
        try (var pose = Myau.beginHeadRender(mc.thePlayer, 0.5F)) {
            assertNotNull(pose);
            assertEquals(78.75F, pose.yaw(), 0);
            assertEquals(31.5F, pose.pitch(), 0);
        }

        for (int i = 0; i < 3; i++) mc.thePlayer.onUpdateWalkingPlayer();
        try (var pose = Myau.beginHeadRender(mc.thePlayer, 1)) {
            assertNotNull(pose);
            assertEquals(0, pose.yaw(), 0);
            assertEquals(7, pose.pitch(), 0);
        }
        mc.thePlayer.onUpdateWalkingPlayer();
        assertNull(Myau.beginHeadRender(mc.thePlayer, 1));
        assertNormalPose();
    }

    @Test
    public void replacementPlayerWorldDeathAndRidingCannotUseOldHeadPose() {
        walk(this, 90, 35);
        EntityPlayerSP original = mc.thePlayer;
        var replacement = new EntityPlayerSP(mc, mc.theWorld, original.sendQueue,
                new net.minecraft.stats.StatFileWriter());
        mc.thePlayer = replacement;
        assertNull(Myau.beginHeadRender(replacement, 1));
        mc.thePlayer = original;
        var world = mc.theWorld;
        mc.theWorld = null;
        assertNull(Myau.beginHeadRender(original, 1));
        mc.theWorld = world;
        original.isDead = true;
        assertNull(Myau.beginHeadRender(original, 1));
        original.isDead = false;
        original.mountEntity(new net.minecraft.entity.item.EntityBoat(world));
        assertNull(Myau.beginHeadRender(original, 1));
    }

    @Test
    public void swingAndBowKeepAllNonHeadPartsIdenticalToVanilla() {
        walk(this, 90, 35);
        for (boolean bow : new boolean[] {false, true}) {
            ModelBiped vanilla = model(true, bow);
            try (var scope = Myau.beginHeadRender(mc.thePlayer, 1)) {
                assertNotNull(scope);
                ModelBiped visible = model(true, bow);
                assertArrayEquals(nonHeadPose(vanilla), nonHeadPose(visible), 0);
                assertHead(visible, 65, 35);
                assertNormalPose();
                ModelBiped remote = new ModelBiped();
                remote.setRotationAngles(1, 0.5F, 10, -7, 7, 0.0625F,
                        mc.theWorld.getEntityByID(73));
                assertHead(remote, -7, 7);
            }
        }
    }

    @Test
    public void failedWalkingClearsPreviousPresentation() {
        walk(this, 90, 35);
        EventManager.register(new Object() {
            @EventTarget
            public void fail(myau.events.PlayerUpdateEvent event) {
                throw new AssertionError("walking fixture failure");
            }
        });
        try {
            mc.thePlayer.onUpdateWalkingPlayer();
            fail("Expected walking failure");
        } catch (AssertionError expected) {
            assertEquals("walking fixture failure", expected.getMessage());
        }
        assertNull(Myau.beginHeadRender(mc.thePlayer, 1));
        assertNormalPose();
    }

    private ModelBiped model(boolean swing, boolean bow) {
        ModelBiped model = new ModelBiped();
        model.swingProgress = swing ? 0.5F : 0;
        model.aimedBow = bow;
        model.setRotationAngles(1, 0.5F, 10, -7, 7, 0.0625F, mc.thePlayer);
        return model;
    }

    private static void assertHead(ModelBiped model, float yaw, float pitch) {
        assertEquals(yaw * (float) Math.PI / 180, model.bipedHead.rotateAngleY, 1.0e-6);
        assertEquals(pitch * (float) Math.PI / 180, model.bipedHead.rotateAngleX, 1.0e-6);
        assertEquals(model.bipedHead.rotateAngleY, model.bipedHeadwear.rotateAngleY, 0);
        assertEquals(model.bipedHead.rotateAngleX, model.bipedHeadwear.rotateAngleX, 0);
    }

    private static float[] nonHeadPose(ModelBiped model) {
        ModelRenderer[] parts = {model.bipedBody, model.bipedRightArm, model.bipedLeftArm,
                model.bipedRightLeg, model.bipedLeftLeg};
        float[] pose = new float[parts.length * 6];
        int index = 0;
        for (ModelRenderer part : parts) {
            pose[index++] = part.rotateAngleX;
            pose[index++] = part.rotateAngleY;
            pose[index++] = part.rotateAngleZ;
            pose[index++] = part.rotationPointX;
            pose[index++] = part.rotationPointY;
            pose[index++] = part.rotationPointZ;
        }
        return pose;
    }

    private void assertNormalPose() {
        assertEquals(12, mc.thePlayer.prevRotationYawHead, 0);
        assertEquals(18, mc.thePlayer.rotationYawHead, 0);
        assertEquals(6, mc.thePlayer.prevRotationPitch, 0);
        assertEquals(7, mc.thePlayer.rotationPitch, 0);
        assertEquals(0, mc.thePlayer.rotationYaw, 0);
        assertEquals(20, mc.thePlayer.prevRenderYawOffset, 0);
        assertEquals(25, mc.thePlayer.renderYawOffset, 0);
    }
}
