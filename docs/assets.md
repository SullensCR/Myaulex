# Assets and preparation

Preserve source and prepared assets. A prepared model does not replace its source
archive, textures or donor animations. Never delete an asset because its current
runtime path is disabled.

| Location | Purpose |
| --- | --- |
| Assets/ | Design exports, source models, animations and prepared character bundles |
| Assets/design-references/ | UI font and icon/shadow reference images |
| src/main/resources/ | Packaged textures, fonts, sounds, shaders and other resources |
| .assets/ | Local Minecraft 1.8 asset index and hashed objects; ignored by Git |
| .tools/ | Local Blender and optional profiler installations; ignored by Git |

## Characters

Custom characters are disabled in ordinary launches. ./run-dev.sh --custom-models
opts into gameplay testing; --model-preview opens the no-world viewer. Pulchra's
prepared bundle is Assets/custom-models/pulchra-prepared/: scene.gltf, geometry,
textures, character.json and bake-report.json. Its source and animation inputs
remain under Assets/. The runtime loads prepared data, not FBX files.

To rebuild deliberately with Blender 4.5, from this project directory:

```sh
.tools/blender-4.5.15-linux-x64/blender -b --python scripts/prepare-pulchra.py
```

That command regenerates prepared output; inspect the diff and bake report.
The baker records source hashes and validates its output. Preserve bodyRoot's
shared translation for sibling torso branches, rigid distal claw joints, calibrated
feet/body scale and the wrist-local palm socket. Native item-camera compensation
belongs in rendering rather than item-specific offsets baked into the profile.
Source rig proportions and prepared measurements are the reference for calibration.

Glaceon source/prepared assets and scripts/prepare-glaceon.py,
scripts/prepare-walk-animation.py, scripts/prepare-animation-clips.py and
scripts/glaceon_retarget.py remain available for maintaining the preserved assets.
These are offline preparation tools, not normal build steps. Render comparisons
and actual item grip/animation appearance require separate visual acceptance.

## Glyphs

Assets/glyph-database/ keeps the Minecraft 26.3 client jar as a local source input
and the Minecraft Glyph Database output (glyphs-26.3.json and the font atlases);
its SOURCE.txt records hashes and the regeneration command. Only the default-font
subset the client renders is packaged, as src/main/resources/assets/myau/glyphs/
(modern-glyphs.json plus the ascii, accented and nonlatin_european atlases).
Runtime code reads the packaged copy, never Assets/, so keep the two in step when
the mapping is regenerated. The jar is a source input, not a client asset.

## UI sounds

tools/generate_ui_sounds.py synthesizes the packaged UI sounds. Keep it with the
source notice in src/main/resources/assets/myau/sounds/SOURCE.txt. Do not regenerate
sounds during a repository cleanup. Retain downloaded asset license/source files.
