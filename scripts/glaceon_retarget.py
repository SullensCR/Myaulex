"""Shared offline retargeting of donor character animations onto the Glaceon rig.

Blender only (imports ``bpy``). Used by:

- scripts/prepare-walk-animation.py      one validated walking clip
- scripts/prepare-animation-clips.py     the whole Mixamo source set

The donor armature is a Mixamo "Glaceon" rig with 65 bones. The target is the
prepared glTF rig in Assets/custom-models/glaceon-prepared. The donor rest
matrices differ from the target ones, so donor clips are never used as
drop-in local transforms: the donor world rotation is reduced to a delta
against a reference orientation and that delta is applied to the target's own
neutral world orientation, solved back down the animated target parent chain.

Nothing here runs at game runtime; the runtime only reads the baked JSON.
"""

import hashlib
import json
import math
import struct
from pathlib import Path

import bpy
from mathutils import Matrix, Quaternion, Vector

ROTATION_SPACE = "absolute target-local glTF xyzw"
PELVIS_OFFSET_SPACE = "player coordinates x right, y down, z back; before model scale"

# Imported character faces glTF +Z with +Y up; Blender FBX uses Z up, -Y forward.
FBX_TO_GLTF = Matrix.Rotation(-math.pi / 2, 4, "X")


def sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def qxy(q):
    q = q.normalized()
    return [round(q.x, 8), round(q.y, 8), round(q.z, 8), round(q.w, 8)]


def from_xy(a):
    return Quaternion((a[3], a[0], a[1], a[2])).normalized()


class Policy:
    """Per-clip conversion policy.

    drive     'distance' advances the clip with travelled blocks (locomotion
              cycles), 'time' advances it with elapsed seconds (idle, one shots).
    loop      the clip is a repeating cycle.
    arm       reference orientation for the arm chain: 'mean' (cycle mean donor
              orientation, keeps the already-lowered target arms), 'rest' (donor
              rest pose, keeps the full authored motion) or 'first'.
    ground    'follow' drops the body so the lowest sole reaches the neutral
              floor every frame (glued feet), 'arc' keeps the first frame on the
              floor and preserves the donor's vertical arc (airborne takes),
              'none' keeps the donor height.
    travel    'forward' reconstructs contact travel along +Z only (validated
              walking pipeline), 'path' uses the measured horizontal travel
              vector (strafe, backpedal and other sideways clips).
    contact   fit the body to the planted support foot.
    """

    def __init__(self, name, source, drive="distance", loop=True, arm="mean",
                 ground="follow", travel="forward", contact=True,
                 category="locomotion", description=""):
        self.name = name
        self.source = source
        self.drive = drive
        self.loop = loop
        self.arm = arm
        self.ground = ground
        self.travel = travel
        self.contact = contact
        self.category = category
        self.description = description

    @property
    def kind(self):
        return "cycle" if self.loop else "oneshot"


class Target:
    """The prepared Glaceon glTF rig plus the animation rig profile."""

    def __init__(self, root):
        self.root = Path(root)
        self.profile_path = self.root / "Assets/custom-models/glaceon-prepared/animation-profile.json"
        self.scene_path = self.root / "Assets/custom-models/glaceon-prepared/scene.gltf"
        self.profile = json.loads(self.profile_path.read_text())
        self.scene = json.loads(self.scene_path.read_text())
        self.nodes = self.scene["nodes"]
        self.parents = {c: i for i, n in enumerate(self.nodes) for c in n.get("children", [])}
        self.by_name = {n.get("name"): i for i, n in enumerate(self.nodes)}
        self.roles = dict(self.profile["roles"])
        for role, bone in {
            "spine0": "bip_spine_0", "spine1": "bip_spine_1", "spine2": "bip_spine_2",
            "toe.R": "bip_toe_R", "toe.L": "bip_toe_L",
            "shoulder.R": "bip_collar_R", "shoulder.L": "bip_collar_L",
        }.items():
            assert role in self.roles and self.roles[role] == bone, role
        for side in "RL":
            for digit in ("thumb", "index", "middle", "ring"):
                for joint in range(2):
                    key = "finger.%s.%d.%s" % (digit, joint, side)
                    assert key in self.roles, key
        missing = [n for n in self.roles.values() if n not in self.by_name]
        assert not missing, missing
        self.role_for_node = {self.by_name[n]: r for r, n in self.roles.items()}
        self.local_m = self._local_matrices()
        self.base_world = self._world_matrices()
        self.profile_scale = self.profile["scale"]
        self.external_scale = self.profile_scale * 0.9375
        self.feet = {"R": [], "L": []}
        self.vertices = []
        self._load_geometry()
        self.height, self.ground = self._neutral_height()

    def _local_matrices(self):
        out = []
        for n in self.nodes:
            assert "matrix" not in n, n.get("name")
            t = n.get("translation", [0, 0, 0])
            r = n.get("rotation", [0, 0, 0, 1])
            s = n.get("scale", [1, 1, 1])
            if n.get("name") in self.profile["stance"]["neutral"]:
                entry = self.profile["stance"]["neutral"][n["name"]]
                t = entry["translation"]
                r = entry["rotation"]
            out.append(Matrix.Translation(Vector(t)) @ from_xy(r).to_matrix().to_4x4()
                       @ Matrix.Diagonal(Vector((*s, 1))))
        return out

    def _world_matrices(self):
        cache = {}

        def build(i):
            if i not in cache:
                parent = build(self.parents[i]) if i in self.parents else Matrix.Identity(4)
                cache[i] = parent @ self.local_m[i]
            return cache[i]

        return {i: build(i) for i in range(len(self.nodes))}

    def _accessor(self, index):
        binary = (self.scene_path.parent / self.scene["buffers"][0]["uri"]).read_bytes()
        a = self.scene["accessors"][index]
        view = self.scene["bufferViews"][a["bufferView"]]
        fmt = {5126: "f", 5123: "H", 5121: "B"}[a["componentType"]]
        width = {"SCALAR": 1, "VEC3": 3, "VEC4": 4, "MAT4": 16}[a["type"]]
        size = struct.calcsize("<" + fmt * width)
        stride = view.get("byteStride", size)
        start = view.get("byteOffset", 0) + a.get("byteOffset", 0)
        return [struct.unpack_from("<" + fmt * width, binary, start + i * stride)
                for i in range(a["count"])]

    def _load_geometry(self):
        skin = self.scene["skins"][0]
        self.joints = skin["joints"]
        self.inverse_bind = [Matrix([v[i::4] for i in range(4)])
                             for v in self._accessor(skin["inverseBindMatrices"])]
        for mesh in self.scene["meshes"]:
            for primitive in mesh["primitives"]:
                attrs = primitive["attributes"]
                positions = self._accessor(attrs["POSITION"])
                ids = self._accessor(attrs["JOINTS_0"])
                weights = self._accessor(attrs["WEIGHTS_0"])
                for position, joint_ids, joint_weights in zip(positions, ids, weights):
                    item = (Vector((*position, 1)), joint_ids, joint_weights)
                    self.vertices.append(item)
                    for side in "RL":
                        weight = sum(w for j, w in zip(joint_ids, joint_weights)
                                     if self.nodes[self.joints[j]].get("name")
                                     in ("bip_foot_" + side, "bip_toe_" + side, "bip_toe_" + side + "_end"))
                        if weight >= 0.5:
                            self.feet[side].append(item)
        assert all(self.feet.values())

    def skin_matrices(self, world):
        return [world[j] @ inv for j, inv in zip(self.joints, self.inverse_bind)]

    def skin_y(self, item, matrices):
        v, ids, weights = item
        return sum((matrices[j] @ v).y * w for j, w in zip(ids, weights) if w)

    def _neutral_height(self):
        matrices = self.skin_matrices(self.base_world)
        y = [self.skin_y(v, matrices) for v in self.vertices]
        height = max(y) - min(y)
        assert height > 1
        return height, min(y)


class Donor:
    """One imported Mixamo armature action."""

    def __init__(self, path):
        self.path = Path(path)
        bpy.ops.wm.read_factory_settings(use_empty=True)
        bpy.ops.import_scene.fbx(filepath=str(self.path), use_anim=True)
        self.armature = next(o for o in bpy.data.objects if o.type == "ARMATURE")
        self.action = self.armature.animation_data.action
        self.first, self.last = (int(v) for v in self.action.frame_range)
        assert self.first == 1 and self.last > self.first
        self.count = self.last - self.first

    def sample(self, roles):
        """Collect donor world orientations, root travel and pelvis motion."""
        arm = self.armature
        raw = []
        roots = []
        pelvis = []
        local = {n: [] for n in arm.pose.bones.keys()}
        for frame in range(self.first, self.last + 1):
            bpy.context.scene.frame_set(frame)
            objrot = arm.matrix_world.to_quaternion().normalized()
            raw.append({n: (FBX_TO_GLTF.to_quaternion() @ objrot
                            @ arm.pose.bones[n].matrix.to_quaternion()).normalized()
                        for n in roles.values()})
            roots.append(FBX_TO_GLTF.to_3x3() @ arm.matrix_world.translation)
            pelvis.append(arm.pose.bones["bip_pelvis"].matrix.translation.copy())
            for name in local:
                local[name].append(arm.pose.bones[name].matrix_basis.to_quaternion().normalized())
        self.local_rotations = local
        return raw, roots, pelvis

    def rest_orientations(self, roles):
        arm = self.armature
        bpy.context.scene.frame_set(self.first)
        initial = arm.matrix_world.to_quaternion().normalized()
        return {n: (FBX_TO_GLTF.to_quaternion() @ initial
                    @ arm.data.bones[n].matrix_local.to_quaternion()).normalized()
                for n in roles.values()}


def arm_roles(roles):
    prefixes = ("upperArm", "forearm", "hand", "shoulder", "finger.")
    return {n for r, n in roles.items() if r.startswith(prefixes)}


def convert(target, policy, source_root=None):
    """Convert one donor clip into runtime clip data plus diagnostics."""
    source_root = Path(source_root or (target.root / "Assets/animations/mixamo"))
    source = source_root / policy.source
    donor = Donor(source)
    roles = target.roles
    raw, roots, pelvis = donor.sample(roles)
    rest = donor.rest_orientations(roles)

    count = donor.count
    fps = 30
    unit = 1.8 / 0.9375 / target.height

    # Arm reference orientation: the donor rest, the cycle mean, or the first frame.
    names = arm_roles(roles)
    if policy.arm == "mean":
        for name in names:
            anchor = raw[0][name]
            accum = Vector((0, 0, 0, 0))
            for pose in raw[:-1]:
                q = pose[name].copy()
                if q.dot(anchor) < 0:
                    q.negate()
                accum += Vector(q)
            rest[name] = Quaternion(accum).normalized()
    elif policy.arm == "first":
        for name in names:
            rest[name] = raw[0][name].copy()
    elif policy.arm != "rest":
        raise ValueError("Unknown arm anchor: " + policy.arm)

    travel = roots[-1] - roots[0]
    residual = [roots[i] - roots[0] - travel * (i / count) for i in range(count + 1)]
    mean = sum(residual[:-1], Vector()) / count
    cycle_distance = math.hypot(travel.x, travel.z) * unit * target.profile_scale * 0.9375

    frames = []
    foot_positions = {"R": [], "L": []}
    sole_minima = {"R": [], "L": []}
    head_world = []
    limb_metrics = {s: {"kneeBendDegrees": [], "upperArmDownDot": []} for s in "RL"}
    for k in range(count + 1):
        mats = [m.copy() for m in target.local_m]
        world = {}

        def solve(i):
            if i in world:
                return world[i]
            parent = solve(target.parents[i]) if i in target.parents else Matrix.Identity(4)
            if i in target.role_for_node:
                role = target.role_for_node[i]
                name = roles[role]
                delta = raw[k][name] @ rest[name].inverted()
                desired = (delta @ target.base_world[i].to_quaternion()).normalized()
                q = (parent.to_quaternion().inverted() @ desired).normalized()
                t = target.local_m[i].translation
                s = target.local_m[i].to_scale()
                mats[i] = Matrix.Translation(t) @ q.to_matrix().to_4x4() @ Matrix.Diagonal(Vector((*s, 1)))
            world[i] = parent @ mats[i]
            return world[i]

        for i in range(len(target.nodes)):
            solve(i)
        head_world.append(world[target.by_name["bip_head"]].to_quaternion().normalized())
        offset = residual[k] - mean
        offset.x = 0
        offset.z = 0
        off = [offset.x * unit, -offset.y * unit, -offset.z * unit]
        rotations = {r: qxy(mats[target.by_name[n]].to_quaternion()) for r, n in roles.items()}
        posed = target.skin_matrices(world)
        for side in "RL":
            sole_minima[side].append(
                (min(target.skin_y(v, posed) for v in target.feet[side]) + offset.y - target.ground)
                * unit * target.profile_scale * 0.9375)
            p = world[target.by_name["bip_toe_" + side]].translation + offset
            foot_positions[side].append([
                round(p.x * unit * target.profile_scale * 0.9375, 6),
                round(p.y * unit * target.profile_scale * 0.9375, 6),
                round(p.z * unit * target.profile_scale * 0.9375, 6),
            ])
            hip = world[target.by_name["bip_hip_" + side]].translation
            knee = world[target.by_name["bip_knee_" + side]].translation
            foot = world[target.by_name["bip_foot_" + side]].translation
            shoulder = world[target.by_name["bip_upperArm_" + side]].translation
            elbow = world[target.by_name["bip_lowerArm_" + side]].translation
            limb_metrics[side]["kneeBendDegrees"].append(
                math.degrees((knee - hip).angle(foot - knee)))
            limb_metrics[side]["upperArmDownDot"].append(
                (elbow - shoulder).normalized().dot(Vector((0, -1, 0))))
        frames.append({"rotations": rotations, "pelvisOffset": [round(v, 8) for v in off]})

    # Contact fit: align the body with the planted support foot. The contact
    # windows are measured on the un-dropped foot positions, exactly like the
    # validated walking pipeline.
    step = Vector((0, 0, 0))
    if policy.contact and cycle_distance > 1e-6:
        if policy.travel == "forward":
            step = Vector((0, 0, cycle_distance / count))
        elif policy.travel == "path":
            step = Vector((travel.x, 0, travel.z)) * unit * target.external_scale / count
        else:
            raise ValueError("Unknown travel policy: " + policy.travel)
    contact_core = {"R": [], "L": []}
    correction = [Vector((0, 0, 0)) for _ in range(count)]
    calibration = target.profile.get("walkCalibration", {})
    contact_speed = calibration.get("contactSpeedBlocksPerSecond", 1.2)
    contact_height = calibration.get("contactHeightRangeBlocks", 0.06)
    contact_ease = calibration.get("contactEaseFrames", 3)
    if policy.contact and cycle_distance > 1e-6:
        for side, positions in foot_positions.items():
            height_min = min(p[1] for p in positions[:-1])
            speeds = []
            for k in range(count):
                d = Vector(positions[k + 1]) - Vector(positions[k])
                d += step
                speeds.append(d.length * fps)
            valid = [speeds[k] <= contact_speed and positions[k][1] <= height_min + contact_height
                     for k in range(count)]
            starts = [k for k in range(count) if valid[k] and not valid[(k - 1) % count]]
            windows = []
            for start in starts:
                indices = []
                k = start
                while valid[k % count] and len(indices) < count:
                    indices.append(k)
                    k += 1
                if len(indices) < 4:
                    continue
                world_positions = [Vector(positions[k % count]) + step * k for k in indices]
                anchor = sum(world_positions, Vector()) / len(world_positions)
                core = []
                for j, k in enumerate(indices):
                    weight = min(1, j / contact_ease, (len(indices) - 1 - j) / contact_ease)
                    weight = weight * weight * (3 - 2 * weight)
                    delta = anchor - world_positions[j]
                    delta.y = 0
                    correction[k % count] += delta * weight
                    if weight >= 0.999:
                        core.append(k % count)
                windows.append(core)
            contact_core[side] = windows

    # Ground policy: how the body height follows the feet.
    lowest = [min(sole_minima[side][k] for side in "RL") for k in range(count + 1)]
    for k, frame in enumerate(frames):
        if policy.ground == "follow":
            drop = lowest[k]
        elif policy.ground == "arc":
            # Airborne takes keep the donor's vertical arc; only the first frame
            # is pulled onto the neutral floor.
            drop = lowest[0]
        elif policy.ground == "none":
            drop = 0.0
        else:
            raise ValueError("Unknown ground policy: " + policy.ground)
        delta = correction[k % count]
        frame["pelvisOffset"][0] += delta.x / target.external_scale
        frame["pelvisOffset"][1] += drop / target.external_scale
        frame["pelvisOffset"][2] -= delta.z / target.external_scale
        for side in "RL":
            foot_positions[side][k][0] += delta.x
            foot_positions[side][k][1] -= drop
            foot_positions[side][k][2] += delta.z
            sole_minima[side][k] -= drop

    # Diagnostics.
    seam = 0.0
    role_seams = {}
    for role in roles:
        a = from_xy(frames[0]["rotations"][role])
        b = from_xy(frames[-1]["rotations"][role])
        angle = math.degrees(a.rotation_difference(b).angle)
        role_seams[role] = round(angle, 5)
        seam = max(seam, angle)
    ranges = {}
    for role in roles:
        quats = [from_xy(frame["rotations"][role]) for frame in frames[:-1]]
        ranges[role] = round(max(math.degrees(a.rotation_difference(b).angle)
                                  for a in quats for b in quats), 5)
    source_ranges = {}
    for name, values in donor.local_rotations.items():
        if any(part in name for part in ("collar", "thumb", "index", "middle", "ring")):
            source_ranges[name] = round(max(math.degrees(a.rotation_difference(b).angle)
                                             for a in values[:-1] for b in values[:-1]), 5)
    contacts = {}
    for side, positions in foot_positions.items():
        heights = [p[1] for p in positions[:-1]]
        speeds = []
        for i in range(count):
            a = Vector(positions[i])
            b = Vector(positions[i + 1])
            b += step
            speeds.append((b - a).length * fps)
        contacts[side] = {
            "lowestFrame": heights.index(min(heights)),
            "minimumHeight": round(min(heights), 6),
            "heightRange": [round(min(heights), 6), round(max(heights), 6)],
            "worldSpeedBlocksPerSecond": [round(v, 5) for v in speeds],
            "toePositionsGltfBlocks": positions[:-1],
        }

    # Candidate contact windows use explicit exploratory thresholds; they are
    # not accepted contacts.
    candidate_windows = {}
    for side, data in contacts.items():
        valid = [data["worldSpeedBlocksPerSecond"][i] <= contact_speed
                 and data["toePositionsGltfBlocks"][i][1] <= data["minimumHeight"] + contact_height
                 for i in range(count)]
        starts = [i for i in range(count) if valid[i] and not valid[(i - 1) % count]]
        windows = []
        for start in starts:
            indices = []
            i = start
            while valid[i] and len(indices) < count:
                indices.append(i)
                i = (i + 1) % count
            windows.append({
                "startFrame": start,
                "endFrame": indices[-1],
                "wraps": indices[-1] < start,
                "intervals": len(indices),
                "accumulatedToeTravelBlocks": round(
                    sum(data["worldSpeedBlocksPerSecond"][j] / fps for j in indices), 6),
            })
        candidate_windows[side] = windows

    core_residual = {}
    for side, windows in contact_core.items():
        residuals = []
        for core in windows:
            for a, b in zip(core, core[1:]):
                advance = (b - a) % count
                d = Vector(foot_positions[side][b]) - Vector(foot_positions[side][a])
                d += step * advance
                residuals.append(math.hypot(d.x, d.z))
        core_residual[side] = max(residuals, default=0)

    source_reference = {
        "pelvisToHead": (donor.armature.data.bones["bip_head"].head_local
                         - donor.armature.data.bones["bip_pelvis"].head_local).length,
        "thighLengthR": (donor.armature.data.bones["bip_knee_R"].head_local
                         - donor.armature.data.bones["bip_hip_R"].head_local).length,
        "shinLengthR": (donor.armature.data.bones["bip_foot_R"].head_local
                        - donor.armature.data.bones["bip_knee_R"].head_local).length,
    }
    target_reference = {
        "pelvisToHead": (target.base_world[target.by_name["bip_head"]].translation
                         - target.base_world[target.by_name["bip_pelvis"]].translation).length,
        "thighLengthR": (target.base_world[target.by_name["bip_knee_R"]].translation
                         - target.base_world[target.by_name["bip_hip_R"]].translation).length,
        "shinLengthR": (target.base_world[target.by_name["bip_foot_R"]].translation
                        - target.base_world[target.by_name["bip_knee_R"]].translation).length,
    }

    clip = {
        "schema": 1,
        "fps": fps,
        "sampleCount": count,
        "durationSeconds": count / fps,
        "cycleDistance": cycle_distance if cycle_distance > 1e-6 else 1.0,
        "referenceScale": target.profile["scale"],
        "cycleDistanceUnits": "game blocks at model scale 1.24",
        "rotationSpace": ROTATION_SPACE,
        "pelvisOffsetSpace": PELVIS_OFFSET_SPACE,
        "roles": roles,
        "frames": frames[:-1],
        "contacts": contacts,
        "plantedCoreFrames": contact_core,
        "sourceSha256": sha256(source),
        "profileSha256": sha256(target.profile_path),
        "targetSceneSha256": sha256(target.scene_path),
    }
    report = {
        "clip": policy.name,
        "source": policy.source,
        "kind": policy.kind,
        "drive": policy.drive,
        "loop": policy.loop,
        "category": policy.category,
        "policy": {"arm": policy.arm, "ground": policy.ground, "travel": policy.travel,
                   "contact": policy.contact},
        "sampleCount": count,
        "durationSeconds": count / fps,
        "sourceFrames": [donor.first, donor.last],
        "sourceRootTravelGltf": list(travel),
        "sourceRestReferenceRigUnits": source_reference,
        "targetNeutralReferenceRigUnits": target_reference,
        "targetGeometryHeightRigUnits": target.height,
        "playerUnitsPerRigUnit": unit,
        "cycleDistanceBlocksAtScale1_24": cycle_distance,
        "maxLoopSeamDegrees": seam,
        "residualLoopSeamRigUnits": (residual[0] - residual[-1]).length,
        "armReference": "cycle mean donor world orientation; target effective neutral stance",
        "otherReference": "donor rest world orientation; target effective neutral stance; "
                          "solve each absolute desired world orientation through the animated "
                          "target parent chain",
        "roleTargetLocalRotationRangeDegrees": ranges,
        "roleLoopSeamDegrees": role_seams,
        "headWorldRotationRangeDegrees": max(
            math.degrees(a.rotation_difference(b).angle) for a in head_world[:-1] for b in head_world[:-1]),
        "headWorldMaxDeviationFromNeutralDegrees": max(
            math.degrees(q.rotation_difference(
                target.base_world[target.by_name["bip_head"]].to_quaternion()).angle)
            for q in head_world[:-1]),
        "sourceLocalRotationRangeDegrees": source_ranges,
        "sourcePelvisPositionRangeRigUnits": [[min(p[i] for p in pelvis), max(p[i] for p in pelvis)]
                                              for i in range(3)],
        "contactCoreMaxHorizontalStepResidualBlocks": core_residual,
        "fingerPolicy": "cycle mean donor world orientation anchored to target neutral; "
                        "runtime masks fingers for held items and actions",
        "contacts": contacts,
        "candidateWindows": candidate_windows,
        "plantedCoreFrames": contact_core,
        "contactCorrection": "periodic support-foot body XZ fit, eased at edges; skinned sole "
                             "minimum Y grounding; rotations and limb lengths unchanged",
        "candidateThresholds": {"maximumToeHeightAboveCycleMinimumBlocks": contact_height,
                                "maximumToeSpeedBlocksPerSecond": contact_speed},
        "soleHeightBlocksAboveNeutralGround": sole_minima,
        "soleMethod": "minimum skinned Y among vertices with at least 0.5 total foot/toe weight; "
                      "relative neutral mesh minimum; includes bob",
        "limbMetrics": {side: {name: [min(values), max(values)] for name, values in metrics.items()}
                        for side, metrics in limb_metrics.items()},
        "limitations": ["Measured toe positions and speed are diagnostics, not accepted foot contacts.",
                        "Body correction uses toe position as horizontal contact proxy; edge roll "
                        "and stance transitions require visual/runtime review."],
    }
    return clip, report
