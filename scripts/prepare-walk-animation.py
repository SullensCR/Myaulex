"""Bake the validated walking clip with Blender.

    blender -b --factory-startup --python scripts/prepare-walk-animation.py

The conversion itself lives in scripts/glaceon_retarget.py, shared with
scripts/prepare-animation-clips.py. The walking clip is the reference export:
it must stay byte-identical to the committed
Assets/animations/prepared/glaceon-walk.json.

Source: Assets/animations/mixamo/Walking.fbx
Output: Assets/animations/prepared/glaceon-walk.json
Report: .run/c1-fullbody-export/derivationreport.json
"""

import json
import math
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(Path(__file__).resolve().parent))

import glaceon_retarget as gr

SOURCE = ROOT / "Assets/animations/mixamo/Walking.fbx"
PROFILE = ROOT / "Assets/custom-models/glaceon-prepared/animation-profile.json"
SCENE = ROOT / "Assets/custom-models/glaceon-prepared/scene.gltf"
OUTPUT = ROOT / "Assets/animations/prepared/glaceon-walk.json"
REPORT = ROOT / ".run/c1-fullbody-export/derivationreport.json"

POLICY = gr.Policy("walk", "Walking.fbx", drive="distance", loop=True, arm="mean",
                   ground="follow", travel="forward", contact=True,
                   category="locomotion", description="Forward walk cycle")


def main():
    target = gr.Target(ROOT)
    clip, report = gr.convert(target, POLICY)

    frames = clip["frames"]
    maxjump = report["maxLoopSeamDegrees"]
    assert maxjump < 0.1, maxjump
    assert max(abs(v) for frame in frames for v in frame["pelvisOffset"]) < 0.15
    for frame in frames:
        for q in frame["rotations"].values():
            assert all(math.isfinite(v) for v in q) and abs(sum(v * v for v in q) - 1) < 1e-5
        assert all(math.isfinite(v) for v in frame["pelvisOffset"])
    assert report["contactCoreMaxHorizontalStepResidualBlocks"]
    assert max(report["contactCoreMaxHorizontalStepResidualBlocks"].values()) < 0.003

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text(json.dumps(clip, separators=(",", ":")) + "\n")
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text(json.dumps(report, indent=2) + "\n")
    print("EXPORT", OUTPUT, "REPORT", REPORT, "height", target.height,
          "cycle blocks", report["cycleDistanceBlocksAtScale1_24"], "seam degrees", maxjump)


main()
