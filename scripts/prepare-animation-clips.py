"""Bake every Mixamo source clip onto the prepared Glaceon rig.

    blender -b --factory-startup --python scripts/prepare-animation-clips.py

Reads the donor armatures in Assets/animations/mixamo and writes one runtime
clip per source into Assets/animations/prepared. The shared conversion lives in
scripts/glaceon_retarget.py; scripts/prepare-walk-animation.py uses the same
module for the validated walking clip.

The runtime never parses FBX. Each clip is baked once, offline, and the game
only reads the resulting JSON.
"""

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

import glaceon_retarget as gr

OUTPUT_DIR = ROOT / "Assets/animations/prepared"
REPORT_DIR = ROOT / ".run/mixamo-clip-bake"

POLICIES = [
    gr.Policy("idle", "Idle.fbx", drive="time", loop=True, contact=False,
              category="idle", description="Relaxed standing base"),
    gr.Policy("crouch-idle", "Crouch Idle.fbx", drive="time", loop=True, contact=False,
              category="idle", description="Sneak stance hold"),
    gr.Policy("walk", "Walking.fbx", drive="distance", loop=True,
              travel="forward", category="locomotion", description="Forward walk cycle"),
    gr.Policy("run", "Run Forward.fbx", drive="distance", loop=True,
              travel="forward", category="locomotion", description="Sprint cycle"),
    gr.Policy("strafe-left", "Left Strafe Walk.fbx", drive="distance", loop=True,
              travel="path", category="locomotion", description="Left strafe cycle"),
    gr.Policy("strafe-right", "Right Strafe Walk.fbx", drive="distance", loop=True,
              travel="path", category="locomotion", description="Right strafe cycle"),
    gr.Policy("backpedal", "Walking Backwards.fbx", drive="distance", loop=True,
              travel="path", category="locomotion", description="Backward walk cycle"),
    gr.Policy("crouch-walk", "Crouched Walking.fbx", drive="distance", loop=True,
              travel="forward", category="locomotion", description="Sneak walk cycle"),
    gr.Policy("jump", "Jump.fbx", drive="time", loop=False, arm="rest", ground="arc",
              contact=False, category="airborne", description="Stationary jump take"),
    gr.Policy("run-jump", "Running Jump.fbx", drive="time", loop=False, arm="rest",
              ground="arc", travel="path", contact=False, category="airborne",
              description="Running jump take"),
    gr.Policy("slash", "Sword Slash.fbx", drive="time", loop=False, arm="rest",
              ground="follow", contact=False, category="action", description="Sword swing take"),
]


def write_clip(policy, clip):
    path = OUTPUT_DIR / ("glaceon-%s.json" % policy.name)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(clip, separators=(",", ":")) + "\n")
    return path


def main():
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    REPORT_DIR.mkdir(parents=True, exist_ok=True)
    target = gr.Target(ROOT)
    summary = []
    for policy in POLICIES:
        clip, report = gr.convert(target, policy)
        path = write_clip(policy, clip)
        (REPORT_DIR / ("%s.json" % policy.name)).write_text(json.dumps(report, indent=2) + "\n")
        summary.append({
            "clip": policy.name,
            "file": str(path.relative_to(ROOT)),
            "source": policy.source,
            "kind": policy.kind,
            "drive": policy.drive,
            "loop": policy.loop,
            "category": policy.category,
            "samples": clip["sampleCount"],
            "durationSeconds": clip["durationSeconds"],
            "cycleDistanceBlocks": report["cycleDistanceBlocksAtScale1_24"],
            "seamDegrees": report["maxLoopSeamDegrees"],
            "soleRangeBlocks": {side: [min(report["soleHeightBlocksAboveNeutralGround"][side]),
                                       max(report["soleHeightBlocksAboveNeutralGround"][side])]
                                for side in "RL"},
        })
        print("BAKED %s %s samples=%d seam=%.3f cycle=%.4f" % (
            policy.name, path.name, clip["sampleCount"],
            report["maxLoopSeamDegrees"], report["cycleDistanceBlocksAtScale1_24"]))
    (REPORT_DIR / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
    print("SUMMARY", json.dumps(summary, indent=2))


main()
