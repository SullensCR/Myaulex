package myau.render.model;

import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import static org.junit.Assert.*;

public class ClipSelectorTest {
    private static final Path ASSET=Paths.get("Assets/custom-models/glaceon-prepared");
    private static final Path ASSETS=Paths.get("Assets");

    private AnimationRigProfile profile() throws Exception {
        JsonObject d=new JsonParser().parse(Files.readString(ASSET.resolve("animation-profile.json"))).getAsJsonObject();
        JsonArray nodes=new JsonParser().parse(Files.readString(ASSET.resolve("scene.gltf"))).getAsJsonObject().getAsJsonArray("nodes");
        return AnimationRigProfile.load(ASSET.resolve("animation-profile.json"), nodes);
    }

    private AnimationClipLibrary fullLibrary() throws Exception {
        return AnimationClipLibrary.load(ASSETS, profile());
    }

    // Direction maths: yaw 0 is +Z/south, f = -dx*sin(yaw) + dz*cos(yaw),
    // r = -dx*cos(yaw) - dz*sin(yaw); |r|>|f| strafe, else forward/backward.
    @Test public void cardinalDirectionsAtYawZero() {
        assertEquals(ClipSelector.Direction.FORWARD, ClipSelector.direction(0, 1, 0));
        assertEquals(ClipSelector.Direction.BACKWARD, ClipSelector.direction(0, -1, 0));
        assertEquals(ClipSelector.Direction.LEFT, ClipSelector.direction(1, 0, 0));
        assertEquals(ClipSelector.Direction.RIGHT, ClipSelector.direction(-1, 0, 0));
    }

    @Test public void facingReversedFlipsForwardBackward() {
        assertEquals(ClipSelector.Direction.BACKWARD, ClipSelector.direction(0, 1, 180));
        assertEquals(ClipSelector.Direction.FORWARD, ClipSelector.direction(0, -1, 180));
    }

    @Test public void rightComponentDominatesOverForward() {
        assertEquals(ClipSelector.Direction.LEFT, ClipSelector.direction(2, 1, 0));
        assertEquals(ClipSelector.Direction.FORWARD, ClipSelector.direction(1, 2, 0));
    }

    @Test public void rotatedFacingFollowsTheFormula() {
        // yaw 90: f = -dx, r = -dz
        assertEquals(ClipSelector.Direction.LEFT, ClipSelector.direction(0, 1, 90));
        assertEquals(ClipSelector.Direction.BACKWARD, ClipSelector.direction(1, 0, 90));
    }

    // Selection rules, first match wins; missing clips fall through; null = neutral.
    @Test public void ridingOrFluidIsAlwaysNeutral() throws Exception {
        var lib=fullLibrary();
        assertNull(ClipSelector.select(lib, true, true, true, true, true, false, ClipSelector.Direction.FORWARD));
        assertNull(ClipSelector.select(lib, true, true, true, true, false, true, ClipSelector.Direction.FORWARD));
        assertNull(ClipSelector.select(lib, false, false, false, false, true, false, ClipSelector.Direction.FORWARD));
        assertNull(ClipSelector.select(null, false, false, false, false, false, false, ClipSelector.Direction.FORWARD));
    }

    @Test public void airborneSelectsJump() throws Exception {
        var lib=fullLibrary();
        assertEquals("jump", ClipSelector.select(lib, false, false, false, true, false, false, ClipSelector.Direction.FORWARD));
        assertEquals("jump", ClipSelector.select(lib, true, true, false, true, false, false, ClipSelector.Direction.FORWARD));
    }

    @Test public void sneakingSelectsCrouch() throws Exception {
        var lib=fullLibrary();
        assertEquals("crouch-walk", ClipSelector.select(lib, true, false, true, false, false, false, ClipSelector.Direction.FORWARD));
        assertEquals("crouch-idle", ClipSelector.select(lib, false, false, true, false, false, false, ClipSelector.Direction.FORWARD));
    }

    @Test public void sprintingSelectsRun() throws Exception {
        var lib=fullLibrary();
        assertEquals("run", ClipSelector.select(lib, true, true, false, false, false, false, ClipSelector.Direction.FORWARD));
    }

    @Test public void movingSelectsTheDirectionalClip() throws Exception {
        var lib=fullLibrary();
        assertEquals("walk", ClipSelector.select(lib, true, false, false, false, false, false, ClipSelector.Direction.FORWARD));
        assertEquals("strafe-left", ClipSelector.select(lib, true, false, false, false, false, false, ClipSelector.Direction.LEFT));
        assertEquals("strafe-right", ClipSelector.select(lib, true, false, false, false, false, false, ClipSelector.Direction.RIGHT));
        assertEquals("backpedal", ClipSelector.select(lib, true, false, false, false, false, false, ClipSelector.Direction.BACKWARD));
    }

    @Test public void stationarySelectsIdle() throws Exception {
        var lib=fullLibrary();
        assertEquals("idle", ClipSelector.select(lib, false, false, false, false, false, false, ClipSelector.Direction.FORWARD));
    }

    @Test public void missingClipFallsThroughToNextRule() throws Exception {
        JsonObject d=new JsonParser().parse(Files.readString(ASSET.resolve("animation-profile.json"))).getAsJsonObject();
        JsonArray nodes=new JsonParser().parse(Files.readString(ASSET.resolve("scene.gltf"))).getAsJsonObject().getAsJsonArray("nodes");
        JsonObject subset=new JsonObject();
        subset.add("idle", d.getAsJsonObject("clips").get("idle"));
        subset.add("walk", d.getAsJsonObject("clips").get("walk"));
        d.add("clips", subset);
        Path temp=Files.createTempFile("profile-subset-",".json");
        try {
            Files.write(temp,d.toString().getBytes(StandardCharsets.UTF_8));
            AnimationClipLibrary lib=AnimationClipLibrary.load(ASSETS, AnimationRigProfile.load(temp,nodes));
            // airborne with no jump clip falls through; stationary -> idle
            assertEquals("idle", ClipSelector.select(lib, false, false, false, true, false, false, ClipSelector.Direction.FORWARD));
            // moving forward -> walk
            assertEquals("walk", ClipSelector.select(lib, true, false, false, false, false, false, ClipSelector.Direction.FORWARD));
            // moving backward but backpedal missing -> falls through to idle
            assertEquals("idle", ClipSelector.select(lib, true, false, false, false, false, false, ClipSelector.Direction.BACKWARD));
            assertEquals("idle", ClipSelector.select(lib, false, false, false, false, false, false, ClipSelector.Direction.FORWARD));
        } finally { Files.deleteIfExists(temp); }
    }

    @Test public void ruleOrderPreferrsAirborneOverSneakAndSneakOverSprint() throws Exception {
        var lib=fullLibrary();
        // airborne + sneaking -> jump (airborne first)
        assertEquals("jump", ClipSelector.select(lib, true, false, true, true, false, false, ClipSelector.Direction.FORWARD));
        // sneaking + sprinting + moving -> crouch-walk (sneak before sprint)
        assertEquals("crouch-walk", ClipSelector.select(lib, true, true, true, false, false, false, ClipSelector.Direction.FORWARD));
    }
}
