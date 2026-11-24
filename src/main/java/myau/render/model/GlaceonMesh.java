package myau.render.model;

import com.google.gson.*;
import myau.platform.math.Matrix4f;
import myau.platform.math.Vector3f;
import myau.platform.math.Vector4f;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The supplied Glaceon asset. {@link GlaceonPose} neutral/grip are skinned
 * once at load for the static parts; Milestone B adds per-frame CPU skinning
 * over the retained rig/bind data (see {@link #skinFrame}) with bounded
 * reusable scratch. No GL calls, no per-frame parsing or image decoding.
 */
public final class GlaceonMesh {
    public static final float GROUND_Y = 1.5078125f;
    public record Part(float[] vertices, int[] indices, BufferedImage texture) { }
    /** Neutral (empty-hand) pose. Kept as {@link #parts}/{@link #paw} for callers that only need one. */
    public final List<Part> parts;
    public final Matrix4f paw;
    public final List<Part> neutralParts;
    public final Matrix4f neutralPaw;
    public final List<Part> gripParts;
    public final Matrix4f gripPaw;

    /** Raw primitive retained for per-frame skinning, in static part order. */
    private static final class RawPrimitive {
        final int skinIndex;
        final float[] positions, normals, uv, joints, weights;
        final int[] indices;
        RawPrimitive(int skinIndex, float[] p, float[] n, float[] u, float[] j, float[] w, int[] i) {
            this.skinIndex = skinIndex; this.positions = p; this.normals = n; this.uv = u;
            this.joints = j; this.weights = w; this.indices = i;
        }
        int vertexCount() { return positions.length / 3; }
    }

    private static final class SkinInfo {
        final int[] joints;
        final Matrix4f[] inverse;
        SkinInfo(int[] j, Matrix4f[] inv) { joints = j; inverse = inv; }
    }

    /** Reusable per-frame vertex buffers in static part order. */
    public static final class Frame {
        final List<float[]> vertices;
        final Matrix4f paw = new Matrix4f();
        Frame(List<float[]> v) { vertices = v; }
        public List<float[]> vertices() { return vertices; }
        public Matrix4f paw() { return paw; }
    }

    public final AnimationRigProfile profile;
    public final AnimationClipLibrary clips;
    public final WalkClip walkClip;
    private final int[] walkRoleForNode;
    /** The profile's ordered role names; every baked clip shares this layout. */
    private final String[] walkRoleNames;
    private final Matrix4f[] walkBaseWorld;
    private final float[] neutralWorldRotations;
    private final float[] headRotationScratch=new float[4],parentRotationScratch=new float[4];
    private final Matrix4f headTargetScratch=new Matrix4f(),parentInverseScratch=new Matrix4f();
    private final boolean[][] walkFootVertices;
    private final float[] neutralRotations,gripRotations;
    private final float[] walkRotationScratch=new float[4];
    private final Map<String,Integer> debugNodeIndices=new HashMap<>();
    private final JsonObject document;
    private final ByteBuffer buffer;
    private final Path directory;
    private int texturePixels;
    private final java.util.Map<String, BufferedImage> textureCache = new java.util.HashMap<>();

    // Retained rig/bind data for runtime skinning (bounded, load-time parsed).
    private final List<RawPrimitive> rawPrimitives;
    private final List<SkinInfo> skinInfos;
    private final int[] nodeOrder;
    private final int[] nodeParents;
    private final List<Matrix4f> restLocal;
    private final GlaceonPose.NodePose[] neutralOverride;
    private final GlaceonPose.NodePose[] gripOverride;
    /** Precomputed load-time locals (neutral/grip); skinFrame only copies these. */
    private final Matrix4f[] neutralLocal;
    private final Matrix4f[] gripLocal;
    private final int neckIndex, headIndex, handRightIndex;
    private final int upperArmRIndex, upperArmLIndex, lowerArmRIndex, lowerArmLIndex, handLeftIndex;
    // Milestone D locomotion joints
    private final int hipRIndex, hipLIndex;
    private final int kneeRIndex, kneeLIndex, footRIndex, footLIndex;
    private final int spine3Index;
    private final int tail1Index, tail2Index, tail3Index;
    private final int ear1RIndex, ear2RIndex, ear1LIndex, ear2LIndex;
    private final int hair1RIndex, hair2RIndex, hair1LIndex, hair2LIndex;
    private final Matrix4f toPlayerNeutral;
    private final Matrix4f[] probeBasis,probeBasisInv;
    /**
     * Rest world rotations of the neck/head joints in glTF root
     * (model) space, and their inverses. Look rotations are defined
     * in model space (see {@link GlaceonHead#extraRotation}) and
     * conjugated by these into each joint's local basis, so a pure
     * yaw turns the face horizontally about model up instead of
     * rolling about the imported bone's tilted local Y.
     */
    private final Matrix4f neckWorldRest, neckWorldRestInv, headWorldRest, headWorldRestInv;
    /**
     * Rest world rotations of the six arm-chain joints and their
     * inverses, for Milestone C action conjugation (same
     * {@code W^-1 * R_model * W} contract as head look).
     */
    private final Matrix4f[] armWorldRest, armWorldRestInv;
    /**
     * Rest world rotations of the Milestone D locomotion joints and their
     * inverses, for conjugation (same {@code W^-1 * R_model * W} contract).
     */
    private final Matrix4f[] locWorldRest, locWorldRestInv;
    // Reusable scratch; skinFrame is client/render-thread only.
    private final Matrix4f[] worldScratch;
    private final Matrix4f identity;
    private final Matrix4f[][] skinScratch;
    private final Matrix4f blended, normalScratch, extraRotation, localScratch, pawScratch,
            conjScratch, calibratedScratch, handScratch, armRotation, locRotation;
    private static final Vector3f PAW_OFFSET = new Vector3f(0, 0.55f, 0);

    public static GlaceonMesh load(Path directory) throws IOException {
        try {
            return new GlaceonMesh(directory);
        } catch (RuntimeException failure) {
            throw new IOException("Invalid or unsupported Glaceon model", failure);
        }
    }

    public List<Part> partsFor(boolean holding) {
        return holding ? gripParts : neutralParts;
    }

    public Matrix4f pawFor(boolean holding) {
        return holding ? gripPaw : neutralPaw;
    }

    public List<Part> partsFor(GlaceonPose.Kind kind) {
        return kind == GlaceonPose.Kind.GRIP ? gripParts : neutralParts;
    }

    public Matrix4f pawFor(GlaceonPose.Kind kind) {
        return kind == GlaceonPose.Kind.GRIP ? gripPaw : neutralPaw;
    }

    private GlaceonMesh(Path directory) throws IOException {
        this.directory = directory.toRealPath();
        Path scene = localFile("scene.gltf");
        require(Files.size(scene) <= 2_000_000, "Scene is too large");
        document = new JsonParser().parse(Files.readString(scene)).getAsJsonObject();
        require(document.getAsJsonObject("asset").get("version").getAsString().equals("2.0"), "Expected glTF 2.0");
        require(!document.has("extensionsRequired") || document.getAsJsonArray("extensionsRequired").size() == 0,
                "Required glTF extensions are unsupported");
        require(array("buffers").size() == 1, "Expected one external buffer");
        JsonObject source = array("buffers").get(0).getAsJsonObject();
        Path binary = localFile(source.get("uri").getAsString());
        require(Files.size(binary) <= 16_000_000, "Buffer is too large");
        byte[] bytes = Files.readAllBytes(binary);
        require(bytes.length == source.get("byteLength").getAsInt(), "Buffer length mismatch");
        buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        require(array("nodes").size() <= 256 && array("meshes").size() <= 32, "Model is too complex");
        for(int i=0;i<array("nodes").size();i++) if(node(i).has("name")) debugNodeIndices.put(node(i).get("name").getAsString(),i);
        Path profileFile=this.directory.resolve("animation-profile.json");
        profile=Files.exists(profileFile)?AnimationRigProfile.load(profileFile,array("nodes")):null;
        Path assets=this.directory.getParent().getParent().toRealPath();
        AnimationClipLibrary library=null;
        if(profile!=null) {
            try {
                library=AnimationClipLibrary.load(assets, profile);
            } catch(IOException|RuntimeException failure) {
                org.apache.logging.log4j.LogManager.getLogger().warn("Prepared animation clips unavailable; retaining procedural movement",failure);
            }
        }
        clips=library;
        WalkClip preparedWalk = library==null ? null : (library.get("walk")==null ? null : library.get("walk").clip);
        if(preparedWalk==null && profile!=null && profile.walkClip!=null) {
            try {
                Path walkFile=assets.resolve(profile.walkClip).toRealPath();
                require(walkFile.startsWith(assets),"Walk clip escapes Assets"); preparedWalk=WalkClip.load(walkFile);
            } catch(IOException|RuntimeException failure) {
                org.apache.logging.log4j.LogManager.getLogger().warn("Prepared walking unavailable; retaining procedural movement",failure);
            }
        }
        walkClip=preparedWalk;
        SkinResult neutral = skin(poseMap(false));
        SkinResult grip = skin(poseMap(true));
        neutralParts = neutral.parts;
        neutralPaw = neutral.paw;
        gripParts = grip.parts;
        gripPaw = grip.paw;
        parts = neutralParts;
        paw = neutralPaw;
        toPlayerNeutral = neutral.toPlayer;
        Rig rig = buildRig();
        rawPrimitives = rig.primitives;
        skinInfos = rig.skins;
        nodeOrder = rig.order;
        nodeParents = rig.parents;
        restLocal = rig.rest;
        neutralOverride = rig.neutral;
        gripOverride = rig.grip;
        neckIndex = rig.neck;
        headIndex = rig.head;
        handRightIndex = rig.hand;
        upperArmRIndex = rig.upperArmR;
        upperArmLIndex = rig.upperArmL;
        lowerArmRIndex = rig.lowerArmR;
        lowerArmLIndex = rig.lowerArmL;
        handLeftIndex = rig.handLeft;
        // Milestone D locomotion joint indices (may be -1 for simplified fixtures).
        hipRIndex = rig.hipR;
        hipLIndex = rig.hipL;
        kneeRIndex = rig.kneeR;
        kneeLIndex = rig.kneeL;
        footRIndex = rig.footR; footLIndex = rig.footL;
        spine3Index = rig.spine3;
        tail1Index = rig.tail1;
        tail2Index = rig.tail2;
        tail3Index = rig.tail3;
        ear1RIndex = rig.ear1R;
        ear2RIndex = rig.ear2R;
        ear1LIndex = rig.ear1L;
        ear2LIndex = rig.ear2L;
        hair1RIndex = rig.hair1R;
        hair2RIndex = rig.hair2R;
        hair1LIndex = rig.hair1L;
        hair2LIndex = rig.hair2L;
        int nodeCount = array("nodes").size();
        walkBaseWorld=new Matrix4f[nodeCount];
        for(int i=0;i<nodeCount;i++)walkBaseWorld[i]=new Matrix4f();
        neutralWorldRotations=new float[nodeCount*4];
        worldScratch = new Matrix4f[nodeCount];
        for (int i = 0; i < nodeCount; i++) worldScratch[i] = new Matrix4f();
        identity = new Matrix4f();
        skinScratch = new Matrix4f[skinInfos.size()][];
        for (int s = 0; s < skinInfos.size(); s++) {
            skinScratch[s] = new Matrix4f[skinInfos.get(s).joints.length];
            for (int j = 0; j < skinScratch[s].length; j++) skinScratch[s][j] = new Matrix4f();
        }
        blended = new Matrix4f();
        normalScratch = new Matrix4f();
        extraRotation = new Matrix4f();
        localScratch = new Matrix4f();
        pawScratch = new Matrix4f();
        conjScratch = new Matrix4f();
        calibratedScratch = new Matrix4f();
        handScratch = new Matrix4f();
        armRotation = new Matrix4f();
        locRotation = new Matrix4f();
        // Precompute the two arm-pose local sets once; per-frame skinning
        // copies these instead of re-parsing nodes/Gson.
        neutralLocal = new Matrix4f[restLocal.size()];
        gripLocal = new Matrix4f[restLocal.size()];
        for (int i = 0; i < restLocal.size(); i++) {
            neutralLocal[i] = buildLocal(i, neutralOverride[i]);
            gripLocal[i] = buildLocal(i, gripOverride[i]);
        }
        walkRoleForNode=new int[restLocal.size()]; java.util.Arrays.fill(walkRoleForNode,-1);
        walkRoleNames=profile==null?null:profile.roleNames().toArray(new String[0]);
        neutralRotations=new float[restLocal.size()*4];gripRotations=new float[restLocal.size()*4];
        for(int i=0;i<restLocal.size();i++) {WalkClip.rotation(neutralLocal[i],neutralRotations,i*4);WalkClip.rotation(gripLocal[i],gripRotations,i*4);}
        if(profile!=null) {
            for(int r=0;r<walkRoleNames.length;r++)
                walkRoleForNode[nodeIndex(profile.bone(walkRoleNames[r]))]=r;
        }
        walkFootVertices=new boolean[rawPrimitives.size()][];
        for(int p=0;p<rawPrimitives.size();p++) {
            RawPrimitive raw=rawPrimitives.get(p);SkinInfo skin=skinInfos.get(raw.skinIndex);
            walkFootVertices[p]=new boolean[raw.vertexCount()];
            if(walkRoleNames!=null) for(int v=0;v<raw.vertexCount();v++) {
                float weight=0;
                for(int j=0;j<4;j++) {
                    int node=skin.joints[(int)raw.joints[v*4+j]],role=walkRoleForNode[node];
                    if(role>=0&&(walkRoleNames[role].startsWith("foot.")||walkRoleNames[role].startsWith("toe."))) weight+=raw.weights[v*4+j];
                }
                walkFootVertices[p][v]=weight>=AnimationConfig.FOOT_WEIGHT_CUTOFF;
            }
        }
        // Rest world orientation of neck/head under the neutral pose
        // (arm overrides do not affect the spine chain), for look
        // conjugation. Translation is dropped: only the basis matters.
        for (int index : nodeOrder) {
            Matrix4f.load(neutralLocal[index], localScratch);
            int parent = nodeParents[index];
            Matrix4f parentWorld = parent < 0 ? identity : worldScratch[parent];
            Matrix4f.mul(parentWorld, localScratch, worldScratch[index]);
        }
        probeBasis=new Matrix4f[restLocal.size()]; probeBasisInv=new Matrix4f[restLocal.size()];
        for(int i=0;i<probeBasis.length;i++) { probeBasis[i]=restWorldRotation(i); probeBasisInv[i]=Matrix4f.invert(probeBasis[i],null); WalkClip.rotation(probeBasis[i],neutralWorldRotations,i*4); }
        neckWorldRest = restWorldRotation(neckIndex);
        headWorldRest = restWorldRotation(headIndex);
        neckWorldRestInv = new Matrix4f();
        headWorldRestInv = new Matrix4f();
        Matrix4f.invert(neckWorldRest, neckWorldRestInv);
        Matrix4f.invert(headWorldRest, headWorldRestInv);
        // Arm rest worlds under neutral (same neutral-local world pass).
        int[] armNodes = new int[] {upperArmRIndex, upperArmLIndex, lowerArmRIndex, lowerArmLIndex, handRightIndex, handLeftIndex};
        armWorldRest = new Matrix4f[armNodes.length];
        armWorldRestInv = new Matrix4f[armNodes.length];
        for (int i = 0; i < armNodes.length; i++) {
            armWorldRest[i] = restWorldRotation(armNodes[i]);
            armWorldRestInv[i] = new Matrix4f();
            Matrix4f.invert(armWorldRest[i], armWorldRestInv[i]);
        }
        // Milestone D locomotion joint rest worlds.
        int[] locNodes = new int[] {hipRIndex, hipLIndex, kneeRIndex, kneeLIndex,
                spine3Index, tail1Index, tail2Index, tail3Index,
                ear1RIndex, ear2RIndex, ear1LIndex, ear2LIndex,
                hair1RIndex, hair2RIndex, hair1LIndex, hair2LIndex, footRIndex, footLIndex};
        locWorldRest = new Matrix4f[locNodes.length];
        locWorldRestInv = new Matrix4f[locNodes.length];
        for (int i = 0; i < locNodes.length; i++) {
            locWorldRest[i] = restWorldRotation(locNodes[i]);
            locWorldRestInv[i] = new Matrix4f();
            Matrix4f.invert(locWorldRest[i], locWorldRestInv[i]);
        }
    }

    private Map<String,GlaceonPose.NodePose> poseMap(boolean holding) {
        return profile==null?GlaceonPose.map(holding?GlaceonPose.Kind.GRIP:GlaceonPose.Kind.NEUTRAL):profile.pose(holding);
    }

    private int nodeIndex(String name) {
        Integer i=debugNodeIndices.get(name); if(i==null) throw new IllegalArgumentException("Unknown bone: "+name); return i;
    }

    /** Debug-only joint positions in normalized player coordinates after skinDebugFrame. */
    public float[] debugJoint(String role) {
        Matrix4f w=worldScratch[nodeIndex(profile.bone(role))];
        return new float[]{w.m30*toPlayerNeutral.m00+toPlayerNeutral.m30,w.m31*toPlayerNeutral.m11+toPlayerNeutral.m31,w.m32*toPlayerNeutral.m22+toPlayerNeutral.m32};
    }

    private static void quaternionAxis(float[] axis,float degrees,Matrix4f m) {
        double half=Math.toRadians(degrees)*.5; float v=(float)Math.sin(half),w=(float)Math.cos(half);
        float x=axis[0]*v,y=axis[1]*v,z=axis[2]*v;
        m.setIdentity();
        m.m00=1-2*(y*y+z*z); m.m10=2*(x*y-z*w); m.m20=2*(x*z+y*w);
        m.m01=2*(x*y+z*w); m.m11=1-2*(x*x+z*z); m.m21=2*(y*z-x*w);
        m.m02=2*(x*z-y*w); m.m12=2*(y*z+x*w); m.m22=1-2*(x*x+y*y);
    }

    private Matrix4f restWorldRotation(int index) {
        Matrix4f rest = new Matrix4f();
        if (index < 0) return rest;
        Matrix4f.load(worldScratch[index], rest);
        rest.m30 = 0f;
        rest.m31 = 0f;
        rest.m32 = 0f;
        rest.m03 = 0f;
        rest.m13 = 0f;
        rest.m23 = 0f;
        rest.m33 = 1f;
        return rest;
    }

    /** Load-time local for one node: arm TRS override, else authored rest. */
    private Matrix4f buildLocal(int index, GlaceonPose.NodePose override) throws IOException {
        if (override != null) {
            Matrix4f local = new Matrix4f();
            loadLocal(index, override.translation(), override.rotation(), local);
            return local;
        }
        return new Matrix4f(restLocal.get(index));
    }

    /** Allocate fresh per-part buffers; the buffers are then reused every frame. */
    public Frame newFrame() {
        List<float[]> vertices = new ArrayList<>(rawPrimitives.size());
        for (RawPrimitive raw : rawPrimitives) vertices.add(new float[raw.vertexCount() * 8]);
        Frame frame = new Frame(vertices);
        Matrix4f.load(neutralPaw, frame.paw);
        return frame;
    }

    /**
     * Skin one frame from the retained rig: arm pose by {@code holding},
     * head look by {@code lookYawDeg}/{@code lookPitchDeg} split across
     * neck/head. Uses the neutral {@code toPlayer} anchor, so head tilt
     * never recomputes scale/grounding. Scratch is reused; texture
     * images are never re-decoded and the file is never re-parsed.
     */
    public void skinFrame(Frame frame, boolean holding, float lookYawDeg, float lookPitchDeg) throws IOException {
        skinFrame(frame, holding, lookYawDeg, lookPitchDeg, null);
    }

    /**
     * Skin one frame with an optional Milestone C action pose. A null
     * {@code armPose} skins the Milestone A idle (grip/neutral) exactly.
     * Arm extras are model-space rotations conjugated by each arm
     * joint's rest world basis, post-multiplied around the authored
     * pivot like head look; the neutral {@code toPlayer} anchor keeps
     * scale and grounding fixed for every action.
     */
    public void skinFrame(Frame frame, boolean holding, float lookYawDeg, float lookPitchDeg,
                          GlaceonActionPose.ArmPose armPose) throws IOException {
        skinFrame(frame, holding, lookYawDeg, lookPitchDeg, armPose, null);
    }

    public void skinFrame(Frame frame, boolean holding, float lookYawDeg, float lookPitchDeg,
                          GlaceonActionPose.ArmPose armPose, GlaceonLocomotionPose.Pose locomotion) throws IOException {
        skinFrame(frame,holding,lookYawDeg,lookPitchDeg,armPose,locomotion,null,0f,null,false);
    }

    public void skinDebugFrame(Frame frame, String hinge, float degrees) throws IOException {
        if(profile==null) throw new IllegalStateException("Debug requires a rig profile");
        if(!Float.isFinite(degrees)) throw new IllegalArgumentException("Nonfinite probe angle");
        if(hinge!=null) { AnimationRigProfile.Hinge h=profile.hinge(hinge); if(degrees<h.min||degrees>h.max) throw new IllegalArgumentException("Probe angle outside hinge limits"); }
        skinFrame(frame,false,0,0,null,null,hinge,degrees,null,false);
    }

    public void skinWalkFrame(Frame frame,boolean holding,float yaw,float pitch,GlaceonActionPose.ArmPose arms,
                              GlaceonLocomotionPose.Pose locomotion,WalkClip.Pose walk,boolean actionOwnsArms) throws IOException {
        skinFrame(frame,holding,yaw,pitch,arms,locomotion,null,0,walk,actionOwnsArms);
    }

    private void skinFrame(Frame frame, boolean holding, float lookYawDeg, float lookPitchDeg,
                          GlaceonActionPose.ArmPose armPose, GlaceonLocomotionPose.Pose locomotion,
                          String hinge, float degrees,WalkClip.Pose walk,boolean actionOwnsArms) throws IOException {
        int probeIndex=-1;
        AnimationRigProfile.Hinge probe=null;
        if(hinge!=null) { probe=profile.hinge(hinge); probeIndex=nodeIndex(profile.bone(probe.role)); }
        if (frame == null || frame.vertices.size() != rawPrimitives.size())
            throw new IllegalArgumentException("Frame does not match this model");
        if (!Float.isFinite(lookYawDeg) || !Float.isFinite(lookPitchDeg))
            throw new IllegalArgumentException("Look angles must be finite");
        float clampedYaw = GlaceonHead.clampYaw(lookYawDeg);
        float clampedPitch = GlaceonHead.clampPitch(lookPitchDeg);
        // World matrices in topological order.
        for (int index : nodeOrder) {
            computeWalkBase(index,holding,walk,actionOwnsArms,localScratch);
            int baseParent=nodeParents[index];
            Matrix4f.mul(baseParent<0?identity:walkBaseWorld[baseParent],localScratch,walkBaseWorld[index]);
            computeLocal(index, holding, clampedYaw, clampedPitch, armPose, locomotion, walk,actionOwnsArms,localScratch);
            if(index==probeIndex && degrees!=0) {
                Matrix4f basis=probeBasis[index];
                quaternionAxis(probe.axis,degrees,extraRotation);
                Matrix4f.mul(probeBasisInv[index],extraRotation,conjScratch);
                Matrix4f.mul(conjScratch,basis,calibratedScratch);
                Matrix4f.mul(localScratch,calibratedScratch,localScratch);
            }
            int parent = nodeParents[index];
            Matrix4f parentWorld = parent < 0 ? identity : worldScratch[parent];
            Matrix4f.mul(parentWorld, localScratch, worldScratch[index]);
        }
        // Per-skin joint matrices: world * inverseBind.
        for (int s = 0; s < skinInfos.size(); s++) {
            SkinInfo skin = skinInfos.get(s);
            for (int j = 0; j < skin.joints.length; j++) {
                Matrix4f.mul(worldScratch[skin.joints[j]], skin.inverse[j], skinScratch[s][j]);
            }
        }
        // Skin vertices into the frame buffers.
        float footFloor=-Float.MAX_VALUE;
        for (int partIndex = 0; partIndex < rawPrimitives.size(); partIndex++) {
            RawPrimitive raw = rawPrimitives.get(partIndex);
            float[] out = frame.vertices.get(partIndex);
            Matrix4f[] matrices = skinScratch[raw.skinIndex];
            for (int v = 0; v < raw.vertexCount(); v++) {
                blended.setZero();
                for (int k = 0; k < 4; k++) {
                    int joint = (int) raw.joints[v * 4 + k];
                    float weight = raw.weights[v * 4 + k];
                    Matrix4f mat = matrices[joint];
                    blended.m00 += mat.m00 * weight;
                    blended.m01 += mat.m01 * weight;
                    blended.m02 += mat.m02 * weight;
                    blended.m03 += mat.m03 * weight;
                    blended.m10 += mat.m10 * weight;
                    blended.m11 += mat.m11 * weight;
                    blended.m12 += mat.m12 * weight;
                    blended.m13 += mat.m13 * weight;
                    blended.m20 += mat.m20 * weight;
                    blended.m21 += mat.m21 * weight;
                    blended.m22 += mat.m22 * weight;
                    blended.m23 += mat.m23 * weight;
                    blended.m30 += mat.m30 * weight;
                    blended.m31 += mat.m31 * weight;
                    blended.m32 += mat.m32 * weight;
                    blended.m33 += mat.m33 * weight;
                }
                float px = raw.positions[v * 3], py = raw.positions[v * 3 + 1], pz = raw.positions[v * 3 + 2];
                float sx = blended.m00 * px + blended.m10 * py + blended.m20 * pz + blended.m30;
                float sy = blended.m01 * px + blended.m11 * py + blended.m21 * pz + blended.m31;
                float sz = blended.m02 * px + blended.m12 * py + blended.m22 * pz + blended.m32;
                if (Matrix4f.invert(blended, normalScratch) == null)
                    throw new IOException("Singular skin transform");
                normalScratch.transpose();
                float nx = raw.normals[v * 3], ny = raw.normals[v * 3 + 1], nz = raw.normals[v * 3 + 2];
                float tx = normalScratch.m00 * nx + normalScratch.m10 * ny + normalScratch.m20 * nz;
                float ty = normalScratch.m01 * nx + normalScratch.m11 * ny + normalScratch.m21 * nz;
                float tz = normalScratch.m02 * nx + normalScratch.m12 * ny + normalScratch.m22 * nz;
                float length = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
                if (!(length > 0 && Float.isFinite(length))) throw new IOException("Invalid normal");
                int o = v * 8;
                out[o] = sx * toPlayerNeutral.m00 + toPlayerNeutral.m30+(walk==null?0:walk.offset[0]*walk.weight);
                out[o + 1] = sy * toPlayerNeutral.m11 + toPlayerNeutral.m31 + (locomotion == null ? 0f : locomotion.offsetY)+(walk==null?0:walk.offset[1]*walk.weight);
                if(walkFootVertices[partIndex][v]) footFloor=Math.max(footFloor,out[o+1]);
                out[o + 2] = sz * toPlayerNeutral.m22 + toPlayerNeutral.m32 + (locomotion == null ? 0f : locomotion.offsetZ)+(walk==null?0:walk.offset[2]*walk.weight);
                out[o + 3] = raw.uv[v * 2];
                out[o + 4] = raw.uv[v * 2 + 1];
                out[o + 5] = tx / length;
                out[o + 6] = -(ty / length);
                out[o + 7] = -(tz / length);
                if (!Float.isFinite(out[o]) || !Float.isFinite(out[o + 1]) || !Float.isFinite(out[o + 2]))
                    throw new IOException("Nonfinite vertex");
            }
        }
        // Quaternion crossfades can move the sole below the plane even when both endpoints are grounded.
        float floorShift=walk!=null&&walk.weight>0&&footFloor!=-Float.MAX_VALUE?GROUND_Y-footFloor:0;
        if(floorShift!=0) for(float[] vertices:frame.vertices) for(int y=1;y<vertices.length;y+=8) vertices[y]+=floorShift;
        if (handRightIndex >= 0) {
            Matrix4f.load(worldScratch[handRightIndex], handScratch);
            handScratch.translate(PAW_OFFSET);
            Matrix4f.mul(toPlayerNeutral, handScratch, pawScratch);
            normalizeBasis(pawScratch);
            if (locomotion != null) { pawScratch.m31 += locomotion.offsetY; pawScratch.m32 += locomotion.offsetZ; }
            if(walk!=null) {pawScratch.m30+=walk.offset[0]*walk.weight;pawScratch.m31+=walk.offset[1]*walk.weight;pawScratch.m32+=walk.offset[2]*walk.weight;}
            pawScratch.m31+=floorShift;
            Matrix4f.load(pawScratch, frame.paw);
        } else {
            Matrix4f.load(neutralPaw, frame.paw);
        }
    }

    private static boolean upperBodyRole(String role) {
        return role.startsWith("spine")||role.equals("neck")||role.equals("head")||role.startsWith("shoulder.")
                ||role.startsWith("upperArm.")||role.startsWith("forearm.")||role.startsWith("hand.")||role.startsWith("finger.");
    }

    private void computeWalkBase(int index,boolean holding,WalkClip.Pose walk,boolean actionOwnsUpperBody,Matrix4f dest) {
        Matrix4f.load(holding?gripLocal[index]:neutralLocal[index],dest);
        if(walk==null||walk.weight<=0) return;
        int r=walkRoleForNode[index];if(r<0)return;
        String role=walkRoleNames[r];
        boolean owned=actionOwnsUpperBody&&upperBodyRole(role);
        boolean grip=holding&&role.endsWith(".R")&&(role.startsWith("hand.")||role.startsWith("finger."));
        if(!owned&&!grip) {
            WalkClip.slerp(holding?gripRotations:neutralRotations,index*4,walk.rotations,r*4,walk.weight,walkRotationScratch,0);
            WalkClip.applyRotation(dest,walkRotationScratch,0);
        }
        if(owned&&role.equals("spine0")) {
            // Aiming/consuming actions own the upper body; keep their calibrated contacts while the pelvis walks.
            localFromWorld(index,neutralWorldRotations,index*4,nodeParents[index]<0?identity:walkBaseWorld[nodeParents[index]],dest);
        }
    }

    private void localFromWorld(int index,float[] target,int offset,Matrix4f parent,Matrix4f dest) {
        WalkClip.rotation(parent,parentRotationScratch,0);
        parentRotationScratch[0]*=-1;parentRotationScratch[1]*=-1;parentRotationScratch[2]*=-1;
        parentInverseScratch.setIdentity();WalkClip.applyRotation(parentInverseScratch,parentRotationScratch,0);
        headTargetScratch.setIdentity();WalkClip.applyRotation(headTargetScratch,target,offset);
        Matrix4f.mul(parentInverseScratch,headTargetScratch,headTargetScratch);
        WalkClip.rotation(headTargetScratch,headRotationScratch,0);WalkClip.applyRotation(dest,headRotationScratch,0);
    }

    public void debugRotation(String role,float[] out) {WalkClip.rotation(worldScratch[nodeIndex(profile.bone(role))],out,0);}

    /**
     * Copy the precomputed neutral/grip local, then (for neck/head
     * only) post-multiply the model-space look rotation conjugated
     * into this joint's rest world basis:
     * {@code extra = W^-1 * R_model * W}, so
     * {@code world' = R_model * world} in root/model space and the
     * joint pivot/translation stay exactly as authored.
     */
    private void computeLocal(int index, boolean holding, float yawDeg, float pitchDeg,
                              GlaceonActionPose.ArmPose armPose, GlaceonLocomotionPose.Pose locomotion, WalkClip.Pose walk,boolean actionOwnsArms,Matrix4f dest) {
        if((index==neckIndex||index==headIndex)&&walk!=null&&walk.weight>0&&!actionOwnsArms) {
            WalkClip.rotation(walkBaseWorld[index],walkRotationScratch,0);
            if(AnimationConfig.stabilizeHead)
                WalkClip.slerp(neutralWorldRotations,index*4,walkRotationScratch,0,AnimationConfig.HEAD_GAIT_WEIGHT,walkRotationScratch,0);
            headTargetScratch.setIdentity();WalkClip.applyRotation(headTargetScratch,walkRotationScratch,0);
            // Preserve the existing look composition at zero walk weight so entry/exit cannot pop.
            GlaceonHead.extraRotation(GlaceonHead.neckYaw(yawDeg),GlaceonHead.neckPitch(pitchDeg),extraRotation);
            if(index==headIndex) {
                GlaceonHead.extraRotation(GlaceonHead.headYaw(yawDeg),GlaceonHead.headPitch(pitchDeg),armRotation);
                Matrix4f.mul(extraRotation,armRotation,extraRotation);
            }
            Matrix4f.mul(extraRotation,headTargetScratch,headTargetScratch);
            WalkClip.rotation(headTargetScratch,walkRotationScratch,0);
            localFromWorld(index,walkRotationScratch,0,nodeParents[index]<0?identity:worldScratch[nodeParents[index]],dest);
        } else if (index == neckIndex || index == headIndex) {
            float jointYaw = index == neckIndex ? GlaceonHead.neckYaw(yawDeg) : GlaceonHead.headYaw(yawDeg);
            float jointPitch = index == neckIndex ? GlaceonHead.neckPitch(pitchDeg) : GlaceonHead.headPitch(pitchDeg);
            if (Math.abs(jointYaw) > 1e-9f || Math.abs(jointPitch) > 1e-9f) {
                Matrix4f world = index == neckIndex ? neckWorldRest : headWorldRest;
                Matrix4f worldInv = index == neckIndex ? neckWorldRestInv : headWorldRestInv;
                GlaceonHead.extraRotation(jointYaw, jointPitch, extraRotation);
                Matrix4f.mul(worldInv, extraRotation, conjScratch);
                Matrix4f.mul(conjScratch, world, calibratedScratch);
                Matrix4f.mul(dest, calibratedScratch, dest);
            }
        }
        if (locomotion != null) {
            int slot = locomotionSlotFor(index);
            if (slot >= 0) {
                float rx = locomotionAngle(locomotion, slot, 0);
                float ry = locomotionAngle(locomotion, slot, 1);
                float rz = locomotionAngle(locomotion, slot, 2);
                if (rx != 0f || ry != 0f || rz != 0f) {
                    armExtraRotation(rx, ry, rz, armRotation);
                    Matrix4f.mul(locWorldRestInv[slot], armRotation, conjScratch);
                    Matrix4f.mul(conjScratch, locWorldRest[slot], calibratedScratch);
                    Matrix4f.mul(dest, calibratedScratch, dest);
                }
            }
        }
        if (armPose != null) {
            int armSlot = armSlotFor(index);
            if (armSlot >= 0) {
                float rx = armRxFor(armPose, armSlot);
                float ry = armRyFor(armPose, armSlot);
                float rz = armRzFor(armPose, armSlot);
                if (Math.abs(rx) > 1e-6f || Math.abs(ry) > 1e-6f || Math.abs(rz) > 1e-6f) {
                    armExtraRotation(rx, ry, rz, armRotation);
                    Matrix4f.mul(armWorldRestInv[armSlot], armRotation, conjScratch);
                    Matrix4f.mul(conjScratch, armWorldRest[armSlot], calibratedScratch);
                    Matrix4f.mul(dest, calibratedScratch, dest);
                }
            }
        }
    }

    private int locomotionSlotFor(int index) {
        if (index == hipRIndex && index >= 0) return 0;
        if (index == hipLIndex && index >= 0) return 1;
        if (index == kneeRIndex && index >= 0) return 2;
        if (index == kneeLIndex && index >= 0) return 3;
        if (index == spine3Index && index >= 0) return 4;
        if (index == tail1Index && index >= 0) return 5;
        if (index == tail2Index && index >= 0) return 6;
        if (index == tail3Index && index >= 0) return 7;
        if (index == ear1RIndex && index >= 0) return 8;
        if (index == ear2RIndex && index >= 0) return 9;
        if (index == ear1LIndex && index >= 0) return 10;
        if (index == ear2LIndex && index >= 0) return 11;
        if (index == hair1RIndex && index >= 0) return 12;
        if (index == hair2RIndex && index >= 0) return 13;
        if (index == hair1LIndex && index >= 0) return 14;
        if (index == hair2LIndex && index >= 0) return 15;
        if (index == footRIndex && index >= 0) return 16;
        if (index == footLIndex && index >= 0) return 17;
        return -1;
    }

    private static float locomotionAngle(GlaceonLocomotionPose.Pose p, int slot, int axis) {
        return switch (slot) {
            case 0 -> axis == 0 ? p.hipRrx : axis == 1 ? p.hipRry : p.hipRrz;
            case 1 -> axis == 0 ? p.hipLrx : axis == 1 ? p.hipLry : p.hipLrz;
            case 2 -> axis == 0 ? p.kneeRrx : axis == 1 ? p.kneeRry : p.kneeRrz;
            case 3 -> axis == 0 ? p.kneeLrx : axis == 1 ? p.kneeLry : p.kneeLrz;
            case 4 -> axis == 0 ? p.spine3rx : axis == 1 ? p.spine3ry : p.spine3rz;
            case 5 -> axis == 0 ? p.tail1rx : axis == 1 ? p.tail1ry : p.tail1rz;
            case 6 -> axis == 0 ? p.tail2rx : axis == 1 ? p.tail2ry : p.tail2rz;
            case 7 -> axis == 0 ? p.tail3rx : axis == 1 ? p.tail3ry : p.tail3rz;
            case 8 -> axis == 0 ? p.ear1Rrx : axis == 1 ? p.ear1Rry : p.ear1Rrz;
            case 9 -> axis == 0 ? p.ear2Rrx : axis == 1 ? p.ear2Rry : p.ear2Rrz;
            case 10 -> axis == 0 ? p.ear1Lrx : axis == 1 ? p.ear1Lry : p.ear1Lrz;
            case 11 -> axis == 0 ? p.ear2Lrx : axis == 1 ? p.ear2Lry : p.ear2Lrz;
            case 12 -> axis == 0 ? p.hair1Rrx : axis == 1 ? p.hair1Rry : p.hair1Rrz;
            case 13 -> axis == 0 ? p.hair2Rrx : axis == 1 ? p.hair2Rry : p.hair2Rrz;
            case 14 -> axis == 0 ? p.hair1Lrx : axis == 1 ? p.hair1Lry : p.hair1Lrz;
            case 15 -> axis == 0 ? p.hair2Lrx : axis == 1 ? p.hair2Lry : p.hair2Lrz;
            case 16 -> axis == 0 ? p.footRrx : 0f;
            case 17 -> axis == 0 ? p.footLrx : 0f;
            default -> 0f;
        };
    }

    /** Arm joint slot in {@link #armWorldRest} order, or -1. */
    private int armSlotFor(int index) {
        if (index == upperArmRIndex) return 0;
        if (index == upperArmLIndex) return 1;
        if (index == lowerArmRIndex) return 2;
        if (index == lowerArmLIndex) return 3;
        if (index == handRightIndex) return 4;
        if (index == handLeftIndex) return 5;
        return -1;
    }

    private static float armRxFor(GlaceonActionPose.ArmPose pose, int slot) {
        return switch (slot) {
            case 0 -> pose.shoulderRrx;
            case 1 -> pose.shoulderLrx;
            case 2 -> pose.elbowRrx;
            case 3 -> pose.elbowLrx;
            case 4 -> pose.wristRrx;
            default -> pose.wristLrx;
        };
    }

    private static float armRyFor(GlaceonActionPose.ArmPose pose, int slot) {
        return switch (slot) {
            case 0 -> pose.shoulderRry;
            case 1 -> pose.shoulderLry;
            case 2 -> pose.elbowRry;
            case 3 -> pose.elbowLry;
            case 4 -> pose.wristRry;
            default -> pose.wristLry;
        };
    }

    private static float armRzFor(GlaceonActionPose.ArmPose pose, int slot) {
        return switch (slot) {
            case 0 -> pose.shoulderRrz;
            case 1 -> pose.shoulderLrz;
            case 2 -> pose.elbowRrz;
            case 3 -> pose.elbowLrz;
            case 4 -> pose.wristRrz;
            default -> pose.wristLrz;
        };
    }

    private static final myau.platform.math.Vector3f ARM_AXIS_Y = new myau.platform.math.Vector3f(0, 1, 0);
    private static final myau.platform.math.Vector3f ARM_AXIS_X = new myau.platform.math.Vector3f(1, 0, 0);
    private static final myau.platform.math.Vector3f ARM_AXIS_Z = new myau.platform.math.Vector3f(0, 0, 1);

    /**
     * Extra arm rotation in model space: {@code R = Ry * Rx * Rz}.
     * {@code Matrix4f.rotate} post-multiplies, so yaw is applied first
     * in this call sequence to land on the left.
     */
    static Matrix4f armExtraRotation(float rxDeg, float ryDeg, float rzDeg, Matrix4f dest) {
        dest.setIdentity();
        if (Math.abs(ryDeg) > 1e-9f) dest.rotate((float) Math.toRadians(ryDeg), ARM_AXIS_Y, dest);
        if (Math.abs(rxDeg) > 1e-9f) dest.rotate((float) Math.toRadians(rxDeg), ARM_AXIS_X, dest);
        if (Math.abs(rzDeg) > 1e-9f) dest.rotate((float) Math.toRadians(rzDeg), ARM_AXIS_Z, dest);
        return dest;
    }

    private void loadLocal(int index, float[] translation, float[] rotation, Matrix4f dest) throws IOException {
        float x = rotation[0], y = rotation[1], z = rotation[2], w = rotation[3];
        require(Math.abs(x * x + y * y + z * z + w * w - 1) < 0.001, "Invalid rotation");
        Matrix4f matrix = matrix(new float[]{1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w), 0,
                2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w), 0,
                2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y), 0, 0, 0, 0, 1}, 0);
        matrix.m30 = translation[0];
        matrix.m31 = translation[1];
        matrix.m32 = translation[2];
        JsonObject node = node(index);
        if (node.has("scale")) {
            float[] s = numbers(node.getAsJsonArray("scale"), 3);
            matrix.scale(new Vector3f(s[0], s[1], s[2]));
        }
        Matrix4f.load(matrix, dest);
    }

    private record Rig(List<RawPrimitive> primitives, List<SkinInfo> skins, int[] order, int[] parents,
                       List<Matrix4f> rest, GlaceonPose.NodePose[] neutral, GlaceonPose.NodePose[] grip,
                       int neck, int head, int hand,
                       int upperArmR, int upperArmL, int lowerArmR, int lowerArmL, int handLeft,
                       int hipR, int hipL, int kneeR, int kneeL, int spine3, int footR, int footL,
                       int tail1, int tail2, int tail3,
                       int ear1R, int ear2R, int ear1L, int ear2L,
                       int hair1R, int hair2R, int hair1L, int hair2L) { }

    private Rig buildRig() throws IOException {
        int count = array("nodes").size();
        int sceneIndex = document.has("scene") ? document.get("scene").getAsInt() : 0;
        JsonObject sceneObject = array("scenes").get(sceneIndex).getAsJsonObject();
        int[] parents = new int[count];
        java.util.Arrays.fill(parents, -1);
        List<Integer> order = new ArrayList<>();
        visitOrder(sceneObject, parents, order);
        Map<String, Integer> byName = new HashMap<>();
        for (int i = 0; i < count; i++) {
            JsonObject node = node(i);
            if (node.has("name")) byName.put(node.get("name").getAsString(), i);
        }
        List<Matrix4f> rest = new ArrayList<>(count);
        for (int i = 0; i < count; i++) rest.add(restLocalFor(i));
        Map<String, GlaceonPose.NodePose> neutralMap = poseMap(false);
        Map<String, GlaceonPose.NodePose> gripMap = poseMap(true);
        GlaceonPose.NodePose[] neutralOv = new GlaceonPose.NodePose[count];
        GlaceonPose.NodePose[] gripOv = new GlaceonPose.NodePose[count];
        for (int i = 0; i < count; i++) {
            JsonObject node = node(i);
            if (node.has("name")) {
                String name = node.get("name").getAsString();
                neutralOv[i] = neutralMap.get(name);
                gripOv[i] = gripMap.get(name);
            }
        }
        List<SkinInfo> skins = new ArrayList<>();
        for (JsonElement element : array("skins")) {
            JsonObject skin = element.getAsJsonObject();
            JsonArray joints = skin.getAsJsonArray("joints");
            float[] inverse = accessor(skin.get("inverseBindMatrices").getAsInt(), "MAT4", 5126);
            require(inverse.length == joints.size() * 16, "Bind matrix count mismatch");
            Matrix4f[] inverses = new Matrix4f[joints.size()];
            for (int j = 0; j < inverses.length; j++) inverses[j] = matrix(inverse, j * 16);
            int[] jointIndices = new int[joints.size()];
            for (int j = 0; j < jointIndices.length; j++) jointIndices[j] = joints.get(j).getAsInt();
            skins.add(new SkinInfo(jointIndices, inverses));
        }
        List<RawPrimitive> primitives = new ArrayList<>();
        for (int nodeIndex = 0; nodeIndex < count; nodeIndex++) {
            JsonObject node = node(nodeIndex);
            if (!node.has("mesh")) continue;
            require(node.has("skin"), "Expected skinned mesh");
            int skinIndex = node.get("skin").getAsInt();
            JsonObject mesh = array("meshes").get(node.get("mesh").getAsInt()).getAsJsonObject();
            if (mesh.has("weights")) for (JsonElement weight : mesh.getAsJsonArray("weights"))
                require(weight.getAsFloat() == 0, "Nonzero default morph weights are unsupported");
            for (JsonElement element : mesh.getAsJsonArray("primitives")) {
                require(primitives.size() < 32, "Too many mesh parts");
                JsonObject primitive = element.getAsJsonObject();
                require(!primitive.has("mode") || primitive.get("mode").getAsInt() == 4, "Expected triangles");
                JsonObject attributes = primitive.getAsJsonObject("attributes");
                float[] positions = attribute(attributes, "POSITION", "VEC3", 5126);
                float[] normals = attribute(attributes, "NORMAL", "VEC3", 5126);
                float[] uv = attribute(attributes, "TEXCOORD_0", "VEC2", 5126);
                float[] joints = attribute(attributes, "JOINTS_0", "VEC4", 5121, 5123);
                float[] weights = attribute(attributes, "WEIGHTS_0", "VEC4", 5126);
                float[] indices = accessor(primitive.get("indices").getAsInt(), "SCALAR", 5121, 5123, 5125);
                int[] orderIndices = new int[indices.length];
                for (int i = 0; i < orderIndices.length; i++) orderIndices[i] = (int) indices[i];
                primitives.add(new RawPrimitive(skinIndex, positions, normals, uv, joints, weights, orderIndices));
            }
        }
        require(!primitives.isEmpty(), "Empty model");
        int neck = profile == null ? findNode(byName, "bip_neck", null) : findNode(byName, profile.bone("neck"), null);
        int head = profile == null ? findNode(byName, "bip_head", "bip_head_06") : findNode(byName, profile.bone("head"), null);
        int hand = profile == null ? findNode(byName, "bip_hand_R", "bip_hand_R_031") : findNode(byName, profile.bone("hand.R"), null);
        int upperArmR = profile == null ? findNode(byName, "bip_upperArm_R", "bip_upperArm_R_042") : findNode(byName, profile.bone("upperArm.R"), null);
        int upperArmL = profile == null ? findNode(byName, "bip_upperArm_L", "bip_upperArm_L_028") : findNode(byName, profile.bone("upperArm.L"), null);
        int lowerArmR = profile == null ? findNode(byName, "bip_lowerArm_R", "bip_lowerArm_R_044") : findNode(byName, profile.bone("forearm.R"), null);
        int lowerArmL = profile == null ? findNode(byName, "bip_lowerArm_L", "bip_lowerArm_L_027") : findNode(byName, profile.bone("forearm.L"), null);
        int handLeft = profile == null ? findNode(byName, "bip_hand_L", "bip_hand_L_026") : findNode(byName, profile.bone("hand.L"), null);
        // Milestone D locomotion joints (may be absent from simplified fixtures; -1 is valid).
        int hipR = profile == null ? findNode(byName, "bip_hip_R", null) : findNode(byName, profile.bone("thigh.R"), null);
        int hipL = profile == null ? findNode(byName, "bip_hip_L", null) : findNode(byName, profile.bone("thigh.L"), null);
        int kneeR = profile == null ? findNode(byName, "bip_knee_R", null) : findNode(byName, profile.bone("shin.R"), null);
        int kneeL = profile == null ? findNode(byName, "bip_knee_L", null) : findNode(byName, profile.bone("shin.L"), null);
        int spine3 = profile == null ? findNode(byName, "bip_spine_3", null) : findNode(byName, profile.bone("spine"), null);
        int footR = profile == null ? findNode(byName, "bip_foot_R", null) : findNode(byName, profile.bone("foot.R"), null), footL = profile == null ? findNode(byName, "bip_foot_L", null) : findNode(byName, profile.bone("foot.L"), null);
        int tail1 = findNode(byName, "tail1", null);
        int tail2 = findNode(byName, "tail2", null);
        int tail3 = findNode(byName, "tail3", null);
        int ear1R = findNode(byName, "ear_1_R", null);
        int ear2R = findNode(byName, "ear_2_R", null);
        int ear1L = findNode(byName, "ear_1_L", null);
        int ear2L = findNode(byName, "ear_2_L", null);
        int hair1R = findNode(byName, "hair_1_R", null);
        int hair2R = findNode(byName, "hair_2_R", null);
        int hair1L = findNode(byName, "hair_1_L", null);
        int hair2L = findNode(byName, "hair_2_L", null);
        int[] orderArray = order.stream().mapToInt(Integer::intValue).toArray();
        return new Rig(List.copyOf(primitives), List.copyOf(skins), orderArray, parents, List.copyOf(rest),
                neutralOv, gripOv, neck, head, hand, upperArmR, upperArmL, lowerArmR, lowerArmL, handLeft,
                hipR, hipL, kneeR, kneeL, spine3, footR, footL,
                tail1, tail2, tail3,
                ear1R, ear2R, ear1L, ear2L,
                hair1R, hair2R, hair1L, hair2L);
    }

    private void visitOrder(JsonObject sceneObject, int[] parents, List<Integer> order) {
        for (JsonElement root : sceneObject.getAsJsonArray("nodes")) visitOrderNode(root.getAsInt(), parents, order);
    }

    private void visitOrderNode(int index, int[] parents, List<Integer> order) {
        order.add(index);
        JsonObject node = node(index);
        if (node.has("children")) for (JsonElement child : node.getAsJsonArray("children")) {
            int childIndex = child.getAsInt();
            parents[childIndex] = index;
            visitOrderNode(childIndex, parents, order);
        }
    }

    private Matrix4f restLocalFor(int index) throws IOException {
        JsonObject node = node(index);
        if (node.has("matrix")) return matrix(numbers(node.getAsJsonArray("matrix"), 16), 0);
        float[] q = node.has("rotation") ? numbers(node.getAsJsonArray("rotation"), 4) : new float[]{0, 0, 0, 1};
        float x = q[0], y = q[1], z = q[2], w = q[3];
        require(Math.abs(x * x + y * y + z * z + w * w - 1) < 0.001, "Invalid rotation");
        Matrix4f local = matrix(new float[]{1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w), 0,
                2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w), 0,
                2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y), 0, 0, 0, 0, 1}, 0);
        if (node.has("translation")) {
            float[] t = numbers(node.getAsJsonArray("translation"), 3);
            local.m30 = t[0];
            local.m31 = t[1];
            local.m32 = t[2];
        }
        if (node.has("scale")) {
            float[] s = numbers(node.getAsJsonArray("scale"), 3);
            local.scale(new Vector3f(s[0], s[1], s[2]));
        }
        return local;
    }

    private static int findNode(Map<String, Integer> byName, String name, String converted) {
        Integer found = byName.get(name);
        if (found == null && converted != null) found = byName.get(converted);
        return found == null ? -1 : found;
    }

    private record SkinResult(List<Part> parts, Matrix4f paw, Matrix4f toPlayer) { }

    private SkinResult skin(Map<String, GlaceonPose.NodePose> pose) throws IOException {
        Matrix4f[] world = new Matrix4f[array("nodes").size()];
        JsonObject sceneObject = array("scenes").get(document.has("scene") ? document.get("scene").getAsInt() : 0).getAsJsonObject();
        for (JsonElement root : sceneObject.getAsJsonArray("nodes")) visit(root.getAsInt(), new Matrix4f(), world, pose);

        List<Part> loaded = new ArrayList<>();
        int totalIndices = 0;
        int totalVertices = 0;
        for (int nodeIndex = 0; nodeIndex < world.length; nodeIndex++) {
            JsonObject node = node(nodeIndex);
            if (world[nodeIndex] == null || !node.has("mesh")) continue;
            require(node.has("skin"), "Expected skinned mesh");
            JsonObject skin = array("skins").get(node.get("skin").getAsInt()).getAsJsonObject();
            JsonArray joints = skin.getAsJsonArray("joints");
            float[] inverse = accessor(skin.get("inverseBindMatrices").getAsInt(), "MAT4", 5126);
            require(inverse.length == joints.size() * 16, "Bind matrix count mismatch");
            Matrix4f[] matrices = new Matrix4f[joints.size()];
            for (int j = 0; j < matrices.length; j++) {
                Matrix4f joint = world[joints.get(j).getAsInt()];
                require(joint != null, "Joint outside scene");
                matrices[j] = Matrix4f.mul(joint, matrix(inverse, j * 16), null);
            }
            JsonObject mesh = array("meshes").get(node.get("mesh").getAsInt()).getAsJsonObject();
            if (mesh.has("weights")) for (JsonElement weight : mesh.getAsJsonArray("weights"))
                require(weight.getAsFloat() == 0, "Nonzero default morph weights are unsupported");
            for (JsonElement element : mesh.getAsJsonArray("primitives")) {
                require(loaded.size() < 32, "Too many mesh parts");
                JsonObject primitive = element.getAsJsonObject();
                require(!primitive.has("mode") || primitive.get("mode").getAsInt() == 4, "Expected triangles");
                JsonObject attributes = primitive.getAsJsonObject("attributes");
                float[] positions = attribute(attributes, "POSITION", "VEC3", 5126);
                float[] normals = attribute(attributes, "NORMAL", "VEC3", 5126);
                float[] uv = attribute(attributes, "TEXCOORD_0", "VEC2", 5126);
                float[] jointIds = attribute(attributes, "JOINTS_0", "VEC4", 5121, 5123);
                float[] weights = attribute(attributes, "WEIGHTS_0", "VEC4", 5126);
                int count = positions.length / 3;
                totalVertices += count;
                require(totalVertices <= 100_000, "Too many vertices");
                require(normals.length == count * 3 && uv.length == count * 2
                        && jointIds.length == count * 4 && weights.length == count * 4, "Attribute count mismatch");
                float[] indices = accessor(primitive.get("indices").getAsInt(), "SCALAR", 5121, 5123, 5125);
                totalIndices += indices.length;
                require(indices.length % 3 == 0 && totalIndices <= 300_000, "Invalid triangle count");
                int[] order = new int[indices.length];
                for (int i = 0; i < order.length; i++) {
                    require(indices[i] >= 0 && indices[i] < count, "Index outside mesh");
                    order[i] = (int) indices[i];
                }
                float[] vertices = new float[count * 8];
                for (int v = 0; v < count; v++) {
                    Matrix4f blended = new Matrix4f();
                    blended.setZero();
                    float sum = 0;
                    for (int k = 0; k < 4; k++) {
                        int joint = (int) jointIds[v * 4 + k];
                        float weight = weights[v * 4 + k];
                        require(joint < matrices.length && weight >= 0, "Invalid joint influence");
                        sum += weight;
                        float[] values = new float[16];
                        matrices[joint].store(FloatBuffer.wrap(values));
                        for (int a = 0; a < 16; a++) values[a] *= weight;
                        Matrix4f.add(blended, matrix(values, 0), blended);
                    }
                    require(Math.abs(sum - 1) < 0.0001, "Joint weights must sum to one");
                    Vector4f position = Matrix4f.transform(blended,
                            new Vector4f(positions[v*3], positions[v*3+1], positions[v*3+2], 1), null);
                    Matrix4f normalMatrix = Matrix4f.invert(blended, null);
                    require(normalMatrix != null, "Singular skin transform");
                    normalMatrix.transpose();
                    Vector4f normal = Matrix4f.transform(normalMatrix,
                            new Vector4f(normals[v*3], normals[v*3+1], normals[v*3+2], 0), null);
                    float length = (float) Math.sqrt(normal.x*normal.x + normal.y*normal.y + normal.z*normal.z);
                    require(length > 0 && Float.isFinite(length), "Invalid normal");
                    int o = v * 8;
                    vertices[o] = position.x; vertices[o+1] = position.y; vertices[o+2] = position.z;
                    vertices[o+3] = uv[v*2]; vertices[o+4] = uv[v*2+1];
                    vertices[o+5] = normal.x/length; vertices[o+6] = normal.y/length; vertices[o+7] = normal.z/length;
                }
                JsonObject material = array("materials").get(primitive.get("material").getAsInt()).getAsJsonObject();
                require(!material.has("alphaMode") || material.get("alphaMode").getAsString().equals("OPAQUE"), "Expected opaque material");
                int texture = material.getAsJsonObject("pbrMetallicRoughness").getAsJsonObject("baseColorTexture").get("index").getAsInt();
                int image = array("textures").get(texture).getAsJsonObject().get("source").getAsInt();
                loaded.add(new Part(vertices, order, image(array("images").get(image).getAsJsonObject().get("uri").getAsString())));
            }
        }
        require(!loaded.isEmpty(), "Empty model");
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (Part part : loaded) for (int i = 1; i < part.vertices.length; i += 8) {
            minY = Math.min(minY, part.vertices[i]); maxY = Math.max(maxY, part.vertices[i]);
        }
        require(Float.isFinite(minY) && Float.isFinite(maxY) && maxY - minY > 0.01f, "Invalid model bounds");
        Matrix4f pelvis = joint(world, "bip_pelvis", "bip_pelvis_01");
        float upperBody = Math.abs(joint(world, "bip_head", "bip_head_06").m31 - pelvis.m31);
        require(upperBody > 0 && maxY - minY < upperBody * 8,
                "Mesh and skeleton scales disagree; use a corrected export (geometry height "
                        + (maxY-minY) + ", pelvis-to-head distance " + upperBody + ")");
        float scale = 1.8f / 0.9375f / (maxY - minY);
        Matrix4f toPlayer = new Matrix4f();
        toPlayer.m00 = scale; toPlayer.m11 = -scale; toPlayer.m22 = -scale;
        toPlayer.m30 = -pelvis.m30 * scale;
        toPlayer.m31 = GROUND_Y + minY * scale;
        toPlayer.m32 = pelvis.m32 * scale;
        for (Part part : loaded) for (int i = 0; i < part.vertices.length; i += 8) {
            float[] v = part.vertices;
            v[i] = v[i]*scale + toPlayer.m30;
            v[i+1] = -v[i+1]*scale + toPlayer.m31;
            v[i+2] = -v[i+2]*scale + toPlayer.m32;
            v[i+6] = -v[i+6]; v[i+7] = -v[i+7];
            require(Float.isFinite(v[i]) && Float.isFinite(v[i+1]) && Float.isFinite(v[i+2]), "Nonfinite vertex");
        }
        Matrix4f hand = new Matrix4f(joint(world, "bip_hand_R", "bip_hand_R_031"));
        hand.translate(new Vector3f(0, 0.55f, 0));
        Matrix4f pawMatrix = Matrix4f.mul(toPlayer, hand, null);
        // Items keep their normal game size, independently of the imported skeleton's scale.
        normalizeBasis(pawMatrix);
        return new SkinResult(List.copyOf(loaded), pawMatrix, new Matrix4f(toPlayer));
    }

    private void visit(int index, Matrix4f parent, Matrix4f[] world, Map<String, GlaceonPose.NodePose> pose) throws IOException {
        require(world[index] == null, "Cyclic or shared scene node");
        JsonObject node = node(index);
        Matrix4f local;
        GlaceonPose.NodePose override = null;
        if (node.has("name")) override = pose.get(node.get("name").getAsString());
        if (node.has("matrix") && override == null) local = matrix(numbers(node.getAsJsonArray("matrix"), 16), 0);
        else {
            float[] q;
            float[] t = null;
            if (override != null) {
                q = override.rotation().clone();
                t = override.translation().clone();
            } else {
                q = node.has("rotation") ? numbers(node.getAsJsonArray("rotation"), 4) : new float[]{0,0,0,1};
                if (node.has("translation")) t = numbers(node.getAsJsonArray("translation"), 3);
            }
            float x=q[0], y=q[1], z=q[2], w=q[3];
            require(Math.abs(x*x+y*y+z*z+w*w-1) < 0.001, "Invalid rotation");
            local = matrix(new float[]{1-2*(y*y+z*z),2*(x*y+z*w),2*(x*z-y*w),0,
                    2*(x*y-z*w),1-2*(x*x+z*z),2*(y*z+x*w),0,
                    2*(x*z+y*w),2*(y*z-x*w),1-2*(x*x+y*y),0,0,0,0,1}, 0);
            if (t != null) {
                local.m30=t[0]; local.m31=t[1]; local.m32=t[2];
            }
            if (override == null && node.has("scale")) {
                float[] s = numbers(node.getAsJsonArray("scale"), 3);
                local.scale(new Vector3f(s[0], s[1], s[2]));
            } else if (override != null && node.has("scale")) {
                float[] s = numbers(node.getAsJsonArray("scale"), 3);
                local.scale(new Vector3f(s[0], s[1], s[2]));
            }
        }
        world[index] = Matrix4f.mul(parent, local, null);
        if (node.has("children")) for (JsonElement child : node.getAsJsonArray("children")) visit(child.getAsInt(), world[index], world, pose);
    }

    private Matrix4f joint(Matrix4f[] world, String name, String convertedName) throws IOException {
        for (int i=0; i<world.length; i++) if (node(i).has("name") && (node(i).get("name").getAsString().equals(name)
                || node(i).get("name").getAsString().equals(convertedName))) {
            require(world[i] != null, "Joint outside scene"); return world[i];
        }
        throw new IOException("Missing joint " + name);
    }

    private float[] attribute(JsonObject attributes, String name, String type, int... components) throws IOException {
        return accessor(attributes.get(name).getAsInt(), type, components);
    }

    private float[] accessor(int index, String type, int... components) throws IOException {
        JsonObject a = array("accessors").get(index).getAsJsonObject();
        int component = a.get("componentType").getAsInt();
        require(a.get("type").getAsString().equals(type) && java.util.Arrays.stream(components).anyMatch(c -> c == component)
                && !a.has("sparse") && (!a.has("normalized") || !a.get("normalized").getAsBoolean()), "Unsupported accessor");
        int width = switch(type) {case "SCALAR" -> 1; case "VEC2" -> 2; case "VEC3" -> 3; case "VEC4" -> 4; case "MAT4" -> 16; default -> throw new IOException("Unsupported accessor type");};
        int count = a.get("count").getAsInt(), size = component == 5121 ? 1 : component == 5123 ? 2 : 4;
        require(count > 0 && count <= 300_000, "Invalid accessor count");
        JsonObject view = array("bufferViews").get(a.get("bufferView").getAsInt()).getAsJsonObject();
        int offset = integer(view, "byteOffset", 0), length = view.get("byteLength").getAsInt();
        int start = integer(a, "byteOffset", 0), stride = integer(view, "byteStride", width * size);
        require(view.get("buffer").getAsInt() == 0 && offset >= 0 && length >= 0 && start >= 0 && stride >= width*size
                && (long)offset + length <= buffer.limit() && (long)start + (long)(count-1)*stride + width*size <= length, "Accessor outside buffer");
        float[] result = new float[count * width];
        for (int i=0; i<count; i++) for (int j=0; j<width; j++) {
            int at = offset + start + i*stride + j*size;
            float value = component == 5126 ? buffer.getFloat(at) : component == 5121 ? Byte.toUnsignedInt(buffer.get(at)) : component == 5123
                    ? Short.toUnsignedInt(buffer.getShort(at)) : Integer.toUnsignedLong(buffer.getInt(at));
            require(Float.isFinite(value), "Nonfinite accessor"); result[i*width+j] = value;
        }
        return result;
    }

    private BufferedImage image(String uri) throws IOException {
        BufferedImage cached = textureCache.get(uri);
        if (cached != null) return cached;
        Path file = localFile(uri);
        require(Files.size(file) <= 8_000_000, "Texture is too large");
        try (var stream = ImageIO.createImageInputStream(file.toFile())) {
            var readers = ImageIO.getImageReaders(stream);
            require(readers.hasNext(), "Unsupported texture");
            var reader = readers.next();
            try {
                reader.setInput(stream);
                require(reader.getWidth(0) <= 2048 && reader.getHeight(0) <= 2048, "Texture dimensions exceed prototype limits");
                texturePixels += reader.getWidth(0) * reader.getHeight(0);
                require(texturePixels <= 16_777_216, "Total textures exceed prototype limits");
                BufferedImage texture = reader.read(0);
                textureCache.put(uri, texture);
                return texture;
            } finally { reader.dispose(); }
        }
    }

    private Path localFile(String uri) throws IOException {
        Path file = directory.resolve(uri).toRealPath();
        require(file.startsWith(directory) && Files.isRegularFile(file), "Asset path outside model folder");
        return file;
    }

    private JsonArray array(String name) { return document.getAsJsonArray(name); }
    private JsonObject node(int i) { return array("nodes").get(i).getAsJsonObject(); }
    private static int integer(JsonObject o, String key, int fallback) { return o.has(key) ? o.get(key).getAsInt() : fallback; }
    private static float[] numbers(JsonArray a, int count) throws IOException {
        require(a.size() == count, "Invalid transform length");
        float[] values = new float[count];
        for (int i=0; i<count; i++) { values[i]=a.get(i).getAsFloat(); require(Float.isFinite(values[i]), "Invalid transform"); }
        return values;
    }
    private static Matrix4f matrix(float[] values, int offset) {
        Matrix4f matrix = new Matrix4f(); matrix.load(FloatBuffer.wrap(values, offset, 16)); return matrix;
    }
    /** Normalize the three basis columns in place; no allocation. */
    private static void normalizeBasis(Matrix4f m) throws IOException {
        // Columns are (m00,m01,m02), (m10,m11,m12), (m20,m21,m22).
        float length = (float) Math.sqrt(m.m00 * m.m00 + m.m01 * m.m01 + m.m02 * m.m02);
        require(length > 0 && Float.isFinite(length), "Invalid hand basis");
        m.m00 /= length; m.m01 /= length; m.m02 /= length;
        length = (float) Math.sqrt(m.m10 * m.m10 + m.m11 * m.m11 + m.m12 * m.m12);
        require(length > 0 && Float.isFinite(length), "Invalid hand basis");
        m.m10 /= length; m.m11 /= length; m.m12 /= length;
        length = (float) Math.sqrt(m.m20 * m.m20 + m.m21 * m.m21 + m.m22 * m.m22);
        require(length > 0 && Float.isFinite(length), "Invalid hand basis");
        m.m20 /= length; m.m21 /= length; m.m22 /= length;
    }
    private static void require(boolean condition, String message) throws IOException {
        if (!condition) throw new IOException(message);
    }
}
