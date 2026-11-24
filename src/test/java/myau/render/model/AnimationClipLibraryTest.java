package myau.render.model;

import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.*;
import static org.junit.Assert.*;

public class AnimationClipLibraryTest {
    private static final Path ASSET=Paths.get("Assets/custom-models/glaceon-prepared");
    private static final Path ASSETS=Paths.get("Assets");

    private AnimationRigProfile profile() throws Exception {
        JsonObject d=new JsonParser().parse(Files.readString(ASSET.resolve("animation-profile.json"))).getAsJsonObject();
        JsonArray nodes=new JsonParser().parse(Files.readString(ASSET.resolve("scene.gltf"))).getAsJsonObject().getAsJsonArray("nodes");
        return AnimationRigProfile.load(ASSET.resolve("animation-profile.json"), nodes);
    }

    @Test public void realAssetsLoadAllElevenClips() throws Exception {
        AnimationClipLibrary lib=AnimationClipLibrary.load(ASSETS, profile());
        assertFalse(lib.isEmpty());
        assertEquals(11, lib.names().size());
        assertNotNull(lib.get("idle"));
        assertNotNull(lib.get("crouch-idle"));
        assertNotNull(lib.get("walk"));
        assertNotNull(lib.get("run"));
        assertNotNull(lib.get("strafe-left"));
        assertNotNull(lib.get("strafe-right"));
        assertNotNull(lib.get("backpedal"));
        assertNotNull(lib.get("crouch-walk"));
        assertNotNull(lib.get("jump"));
        assertNotNull(lib.get("run-jump"));
        assertNotNull(lib.get("slash"));
    }

    @Test public void namesAreInDeclarationOrder() throws Exception {
        AnimationClipLibrary lib=AnimationClipLibrary.load(ASSETS, profile());
        List<String> names=lib.names();
        assertEquals(new java.util.ArrayList<>(names), names); // copy is stable
        assertEquals("idle", names.get(0));
        assertEquals("slash", names.get(names.size()-1));
    }

    @Test public void everyClipSharesTheProfileRoleOrder() throws Exception {
        AnimationClipLibrary lib=AnimationClipLibrary.load(ASSETS, profile());
        List<String> roles=profile().roleNames();
        assertEquals(39, roles.size());
        for(String name:lib.names()) {
            WalkClip clip=lib.get(name).clip;
            assertEquals(name+" role count", roles.size(), clip.roles.length);
            for(int i=0;i<roles.size();i++)
                assertEquals(name+" role "+i, roles.get(i), clip.roles[i]);
        }
    }

    @Test public void driveLoopAndCategoryAreExposed() throws Exception {
        AnimationClipLibrary lib=AnimationClipLibrary.load(ASSETS, profile());
        var walk=lib.get("walk");assertNotNull(walk);
        assertTrue(walk.distanceDriven);assertTrue(walk.loop);assertEquals("locomotion",walk.category);
        var idle=lib.get("idle");assertNotNull(idle);
        assertFalse(idle.distanceDriven);assertTrue(idle.loop);assertEquals("idle",idle.category);
        var jump=lib.get("jump");assertNotNull(jump);
        assertFalse(jump.distanceDriven);assertFalse(jump.loop);assertEquals("airborne",jump.category);
        var slash=lib.get("slash");assertNotNull(slash);
        assertFalse(slash.distanceDriven);assertFalse(slash.loop);assertEquals("action",slash.category);
    }

    @Test public void getReturnsNullForUnknownClip() throws Exception {
        AnimationClipLibrary lib=AnimationClipLibrary.load(ASSETS, profile());
        assertNull(lib.get("no-such-clip"));
        assertNull(lib.get(""));
    }

    @Test public void clipOutsideAssetsIsRejectedButOthersStillLoad() throws Exception {
        JsonObject d=new JsonParser().parse(Files.readString(ASSET.resolve("animation-profile.json"))).getAsJsonObject();
        JsonArray nodes=new JsonParser().parse(Files.readString(ASSET.resolve("scene.gltf"))).getAsJsonObject().getAsJsonArray("nodes");
        d.getAsJsonObject("clips").getAsJsonObject("walk").addProperty("file","../outside/glaceon-walk.json");
        Path temp=Files.createTempFile("profile-escape-",".json");
        try {
            Files.write(temp,d.toString().getBytes(StandardCharsets.UTF_8));
            AnimationClipLibrary lib=AnimationClipLibrary.load(ASSETS, AnimationRigProfile.load(temp,nodes));
            assertNull(lib.get("walk")); // escapes Assets
            assertNotNull(lib.get("idle")); // the rest still load
            assertNotNull(lib.get("run"));
            assertFalse(lib.isEmpty());
        } finally { Files.deleteIfExists(temp); }
    }
}
