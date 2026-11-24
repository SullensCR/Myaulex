package myau.render.model.preview;

import static org.junit.Assert.*;
import net.minecraft.init.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;

public class ModelPreviewArgsTest {
    @BeforeClass public static void register() {
        Bootstrap.register();
    }

    @Test public void rigDebugOptionsAreExplicitAndValidated() {
        var a=ModelPreviewArgs.parse(new String[]{"--stance","--hinge","elbow.R","--hinge-degrees","35","--rig-axes"});
        assertTrue(a.stance); assertTrue(a.rigAxes); assertEquals("elbow.R",a.hinge); assertEquals(35,a.hingeDegrees,0);
        assertThrows(IllegalArgumentException.class,()->ModelPreviewArgs.parse(new String[]{"--hinge","unknown"}));
        assertThrows(IllegalArgumentException.class,()->ModelPreviewArgs.parse(new String[]{"--hinge-degrees","10"}));
        assertThrows(IllegalArgumentException.class,()->ModelPreviewArgs.parse(new String[]{"--hinge","knee.L","--hinge-degrees","NaN"}));
    }

    @Test public void defaultsAreInteractiveWithSword() {
        ModelPreviewArgs parsed = ModelPreviewArgs.parse(new String[0]);
        assertFalse(parsed.isCapture());
        assertFalse(parsed.help);
        assertEquals("diamond_sword", parsed.item);
        assertEquals(0f, parsed.yaw, 0);
        assertEquals(10f, parsed.pitch, 0);
        assertEquals(1f, parsed.zoom, 0);
    }

    @Test public void captureAndSequenceModesAreDistinct() {
        ModelPreviewArgs capture = ModelPreviewArgs.parse(new String[]{"--capture", "out.png", "--item", "stone", "--yaw", "55"});
        assertTrue(capture.isCapture());
        assertEquals("out.png", capture.captureFile.toString());
        assertEquals("stone", capture.item);
        assertEquals(55f, capture.yaw, 0);
        ModelPreviewArgs sequence = ModelPreviewArgs.parse(new String[]{"--sequence", "seq", "--frames", "12"});
        assertTrue(sequence.isCapture());
        assertEquals("seq", sequence.sequenceDir.toString());
        assertEquals(12, sequence.frames);
    }

    @Test public void animationModesAreDistinctFromOrbit() {
        ModelPreviewArgs timed = ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "anim", "--animation-frames", "4", "--animation-duration", "2",
                "--animation-track", "diagnostic"});
        assertTrue(timed.isCapture());
        assertEquals("anim", timed.animationSequenceDir.toString());
        assertEquals(4, timed.animationFrames);
        assertEquals(2f, timed.animationDuration, 0);
        assertEquals("diagnostic", timed.animationTrack);
        assertNull(timed.sequenceDir);
        ModelPreviewArgs single = ModelPreviewArgs.parse(new String[]{
                "--capture", "out.png", "--animation-time", "0.5"});
        assertEquals(0.5f, single.animationTime, 0);
        ModelPreviewArgs orbit = ModelPreviewArgs.parse(new String[]{"--sequence", "orbit", "--frames", "12"});
        assertNull(orbit.animationSequenceDir);
        ModelPreviewArgs staticLook = ModelPreviewArgs.parse(new String[]{
                "--capture", "out.png", "--look-yaw", "45", "--look-pitch", "-20"});
        assertEquals(45f, staticLook.lookYaw, 0);
        assertEquals(-20f, staticLook.lookPitch, 0);
        assertFalse(staticLook.animationTimeSet);
    }

    @Test public void invalidArgumentsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--unknown"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--capture"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--capture", "x.txt"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--capture", "x.png", "--sequence", "s"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--item", "nonsense"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--pitch", "90"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--zoom", "99"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--frames", "0"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--sequence", ""}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{"--yaw", "NaN"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--capture", "x.png", "--sequence", "s", "--animation-sequence", "a"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "a", "--animation-frames", "0"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "a", "--animation-duration", "NaN"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "a", "--animation-track", "unknown"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "a", "--animation-time", "1"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--capture", "x.png", "--look-yaw", "NaN"}));
    }

    @Test public void smallCapturesUseProportionalVisibilityChecks() {
        var image = new java.awt.image.BufferedImage(160, 120, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        assertThrows(IllegalStateException.class, () -> ModelPreview.requireVisible(image, "blank"));
        for (int y=40;y<80;y++) for (int x=65;x<95;x++) image.setRGB(x,y,0xffffffff);
        ModelPreview.requireVisible(image,"small model");
    }

    @Test public void itemCatalogueCreatesRealStacks() {
        for (String id : ModelPreviewItems.ids()) {
            var stack = ModelPreviewItems.create(id);
            if ("empty".equals(id)) assertNull(stack);
            else assertNotNull(id, stack);
        }
        assertEquals("diamond_sword", ModelPreviewItems.idAt(ModelPreviewItems.indexOf("diamond_sword") + 1) == null ? null : ModelPreviewItems.idAt(1));
        assertTrue(ModelPreviewItems.contains("bow"));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewItems.create("nonsense"));
    }

    @Test public void actionTracksAndMoveFactorParse() {
        ModelPreviewArgs swing = ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "anim", "--animation-track", "swing", "--item", "diamond_sword", "--move-factor", "1"});
        assertEquals("swing", swing.animationTrack);
        assertEquals(1f, swing.moveFactor, 0);
        ModelPreviewArgs bow = ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "anim", "--animation-track", "bow", "--item", "bow"});
        assertEquals("bow", bow.animationTrack);
        assertEquals(0f, bow.moveFactor, 0);
        for (String track : new String[] {"break", "place", "throw", "bowrelease", "block", "eat", "drink"}) {
            ModelPreviewArgs parsed = ModelPreviewArgs.parse(new String[]{
                    "--animation-sequence", "anim", "--animation-track", track});
            assertEquals(track, parsed.animationTrack);
        }
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "a", "--move-factor", "1.5"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "a", "--move-factor", "NaN"}));
        assertThrows(IllegalArgumentException.class, () -> ModelPreviewArgs.parse(new String[]{
                "--animation-sequence", "a", "--animation-track", "dance"}));
    }

    @Test public void throwableAndPotionCatalogueEntriesAreNativeItems() {
        for (String id : new String[] {"snowball", "egg", "ender_pearl", "potion"}) {
            assertTrue(ModelPreviewItems.contains(id));
            assertNotNull(id, ModelPreviewItems.create(id));
        }
        // Throwables are use-action NONE: vanilla sends no item-use state
        // for them, which is why Milestone C needs the cosmetic throw
        // transient rather than an EnumAction branch.
        assertEquals(net.minecraft.item.EnumAction.NONE, ModelPreviewItems.create("snowball").getItemUseAction());
        assertEquals(net.minecraft.item.EnumAction.NONE, ModelPreviewItems.create("egg").getItemUseAction());
        assertEquals(net.minecraft.item.EnumAction.NONE, ModelPreviewItems.create("ender_pearl").getItemUseAction());
        assertEquals(net.minecraft.item.EnumAction.EAT, ModelPreviewItems.create("apple").getItemUseAction());
        assertEquals(net.minecraft.item.EnumAction.DRINK, ModelPreviewItems.create("potion").getItemUseAction());
        assertEquals(net.minecraft.item.EnumAction.BOW, ModelPreviewItems.create("bow").getItemUseAction());
        assertEquals(net.minecraft.item.EnumAction.NONE, ModelPreviewItems.create("diamond_pickaxe").getItemUseAction());
    }
}
