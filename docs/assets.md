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

## Shared modal appearance

`UiDialog` owns the generic modal surface, header, footer button and input treatments
used by Account Manager, Server List and ClickGUI module options. The live Figma
Account Manager / Wii U style concept (303:66) is the design source; the older
`Assets/modal.json` is secondary. The outline export and provenance are preserved in
`Assets/design-references/modal/`. `UiDialogSkin` compiles its vector outline and
retains corner dimensions when stretching larger panels. Coverage, inset effects and
outer shadows are cached by size and display scale in a bounded cache. Runtime
code does not read the source export from Assets/.

The panel has layered lavender/black fills, a one-point inside white stroke at
25%, and uniform background blur at Figma radius 20 (Gaussian sigma 10 logical
points), clipped to the same outline. Button and field effects use separate masks. Highlight outlines use a 0.7-point
inside white stroke at 45% opacity. Field highlights are rasterized from the same
path as their fill; keyboard and text focus share that one outline.
Google Sans Flex axis values and the Varela input label are owned by `UiDialog`.
Footer actions hug their measured labels with 10 logical points of padding on each
side at the reference scale. The centered group and its input rectangles share the
same geometry; ClickGUI measures its larger button font separately from chip text.
Account Manager toolbar, per-account login, generator and skin-source
actions use `UiDialog.actionButton`: the shared 20-point height, 14-point icon,
content width plus 10-point side padding, hover outline and focus treatment. Skin
import and source actions occupy separate rows so their visible and clickable bounds
do not overlap. Account cards, tabs and skin tiles retain their selection semantics.
Add Account login-method choices retain their original full-width, 40-point rows,
24-point icons and 13-point labels with the shared button surface and hover outline.
Their six-point continuous corners make rectangular choices, with a 17-point gap
before the Cancel footer.
Module Options uses the same viewport reference (854 by 480) as Server List and
Account Manager for its button metrics, including text size, padding, outline and
inset effects. Buttons therefore keep the same on-screen size across Minecraft GUI
scales. The modal grows only when larger button metrics need more room. Presented control rectangles own
both rendering and input; standalone actions hug their measured text, and nested
button hover tracks are separate from their parent modal. Validate this path with
`scripts/check-clickgui.sh target/module-options --module-options-only`.
Shared footer buttons blend availability styling over 100 ms through screen-owned
`UiMotion` tracks keyed by action. Reversal preserves the current appearance, motion
policy is respected, and input availability changes immediately.
Screen-specific content, focus, selection and staged actions remain with callers.
Modals fade in over 180 ms while scaling from 90% to 100% about the screen centre,
then grow to 110% as they fade out over 140 ms. Both zooms ease out. The backdrop
fades in place while the panel, text and controls scale together. Reversal
preserves the current scale and opacity. Reduced motion uses only a fade. Motion off snaps immediately. Input
coordinates are mapped back through the presented scale. Nested modal pickers use
the same treatment, while attached dropdowns keep their existing transition.
Four composition slots cover the screen, module dialog, picker and policy-editor
fade groups; GPU targets are allocated only when a group needs composition.
Attached dropdowns and the separately designed search picker keep their own layouts.

Validate with `UiDialogSkinTest`, the full build and runtime checks, then run the
account, server-list and ClickGUI graphics probes serially. Hidden-context captures
are rendering checks; they do not establish live input or final visual acceptance.

## Shared UI resource lifetime

`UiAssets` owns immutable packaged account, server-list and ClickGUI images by
classpath path. Its single daemon worker decodes images and prepares cached
`UiDialogSkin` masks without accessing Minecraft or OpenGL. Identical requests
share one future and image identity; generated mask entries have a bounded LRU.
Callers must not mutate returned images. Country flags are requested asynchronously
on demand; network account heads and server favicons keep their specialized bounded
loaders.

`UiWarmup` starts the image manifest during boot and keeps boot active until decoding,
common popup masks, fallback account-head preparation, and render-thread image/font
warm-up complete. Maintain `assets/myau/ui-images.txt` when adding packaged UI images;
it intentionally excludes country flags. Dynamic text, resized popup masks and
network images can still require preparation after boot.

The renderer owns GPU copies and performs uploads/deletion only on its owning thread.
Its image LRU remains bounded by 256 entries and 32 MiB. Boot completion releases boot
artwork textures separately and retains shared rendering resources. Minecraft resource
reloads still invalidate renderer resources. Shutdown releases GPU resources before
`UiAssets.unload()` drops CPU cache ownership; in-flight immutable preparations may
finish but cannot repopulate the cleared cache.
