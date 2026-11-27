# Argentum renderer

Argentum is V2's new WIP rendering implementation. The current V2 source is the
reference for what is connected. The intended scope is Core + Extras + Cera;
classes present in the tree do not by themselves establish production integration
or full parity. Do not restore old renderer patches or follow obsolete batch plans.

## Integration map

| Responsibility | V2 source |
| --- | --- |
| World owner selection and vanilla fallback | net/minecraft/client/renderer/RenderGlobal.java |
| World rendering and lifetime | myau/argentum/render/terrain/ArgentumWorldRenderer.java |
| Sections, scheduling and visibility | myau/argentum/render/terrain/ArgentumRenderSectionManager.java |
| Build/output retirement | myau/argentum/render/terrain/TerrainBuildOwnership.java |
| Worker inputs | myau/argentum/world/cloned and render/terrain/compile |
| Entity batches, shadows and names | myau/argentum/render/entity |
| Particle visibility | myau/argentum/render/particle |
| Font batching | myau/argentum/render/gui |
| Atlas regions, snapshots and tile baking | myau/argentum/render/blockentity |

Paths are relative to src/main/java/. ChunkBuilderMeshingTask selects captured
tile kinds explicitly; inspect that dispatch before assuming a BlockEntityBaker
helper is active for every supported kind. Skull, Ender Chest, Chest, Sign and
static banner-part dispatch are wired into the runtime. Item-frame model, item and
bakeable-map geometry is captured into the wall block's section; installed section
data suppresses the native frame and item independently, while named items,
unsupported item models and unbakeable or named maps stay on the native path.
Frame suppression is scoped to the adopting section's identity token, so a stale
section close cannot clear a newer section's installed state.
Banners retain native dynamic geometry while installed section data suppresses only
their duplicated static parts. A renderer replacement synchronously rebuilds and uploads
only affected sections before terrain drawing, preserving unrelated terrain while stale
static geometry is replaced. The complete banner draws natively until exact vanilla
static rendering is restored. Other tiles remain native until their dispatch lands.
Other tile paths and shader integration require checking their actual call sites rather
than inferring support from upstream or old status notes.
Cera shader-pack parity is not established by the present common terrain shaders.

## Contracts to preserve

- RenderGlobal selects one terrain owner. While Argentum owns a world, do not
  also submit vanilla terrain work. Preserve fallback when initialization fails.
- Workers consume captured block/light/biome values, not mutable live world,
  TileEntity, skin or font services. Capture task inputs on the client thread.
- Resource reload/world replacement retires old owners and workers before atlas,
  model or GPU resources disappear. Generation checks reject stale results.
- Each native build/sort output is uploaded or discarded exactly once. Texture
  slot pins survive while jobs, outputs or installed meshes still reference them.
- TerrainGlScope protects common device operations. Restore both driver state
  and Minecraft's cached state; do not leave GL state inconsistent after failure.
- Unsupported entity/layer/tile cases keep native drawing without double draws.
  Baking suppresses native membership only after successful retained geometry.
- Instanced block-entity captures replay the caller's cull enable/face state per
  draw, because native TESRs inherit it; a batch flush restores the pre-flush GL
  cull state. Do not hardcode back-face culling for banners or chests when the
  caller disabled culling.
- Atlas reload and world retirement invalidate cached text, skins and slots.
  Failed partial captures release their acquired pins.

Use ordinary Minecraft entities for renderer acceptance. Optional custom character
assets remain preserved, but character compatibility is outside current Argentum
acceptance. Native UI typography has a separate owner from Minecraft font batching.

## Validation routes

CPU tests cover snapshots, meshing, lifecycle, cache invalidation and pin ownership.
Start with the relevant tests under src/test/java/myau/argentum, then build and
run ./check-runtime.sh. Existing GPU checks include check-celeritas.sh,
check-terrain-owner.sh, check-terrain-draw.sh, check-living-entities.sh,
check-baked-atlas.sh, check-tile-geometry.sh and check-skull-terrain.sh in scripts/.
The last script also compiles EnderTerrainChecks and BannerTerrainChecks. Run checks serially.

Use hidden checks to compare geometry, pixels, state and cleanup under their
fixtures. Live worlds, arbitrary packs, other GPUs, shader packs and performance
need their own acceptance. Do not carry forward historical pass counts as current
verification. Source provenance is in [third-party/NOTICE.md](../third-party/NOTICE.md).
