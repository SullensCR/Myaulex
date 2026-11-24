"""Run with Blender's --background --factory-startup --disable-autoexec --python."""
import hashlib
import json
from pathlib import Path

import bpy


root = Path(__file__).resolve().parents[1]
source = root / "Assets/custom-models/glaceon-fbx"
output = root / "Assets/custom-models/glaceon-prepared"
fbx = source / "source/glaceon1933.fbx"
textures = {
    "Body_TXT": "body_RENDERED.png",
    "Face_TXT": "Face_TXT.png",
    "hat.png": "hat_rendered.png",
    "head TXT": "head_rendered.png",
    "shorts and leggings TXT": "shortnlegs_RENDERED.png",
    "Shorts_TXT": "Shorts_TXT.png",
    "Sweater": "sweater_rendered.png",
    "tail_TXT": "tail_TXT.png",
}

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.fbx(filepath=str(fbx))
for image in bpy.data.images:
    image.filepath = str(source / "textures" / textures[image.name])
    image.reload()
    assert tuple(image.size) == (1024, 1024), f"Missing texture: {image.filepath}"

bpy.context.scene.frame_set(1)
assert len([o for o in bpy.data.objects if o.type == "MESH"]) == 7
armature = next(o for o in bpy.data.objects if o.type == "ARMATURE")
assert all(name in armature.data.bones for name in ("bip_pelvis", "bip_head", "bip_hand_R"))

output.mkdir(exist_ok=True)
bpy.ops.export_scene.gltf(
    filepath=str(output / "scene.gltf"),
    export_format="GLTF_SEPARATE",
    export_animations=False,
    export_current_frame=True,
    export_rest_position_armature=False,
    export_image_format="AUTO",
    export_texture_dir="textures",
)
scene_path = output / "scene.gltf"
scene = json.loads(scene_path.read_text())
assert len(scene["meshes"]) == 7 and len(scene["images"]) == 8
assert all("baseColorTexture" in m["pbrMetallicRoughness"] for m in scene["materials"])
scene["asset"]["extras"] = {
    "author": "usernamecipher",
    "license": "CC-BY-NC-4.0",
    "source": "https://sketchfab.com/3d-models/glaceon-4a74d45e87304566a5a36deb1fe275ce",
    "original_sha256": hashlib.sha256(fbx.read_bytes()).hexdigest(),
    "preparation": f"Blender {bpy.app.version_string}, frame 1, frozen pose; original textures relinked",
}
scene_path.write_text(json.dumps(scene, indent=2) + "\n")
print(f"Prepared Glaceon: {output}")
