package myau.render.model;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the baked animation clips referenced by the rig profile. Every clip shares
 * the profile's ordered role layout, so one {@link WalkClip.Pose} buffer works for
 * every clip and cross-fades between them are well defined.
 */
public final class AnimationClipLibrary {
    public static final class Clip {
        public final String name;
        public final WalkClip clip;
        public final boolean distanceDriven;   // drive == "distance"
        public final boolean loop;
        public final String category;

        Clip(String name, WalkClip clip, boolean distanceDriven, boolean loop, String category) {
            this.name = name;
            this.clip = clip;
            this.distanceDriven = distanceDriven;
            this.loop = loop;
            this.category = category;
        }
    }

    private static final Logger log = LogManager.getLogger();

    private final Map<String, Clip> clips = new LinkedHashMap<>();
    private List<String> names = List.of();
    private int roleCount;

    private AnimationClipLibrary() {
    }

    /**
     * Load every clip named in the profile, in declaration order. One bad clip is
     * logged and skipped; it never fails the other clips. A profile without a
     * {@code walk} entry falls back to its legacy {@code walkClip} file.
     */
    public static AnimationClipLibrary load(Path assetsRoot, AnimationRigProfile profile) throws IOException {
        Path assets = assetsRoot.toRealPath();
        AnimationClipLibrary library = new AnimationClipLibrary();
        List<String> roleNames = profile.roleNames();
        for (String name : profile.clipNames()) {
            AnimationRigProfile.ClipSpec spec = profile.clips().get(name);
            Path file;
            try {
                file = assets.resolve(spec.file).toRealPath();
            } catch (IOException failure) {
                log.warn("Skipping animation clip {}: {}", name, failure.getMessage());
                continue;
            }
            try {
                require(file.startsWith(assets), "Clip escapes Assets: " + name);
                WalkClip clip = WalkClip.load(file);
                if (!rolesMatch(clip, roleNames)) {
                    log.warn("Skipping animation clip {}: roles do not match the rig profile", name);
                    continue;
                }
                library.clips.put(name, new Clip(name, clip, "distance".equals(spec.drive), spec.loop, spec.category));
            } catch (IOException | RuntimeException failure) {
                log.warn("Skipping animation clip {}: {}", name, failure.getMessage(), failure);
            }
        }
        // A profile without a clips map falls back to its legacy walk clip.
        if (profile.clipNames().isEmpty() && profile.walkClip != null) {
            try {
                Path walkFile = assets.resolve(profile.walkClip).toRealPath();
                require(walkFile.startsWith(assets), "Clip escapes Assets: walk");
                WalkClip clip = WalkClip.load(walkFile);
                if (rolesMatch(clip, roleNames)) {
                    library.clips.put("walk", new Clip("walk", clip, true, true, "locomotion"));
                } else {
                    log.warn("Skipping animation clip walk: roles do not match the rig profile");
                }
            } catch (IOException | RuntimeException failure) {
                log.warn("Skipping animation clip walk: {}", failure.getMessage(), failure);
            }
        }
        library.names = List.copyOf(library.clips.keySet());
        library.roleCount = roleNames.size();
        return library;
    }

    private static boolean rolesMatch(WalkClip clip, List<String> roleNames) {
        if (clip.roles.length != roleNames.size()) return false;
        for (int i = 0; i < clip.roles.length; i++) {
            if (!clip.roles[i].equals(roleNames.get(i))) return false;
        }
        return true;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    /** The clip with the given name, or null when absent. */
    public Clip get(String name) {
        return clips.get(name);
    }

    /** Clip names in declaration order. */
    public List<String> names() {
        return names;
    }

    public boolean isEmpty() {
        return clips.isEmpty();
    }

    /** A reusable scratch pose sized for these clips' shared role layout. */
    public WalkClip.Pose newPose() {
        return new WalkClip.Pose(roleCount);
    }
}
