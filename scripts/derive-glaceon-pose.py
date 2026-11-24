"""Derive Glaceon arm pose overrides for Milestone A from Blender 4.5.15.

Run with the task-local Blender, e.g.:
  .run/model-tools/blender-4.5.15-linux-x64/blender --background --factory-startup \
    --disable-autoexec --python scripts/derive-glaceon-pose.py

It clears the authored peace-sign pose to rest (T-pose), poses the arm chain,
exports glTF to /tmp/glaceon-pose-neutral and /tmp/glaceon-pose-grip, and
prints the arm-chain TRS overrides as Java snippets. The runtime constants in
src/main/java/myau/render/model/GlaceonPose.java are copies of that output.
Original FBX/textures are never modified.
"""
import json
from pathlib import Path

import bpy
from math import radians

root = Path(__file__).resolve().parents[1]
fbx = root / "Assets/custom-models/glaceon-fbx/source/glaceon1933.fbx"

ARM_JOINTS = [
    "bip_upperArm_R", "bip_upperArm_L",
    "bip_lowerArm_R", "bip_lowerArm_L",
    "bip_hand_R", "bip_hand_L",
    "bip_thumb_0_R", "bip_thumb_0_L", "bip_thumb_1_R", "bip_thumb_1_L",
    "bip_index_0_R", "bip_index_0_L", "bip_index_1_R", "bip_index_1_L",
    "bip_middle_0_R", "bip_middle_0_L", "bip_middle_1_R", "bip_middle_1_L",
    "bip_ring_0_R", "bip_ring_0_L", "bip_ring_1_R", "bip_ring_1_L",
]


def set_euler(pb, e):
    pb.rotation_mode = "XYZ"
    pb.rotation_euler = tuple(radians(v) for v in e)


def neutral(arm):
    for side, low_z in [("R", 18), ("L", -18)]:
        set_euler(arm.pose.bones[f"bip_upperArm_{side}"], (-82, 0, 0))
        set_euler(arm.pose.bones[f"bip_lowerArm_{side}"], (0, 0, low_z))
        # Hand roll about the finger axis (Euler Y) orients the palm/item
        # facing forward instead of sideways.
        set_euler(arm.pose.bones[f"bip_hand_{side}"], (0, 90, 0))
    for side, sign in [("R", -1), ("L", 1)]:
        set_euler(arm.pose.bones[f"bip_index_0_{side}"], (sign * 10, 0, 0))
        set_euler(arm.pose.bones[f"bip_index_1_{side}"], (sign * 12, 0, 0))
        set_euler(arm.pose.bones[f"bip_middle_0_{side}"], (sign * 12, 0, 0))
        set_euler(arm.pose.bones[f"bip_middle_1_{side}"], (sign * 12, 0, 0))
        set_euler(arm.pose.bones[f"bip_ring_0_{side}"], (sign * 14, 0, 0))
        set_euler(arm.pose.bones[f"bip_ring_1_{side}"], (sign * 14, 0, 0))
        set_euler(arm.pose.bones[f"bip_thumb_0_{side}"], (0, 0, 0))
        set_euler(arm.pose.bones[f"bip_thumb_1_{side}"], (0, 0, 0))


def grip(arm):
    neutral(arm)
    side = "R"
    set_euler(arm.pose.bones[f"bip_thumb_0_{side}"], (42, 0, 0))
    set_euler(arm.pose.bones[f"bip_thumb_1_{side}"], (38, 0, 0))
    set_euler(arm.pose.bones[f"bip_index_0_{side}"], (-48, 0, 0))
    set_euler(arm.pose.bones[f"bip_index_1_{side}"], (-58, 0, 0))
    set_euler(arm.pose.bones[f"bip_middle_0_{side}"], (-52, 0, 0))
    set_euler(arm.pose.bones[f"bip_middle_1_{side}"], (-62, 0, 0))
    set_euler(arm.pose.bones[f"bip_ring_0_{side}"], (-58, 0, 0))
    set_euler(arm.pose.bones[f"bip_ring_1_{side}"], (-68, 0, 0))


def export_pose(out_path, pose_fn):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.fbx(filepath=str(fbx))
    bpy.context.scene.frame_set(1)
    arm = next(o for o in bpy.data.objects if o.type == "ARMATURE")
    for pb in arm.pose.bones:
        pb.rotation_mode = "QUATERNION"
        pb.rotation_quaternion = (1, 0, 0, 0)
        pb.location = (0, 0, 0)
        pb.scale = (1, 1, 1)
    pose_fn(arm)
    bpy.context.view_layer.update()
    out = Path(out_path)
    out.mkdir(parents=True, exist_ok=True)
    bpy.ops.export_scene.gltf(filepath=str(out / "scene.gltf"), export_format="GLTF_SEPARATE",
        export_animations=False, export_current_frame=True, export_rest_position_armature=False,
        export_image_format="AUTO", export_texture_dir="textures")


def main():
    export_pose("/tmp/glaceon-pose-neutral", neutral)
    export_pose("/tmp/glaceon-pose-grip", grip)
    for label in ["neutral", "grip"]:
        scene = json.loads(Path(f"/tmp/glaceon-pose-{label}/scene.gltf").read_text())
        by_name = {n.get("name"): n for n in scene["nodes"]}
        print(f"=== {label} ===")
        for name in ARM_JOINTS:
            n = by_name[name]
            print(f"{name} trans={n.get('translation')} rot={n.get('rotation')}")


main()
