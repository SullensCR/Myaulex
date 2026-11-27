package myau.argentum.render.terrain.compile.pipeline;

import java.awt.image.BufferedImage;
import java.util.*;
import myau.argentum.render.blockentity.*;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import myau.config.Config;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBanner;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.Blocks;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.nbt.*;
import net.minecraft.tileentity.*;
import net.minecraft.util.*;
import org.embeddedt.embeddium.impl.common.util.NativeBuffer;
import org.lwjgl.opengl.GL11;
import static myau.argentum.render.terrain.compile.pipeline.SkullTerrainProbe.*;

/** Production retained post/bar geometry combined with the animated native cloth pass. */
final class BannerTerrainChecks {
    private static final BlockPos POS = new BlockPos(4, 4, 4);
    private static final BlockPos SECOND_POS = new BlockPos(6, 4, 4);
    private static final BlockPos ORDINARY_POS = new BlockPos(3, 8, 4);
    private static final BlockPos ENDER_POS = new BlockPos(5, 4, 3);
    private static final BlockPos OTHER_SECTION_POS = new BlockPos(4, 20, 4);
    private static final int[] PHASES = {0, 25, 50};

    record Kind(boolean standing, IBlockState state) {
        String name() { return this.standing ? "standing" : "wall"; }
        String label(String rest) { return name() + " " + rest; }
    }
    private static final Kind STANDING = new Kind(true, Blocks.standing_banner.getDefaultState());
    private static final Kind WALL = new Kind(false, Blocks.wall_banner.getStateFromMeta(2));

    private record PartDraw(String name, boolean visible) { }
    private record Frame(byte[] terrain, byte[] combined, byte[] reference) { }

    private static boolean diagnosticCull;

    private static final class WatchingModel extends ModelBanner {
        private final List<List<PartDraw>> calls;
        private List<PartDraw> draws;

        WatchingModel(List<List<PartDraw>> calls) {
            this.calls = calls;
            this.bannerSlate = part("slate", 0, 0);
            this.bannerSlate.addBox(-10.0F, 0.0F, -2.0F, 20, 40, 1, 0.0F);
            this.bannerStand = part("stand", 44, 0);
            this.bannerStand.addBox(-1.0F, -30.0F, -1.0F, 2, 42, 2, 0.0F);
            this.bannerTop = part("top", 0, 42);
            this.bannerTop.addBox(-10.0F, -32.0F, -1.0F, 20, 2, 2, 0.0F);
        }

        private ModelRenderer part(String name, int textureX, int textureY) {
            return new ModelRenderer(this, textureX, textureY) {
                @Override public void render(float scale) {
                    if (name.equals("slate") && (draws == null || !draws.isEmpty())) {
                        draws = new ArrayList<>();
                        calls.add(draws);
                    }
                    if (draws != null) draws.add(new PartDraw(name, this.showModel && !this.isHidden));
                    super.render(scale);
                }
            };
        }
    }

    static class Watching {
        final TileEntityBannerRenderer renderer;
        final List<List<PartDraw>> calls = new ArrayList<>();
        final WatchingModel watchingModel;

        Watching(TileEntityBannerRenderer renderer) {
            this.renderer = renderer;
            this.watchingModel = new WatchingModel(this.calls);
            try {
                field(TileEntityBannerRenderer.class, "bannerModel").set(renderer, this.watchingModel);
                renderer.setRendererDispatcher(TileEntityRendererDispatcher.instance);
            } catch (Exception failure) {
                throw new ExceptionInInitializerError(failure);
            }
        }

        void renderTileEntityAt(TileEntityBanner tile, double x, double y, double z, float ticks, int stage) {
            this.watchingModel.draws = new ArrayList<>();
            this.calls.add(this.watchingModel.draws);
            try {
                this.renderer.renderTileEntityAt(tile, x, y, z, ticks, stage);
            } finally {
                this.watchingModel.draws = null;
            }
        }
    }

    static final class Inherited extends TileEntityBannerRenderer { }

    static final class Shifted extends TileEntityBannerRenderer {
        @Override public void renderTileEntityAt(TileEntityBanner tile, double x, double y, double z, float ticks, int stage) {
            net.minecraft.client.renderer.GlStateManager.pushMatrix();
            net.minecraft.client.renderer.GlStateManager.translate(0.25F, 0, 0);
            try {
                super.renderTileEntityAt(tile, x, y, z, ticks, stage);
            } finally {
                net.minecraft.client.renderer.GlStateManager.popMatrix();
            }
        }
    }

    static final class CustomTile extends TileEntityBanner { }

    private static final class Context {
        final CpuMeshingTest.Fixture fixture;
        final Minecraft mc;
        final RenderGlobal global;
        final EntityArmorStand camera;
        final TileEntityBannerRenderer nativeRenderer;
        final Watching watching;
        final long baseline;
        int frame = 9000;

        Context(CpuMeshingTest.Fixture fixture, Minecraft mc, RenderGlobal global, EntityArmorStand camera,
                TileEntityBannerRenderer nativeRenderer, long baseline) {
            this.fixture = fixture;
            this.mc = mc;
            this.global = global;
            this.camera = camera;
            this.nativeRenderer = nativeRenderer;
            this.watching = new Watching(nativeRenderer);
            this.baseline = baseline;
        }
    }

    static void resources(SkullTerrainProbe.Resources resources) throws Exception {
        resources.put(new ResourceLocation("textures/entity/banner/base.png"), pattern(64, 64));
        resources.put(new ResourceLocation("textures/entity/banner/border.png"), overlay("border"));
        resources.put(new ResourceLocation("textures/entity/banner/stripe_bottom.png"), overlay("stripe_bottom"));
    }

    private static BufferedImage overlay(String pattern) {
        var image = new BufferedImage(64, 64, BufferedImage.TYPE_4BYTE_ABGR);
        for (int y = 0; y < 40; y++) for (int x = 0; x < 40; x++) {
            boolean border = x < 4 || x >= 36 || y < 4 || y >= 36;
            if (pattern.equals("border") ? border : y >= 32) image.setRGB(x, y, 0xffffffff);
        }
        return image;
    }

    private static void putRenderer(TileEntitySpecialRenderer<?> renderer) {
        renderers().put(TileEntityBanner.class, renderer);
        renderers().remove(CustomTile.class);
    }

    private static void putRenderer(Watching renderer) {
        putRenderer(renderer.renderer);
    }

    private static TileEntityBanner tile(String pattern, EnumDyeColor color) {
        var tile = new TileEntityBanner();
        var nbt = new NBTTagCompound();
        nbt.setInteger("Base", EnumDyeColor.WHITE.getDyeDamage());
        var patterns = new NBTTagList();
        var entry = new NBTTagCompound();
        entry.setString("Pattern", pattern.equals("border") ? "bo" : "bs");
        entry.setInteger("Color", color.getDyeDamage());
        patterns.appendTag(entry);
        nbt.setTag("Patterns", patterns);
        tile.readFromNBT(nbt);
        return tile;
    }

    private static TileEntityBanner customTile(String pattern, EnumDyeColor color) {
        var nbt = new NBTTagCompound();
        tile(pattern, color).writeToNBT(nbt);
        var tile = new CustomTile();
        tile.readFromNBT(nbt);
        return tile;
    }

    private static void place(Context context, Kind kind, TileEntityBanner tile) {
        place(context, kind, tile, POS);
    }

    private static void place(Context context, Kind kind, TileEntityBanner tile, BlockPos pos) {
        context.fixture.storage.set(pos.getX(), pos.getY(), pos.getZ(), kind.state());
        var chunk = context.fixture.world.getChunkFromChunkCoords(pos.getX() >> 4, pos.getZ() >> 4);
        chunk.removeTileEntity(pos);
        chunk.addTileEntity(pos, tile);
    }

    @SuppressWarnings("unchecked") private static boolean registered(TileEntity tile) throws Exception {
        var installed = (Map<TileEntity, Integer>) field(BannerBaking.class, "INSTALLED").get(null);
        return installed.containsKey(tile);
    }

    private static boolean suppresses(TileEntity tile) {
        TileEntity previous = BannerBaking.enterWorldRender(tile);
        try {
            return BannerBaking.suppresses(tile);
        } finally {
            BannerBaking.leaveWorldRender(previous);
        }
    }

    private static PrimitiveBuiltRenderSectionData install(Context context, Kind kind, TileEntityBanner tile, String label) throws Exception {
        context.global.setWorldAndLoadRenderers(null);
        place(context, kind, tile);
        putRenderer(context.nativeRenderer);
        set(null, Config.class, "blockEntityBaking", true);
        reset(false);
        context.global.setWorldAndLoadRenderers(context.fixture.world);
        BakedBlockEntities.prepare(List.of(tile));
        context.frame = settle(context.global, context.camera, context.frame);
        var data = data(context.global.getArgentumTerrain());
        check(data.culledBlockEntities.contains(tile), label + ": cloth retains dynamic tile membership");
        check(data.hasStaticBanner(tile), label + ": installed mesh records the exact static tile");
        check(registered(tile) && suppresses(tile), label + ": installed registration owns only this tile");
        check(!registered(new TileEntityBanner()), label + ": another tile has no registration");
        putRenderer(context.watching);
        return data;
    }

    private static void assertParts(Watching renderer, int call, Kind kind, boolean suppressed, String label) {
        check(renderer.calls.size() > call, label + ": missing native draw " + renderer.calls.size());
        var parts = renderer.calls.get(call);
        check(parts.size() == 3, label + ": expected slate/stand/top draw observations " + parts);
        check(parts.get(0).name().equals("slate") && parts.get(0).visible(), label + ": cloth was not drawn");
        check(parts.get(1).name().equals("stand") && parts.get(1).visible() == (kind.standing() && !suppressed),
                label + ": unexpected stand visibility " + parts);
        check(parts.get(2).name().equals("top") && parts.get(2).visible() == !suppressed,
                label + ": unexpected top visibility " + parts);
    }

    private static void assertModelRestored(Watching renderer, Kind kind, String label) {
        var model = renderer.watchingModel;
        check(model.bannerStand.showModel == kind.standing(), label + ": stand flag not restored");
        check(model.bannerTop.showModel && model.bannerSlate.showModel, label + ": top/cloth flags not restored");
        check(!BannerBaking.suppresses(null), label + ": world-render scope leaked");
    }

    private static Frame frame(Context context, Watching renderer, Kind kind, TileEntityBanner tile,
            boolean installed, String label) throws Exception {
        renderer.calls.clear();
        reset(false);
        String before = TerrainDrawProbe.state();
        byte[] terrain = terrain(context.global, context.camera);
        check(before.equals(TerrainDrawProbe.state()), label + ": terrain draw restores caller state");
        int staticPixels = visible(terrain);
        if (installed) {
            check(staticPixels > 20, label + ": retained static output is empty");
        } else {
            check(staticPixels == 0, label + ": fallback emitted retained static output");
        }
        entities(context.global, context.camera);
        byte[] combined = pixels();
        check(renderer.calls.size() == 1, label + ": production tile pass draws " + renderer.calls);
        assertParts(renderer, 0, kind, installed, label + " world");
        assertModelRestored(renderer, kind, label + " world");

        reset(true);
        check(!BannerBaking.suppresses(tile), label + ": direct TESR is outside world suppression scope");
        renderer.renderTileEntityAt(tile, -.5, -.75, -4, .5f, -1);
        byte[] reference = pixels();
        check(renderer.calls.size() == 2, label + ": direct reference draw missing");
        assertParts(renderer, 1, kind, false, label + " reference");
        assertModelRestored(renderer, kind, label + " reference");
        int clothGain = visible(combined) - staticPixels;
        check(clothGain > 50, label + ": native cloth adds no visible output");
        if (installed) {
            measure(reference, combined, staticPixels, clothGain, label);
        } else if (Arrays.equals(reference, combined)) {
            System.out.println(label + ": native fallback exact, pixels=" + visible(combined));
        } else {
            measure(reference, combined, 0, visible(combined), label + " native draw paths");
        }
        check(GL11.glGetError() == 0, label + ": GL errors");
        return new Frame(terrain, combined, reference);
    }

    private static int visible(byte[] pixels) {
        return visible(pixels, 0, 128);
    }

    private static int visible(byte[] pixels, int startY, int endY) {
        int count = 0;
        for (int y = startY; y < endY; y++) for (int x = 0; x < 128; x++) {
            if ((pixels[(y * 128 + x) * 4 + 3] & 255) > 128) count++;
        }
        return count;
    }

    private static void measure(byte[] reference, byte[] retained, int staticPixels, int clothGain, String label) {
        int union = 0, missing = 0, extra = 0, difference = 0, interior = 0, max = 0;
        for (int i = 0; i < retained.length; i += 4) {
            boolean expected = (reference[i + 3] & 255) > 128;
            boolean actual = (retained[i + 3] & 255) > 128;
            if (expected || actual) union++;
            if (expected && !actual) missing++;
            if (actual && !expected) extra++;
            if (expected && actual) {
                interior++;
                int delta = 0;
                for (int channel = 0; channel < 3; channel++) {
                    delta = Math.max(delta, Math.abs((reference[i + channel] & 255) - (retained[i + channel] & 255)));
                }
                if (delta > 2) {
                    if (difference < 8) System.out.println(label + ": RGB diff at " + (i / 4 % 128) + "," + (i / 4 / 128)
                            + " expected=" + Integer.toHexString(reference[i] & 255) + "," + Integer.toHexString(reference[i + 1] & 255)
                            + "," + Integer.toHexString(reference[i + 2] & 255) + " actual=" + Integer.toHexString(retained[i] & 255)
                            + "," + Integer.toHexString(retained[i + 1] & 255) + "," + Integer.toHexString(retained[i + 2] & 255));
                    difference++;
                }
                max = Math.max(max, delta);
            }
        }
        System.out.println(label + ": static=" + staticPixels + " clothGain=" + clothGain + " union=" + union
                + " missing=" + missing + " extra=" + extra + " color=" + difference + " maxRGB=" + max);
        check(union > 150 && interior > 100, label + ": visible combined output");
        check(missing == 0, label + ": silhouette missing " + missing + "/" + union);
        check(extra == 0, label + ": silhouette extra " + extra + "/" + union);
        check(difference == 0 && max <= 2, label + ": RGB differences " + difference + "/" + interior + " max=" + max);
    }

    private static void inventoryFallback(Context context) throws Exception {
        var tile = tile("border", EnumDyeColor.GREEN);
        check(tile.getWorld() == null, "inventory tile must not have a world");
        context.watching.calls.clear();
        reset(true);
        context.watching.renderTileEntityAt(tile, -.5, -.75, -4, .5f, -1);
        assertParts(context.watching, 0, STANDING, false, "inventory TESR");
        assertModelRestored(context.watching, STANDING, "inventory TESR");
        check(visible(pixels()) > 150, "inventory TESR output is empty");
        check(GL11.glGetError() == 0, "inventory TESR GL errors");
    }

    private static void reload(Context context, Kind kind, TileEntityBanner tile) throws Exception {
        putRenderer(context.nativeRenderer);
        context.global.loadRenderers();
        context.frame = settle(context.global, context.camera, context.frame);
        var data = data(context.global.getArgentumTerrain());
        check(data.hasStaticBanner(tile) && data.culledBlockEntities.contains(tile), kind.name() + ": reload restores exact ownership");
        check(registered(tile), kind.name() + ": reload restores registration");
        putRenderer(context.watching);
        frame(context, context.watching, kind, tile, true, kind.label("reload"));
    }

    private static void remove(Context context, TileEntityBanner tile, String label) throws Exception {
        putRenderer(context.nativeRenderer);
        context.fixture.world.getChunkFromChunkCoords(0, 0).removeTileEntity(POS);
        context.fixture.storage.set(POS.getX(), POS.getY(), POS.getZ(), Blocks.air.getDefaultState());
        context.global.markBlockRangeForRenderUpdate(POS.getX(), POS.getY(), POS.getZ(), POS.getX(), POS.getY(), POS.getZ());
        context.frame = settle(context.global, context.camera, context.frame);
        var section = context.global.getArgentumTerrain().getRenderSectionManager().getAllRenderSections().stream()
                .filter(candidate -> candidate.getChunkX() == 0 && candidate.getChunkY() == 0 && candidate.getChunkZ() == 0)
                .findFirst().orElseThrow();
        if (section.getBuiltContext() instanceof PrimitiveBuiltRenderSectionData data) {
            check(!data.hasStaticBanner(tile), label + ": removal drops static metadata");
        }
        check(!registered(tile) && !suppresses(tile), label + ": removal retires registration");
        check(visible(terrain(context.global, context.camera)) == 0, label + ": removal leaves no retained pixels");
        context.global.setWorldAndLoadRenderers(null);
        check(NativeBuffer.getTotalAllocated() == context.baseline, label + ": removal balances native outputs");
    }

    private static void retire(Context context, Kind kind, String label) throws Exception {
        var tile = tile("border", EnumDyeColor.GREEN);
        install(context, kind, tile, label);
        context.global.setWorldAndLoadRenderers(null);
        check(!registered(tile) && !suppresses(tile), label + ": world retirement clears registration");
        check(NativeBuffer.getTotalAllocated() == context.baseline, label + ": world retirement balances native outputs");
    }

    private static void nativeCase(Context context, Kind kind, TileEntityBanner tile, Watching renderer,
            String label, boolean disabled, boolean absent, TextureAtlasSprite original) throws Exception {
        var uploaded = uploaded(context.mc.getTextureMapBlocks());
        context.global.setWorldAndLoadRenderers(null);
        place(context, kind, tile);
        putRenderer(renderer);
        set(null, Config.class, "blockEntityBaking", !disabled);
        if (absent) uploaded.remove(BakedBlockEntities.BANNER);
        try {
            reset(false);
            context.global.setWorldAndLoadRenderers(context.fixture.world);
            context.frame = settle(context.global, context.camera, context.frame);
            var data = data(context.global.getArgentumTerrain());
            check(!data.hasStaticBanner(tile), label + ": no static metadata");
            check(data.culledBlockEntities.contains(tile), label + ": dynamic native membership");
            check(!registered(tile) && !suppresses(tile), label + ": no installed registration");
            frame(context, renderer, kind, tile, false, label);
        } finally {
            context.global.setWorldAndLoadRenderers(null);
            if (absent && original != null) uploaded.put(BakedBlockEntities.BANNER, original);
            set(null, Config.class, "blockEntityBaking", true);
        }
        check(NativeBuffer.getTotalAllocated() == context.baseline, label + ": native allocation balance");
    }

    @SuppressWarnings("unchecked") private static Map<String, TextureAtlasSprite> uploaded(TextureMap atlas) {
        try {
            return (Map<String, TextureAtlasSprite>) field(TextureMap.class, "mapUploadedSprites").get(atlas);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private static void customRendererReplacement(Context context) throws Exception {
        var tile = tile("border", EnumDyeColor.GREEN);
        install(context, STANDING, tile, "inherited renderer replacement");
        var inherited = new Watching(new Inherited());
        putRenderer(inherited);
        frame(context, inherited, STANDING, tile, false, "inherited renderer over installed mesh");
        context.frame = settle(context.global, context.camera, context.frame);
        var inheritedData = data(context.global.getArgentumTerrain());
        check(!inheritedData.hasStaticBanner(tile) && !registered(tile),
                "inherited renderer rebuild removes stale static ownership");
        frame(context, inherited, STANDING, tile, false, "inherited renderer after rebuild");

        install(context, STANDING, tile, "shifted renderer replacement");
        var shifted = new Watching(new Shifted());
        putRenderer(shifted);
        frame(context, shifted, STANDING, tile, false, "shifted renderer over installed mesh");
        context.frame = settle(context.global, context.camera, context.frame);
        var shiftedData = data(context.global.getArgentumTerrain());
        check(!shiftedData.hasStaticBanner(tile) && !registered(tile),
                "shifted renderer rebuild removes stale static ownership");
        frame(context, shifted, STANDING, tile, false, "shifted renderer after rebuild");

        putRenderer(context.watching);
        frame(context, context.watching, STANDING, tile, false, "restored renderer before rebuild");
        context.frame = settle(context.global, context.camera, context.frame);
        check(data(context.global.getArgentumTerrain()).hasStaticBanner(tile) && registered(tile),
                "standard renderer rebuild restores static ownership");
        frame(context, context.watching, STANDING, tile, true, "restored renderer after rebuild");
    }

    private record Mixed(TileEntityBanner first, TileEntityBanner second, TileEntityEnderChest ender,
            TileEntitySkull skull, byte[] unaffectedTerrain) {
        List<TileEntityBanner> banners() { return List.of(this.first, this.second); }
    }

    private static void mixedReset() {
        reset(false);
        if (diagnosticCull) GlStateManager.enableCull();
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GL11.glOrtho(-4, 4, -4, 16, .1, 100);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
    }

    private static int mixedSettle(Context context) throws Exception {
        for (int i = 0; i < 100; i++) {
            mixedReset();
            context.global.setupTerrain(context.camera, .5, null, context.frame++, false);
            Thread.sleep(2);
        }
        return context.frame;
    }

    private static byte[] mixedTerrain(Context context) {
        mixedReset();
        String before = TerrainDrawProbe.state();
        for (var layer : EnumWorldBlockLayer.values()) context.global.renderBlockLayer(layer, .5, 0, context.camera);
        check(before.equals(TerrainDrawProbe.state()), "mixed terrain restores caller GL state");
        return pixels();
    }

    private static PrimitiveBuiltRenderSectionData mixedData(Context context, int sectionY) {
        return (PrimitiveBuiltRenderSectionData) context.global.getArgentumTerrain().getRenderSectionManager()
                .getAllRenderSections().stream()
                .filter(section -> section.getChunkX() == 0 && section.getChunkY() == sectionY && section.getChunkZ() == 0)
                .findFirst().orElseThrow().getBuiltContext();
    }

    private static int mixedPending(Context context) throws Exception {
        var manager = context.global.getArgentumTerrain().getRenderSectionManager();
        var ownership = (myau.argentum.render.terrain.TerrainBuildOwnership) field(
                myau.argentum.render.terrain.ArgentumRenderSectionManager.class, "ownership").get(manager);
        return ownership.pendingCount();
    }

    private static void assertMixedRetained(Context context, Mixed scene, String label) throws Exception {
        var local = mixedData(context, 0);
        var other = mixedData(context, 1);
        check(local.hasStaticBanner(scene.first) && local.hasStaticBanner(scene.second), label + ": shared-section banners are retained");
        check(!local.culledBlockEntities.contains(scene.ender), label + ": same-section Ender Chest stays retained");
        check(!other.culledBlockEntities.contains(scene.skull), label + ": other-section skull stays retained");
        check(registered(scene.first) && registered(scene.second), label + ": banner registrations are installed");
        check(mixedPending(context) == 0, label + ": no unadopted native output remains");
    }

    private static void assertMixedNative(Context context, Mixed scene, String label) throws Exception {
        var local = mixedData(context, 0);
        var other = mixedData(context, 1);
        check(!local.hasStaticBanner(scene.first) && !local.hasStaticBanner(scene.second), label + ": stale shared-section banner geometry is gone");
        check(!registered(scene.first) && !registered(scene.second), label + ": stale banner registrations are retired");
        check(!local.culledBlockEntities.contains(scene.ender), label + ": same-section Ender Chest is unchanged");
        check(!other.culledBlockEntities.contains(scene.skull), label + ": other-section skull is unchanged");
        check(mixedPending(context) == 0, label + ": synchronous replacement uploads and deletes its output");
    }

    private static Frame mixedActual(Context context, Mixed scene, Watching renderer, boolean retained, String label) throws Exception {
        renderer.calls.clear();
        byte[] terrain = mixedTerrain(context);
        if (!retained) {
            int retainedPixels = visible(terrain);
            check(Arrays.equals(scene.unaffectedTerrain, terrain), label + ": ordinary block and unaffected baked tiles changed before settle; retained="
                    + retainedPixels + " expected=" + visible(scene.unaffectedTerrain));
            assertMixedNative(context, scene, label);
        }
        entities(context.global, context.camera);
        byte[] combined = pixels();
        check(renderer.calls.size() == 2, label + ": expected two production banner draws " + renderer.calls);
        for (int i = 0; i < 2; i++) assertParts(renderer, i, STANDING, retained, label + " banner " + i);
        assertModelRestored(renderer, STANDING, label);
        check(GL11.glGetError() == 0, label + ": GL errors");
        return new Frame(terrain, combined, null);
    }

    private static byte[] mixedNativeDraw(Context context, Watching renderer, String label) throws Exception {
        return mixedNativeFrame(context, renderer, label, true).combined();
    }

    private static byte[] mixedNativeDraw(Context context, Watching renderer, String label, boolean complete) throws Exception {
        return mixedNativeFrame(context, renderer, label, complete).combined();
    }

    private static Frame mixedNativeFrame(Context context, Watching renderer, String label, boolean complete) throws Exception {
        renderer.calls.clear();
        byte[] terrain = mixedTerrain(context);
        check(visible(terrain) > 0, label + ": ordinary block is missing from native reference");
        entities(context.global, context.camera);
        byte[] combined = pixels();
        check(renderer.calls.size() == 2, label + ": native reference banner draws " + renderer.calls);
        if (complete) {
            for (int i = 0; i < 2; i++) assertParts(renderer, i, STANDING, false, label + " reference " + i);
            assertModelRestored(renderer, STANDING, label + " reference");
        }
        return new Frame(terrain, combined, null);
    }

    private static byte[] mixedNativeReference(Context context, Mixed scene, Watching renderer, String label) throws Exception {
        set(null, Config.class, "blockEntityBaking", false);
        try {
            context.global.loadRenderers();
            mixedSettle(context);
            byte[] combined = mixedNativeDraw(context, renderer, label);
            check(mixedPending(context) == 0, label + ": native reference output balance");
            return combined;
        } finally {
            set(null, Config.class, "blockEntityBaking", true);
        }
    }

    private static void mixedReload(Context context) throws Exception {
        context.global.loadRenderers();
        mixedSettle(context);
    }

    private static void mixedCompare(byte[] expected, Frame actual, String label) {
        measure(expected, actual.combined(), visible(actual.terrain()), visible(actual.combined()) - visible(actual.terrain()), label);
    }

    private static Frame mixedFixedActual(Context context, Mixed scene, Watching renderer, boolean retained,
            String label) throws Exception {
        boolean previous = Config.entityInstancing();
        set(null, Config.class, "entityInstancing", false);
        try {
            return mixedActual(context, scene, renderer, retained, label);
        } finally {
            set(null, Config.class, "entityInstancing", previous);
        }
    }

    private static Frame mixedFixedNative(Context context, Watching renderer, String label) throws Exception {
        return mixedFixedNative(context, renderer, label, true);
    }

    private static Frame mixedFixedNative(Context context, Watching renderer, String label, boolean complete) throws Exception {
        boolean previous = Config.entityInstancing();
        set(null, Config.class, "entityInstancing", false);
        try {
            return mixedNativeFrame(context, renderer, label, complete);
        } finally {
            set(null, Config.class, "entityInstancing", previous);
        }
    }

    private static void checkCullOwnership(Context context, Watching renderer) throws Exception {
        Frame fixedOff = mixedFixedNative(context, renderer, "cull fixed off", false);
        Frame instancedOff = mixedNativeFrame(context, renderer, "cull instanced off", false);
        mixedCompare(fixedOff.combined(), instancedOff, "cull off fixed/instanced");
        diagnosticCull = true;
        try {
            Frame fixedOn = mixedFixedNative(context, renderer, "cull fixed on", false);
            Frame instancedOn = mixedNativeFrame(context, renderer, "cull instanced on", false);
            mixedCompare(fixedOn.combined(), instancedOn, "cull on fixed/instanced");
        } finally {
            diagnosticCull = false;
            GlStateManager.disableCull();
        }
    }

    private static Mixed mixedScene(Context context) throws Exception {
        context.global.setWorldAndLoadRenderers(null);
        putRenderer(context.watching);
        set(null, Config.class, "blockEntityBaking", true);
        var chunk = context.fixture.world.getChunkFromChunkCoords(0, 0);
        for (var old : new ArrayList<>(chunk.getTileEntityMap().values())) chunk.removeTileEntity(old.getPos());
        context.fixture.storage.set(POS.getX(), POS.getY(), POS.getZ(), Blocks.air.getDefaultState());
        context.fixture.storage.set(SECOND_POS.getX(), SECOND_POS.getY(), SECOND_POS.getZ(), Blocks.air.getDefaultState());
        context.fixture.storage.set(ORDINARY_POS.getX(), ORDINARY_POS.getY(), ORDINARY_POS.getZ(), Blocks.stone.getDefaultState());
        context.fixture.storage.set(ENDER_POS.getX(), ENDER_POS.getY(), ENDER_POS.getZ(), Blocks.ender_chest.getDefaultState());
        var ender = new TileEntityEnderChest();
        chunk.addTileEntity(ENDER_POS, ender);

        var upper = new net.minecraft.world.chunk.storage.ExtendedBlockStorage(16, true);
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            upper.getSkylightArray().set(x, y, z, 15);
        }
        upper.set(OTHER_SECTION_POS.getX(), OTHER_SECTION_POS.getY() & 15, OTHER_SECTION_POS.getZ(),
                Blocks.skull.getDefaultState().withProperty(net.minecraft.block.BlockSkull.FACING, EnumFacing.UP));
        chunk.getBlockStorageArray()[1] = upper;
        var skull = new TileEntitySkull();
        skull.setType(1);
        chunk.addTileEntity(OTHER_SECTION_POS, skull);

        var sprite = context.fixture.atlas.getAtlasSprite("test");
        var dispatcher = new net.minecraft.client.renderer.BlockRendererDispatcher(
                Map.of(Blocks.stone.getDefaultState(), CpuMeshingTest.model(sprite, false, false, 0, 16)),
                CpuMeshingTest.model(sprite, false, true, 0, 16), context.mc.getTextureMapBlocks(), false);
        set(context.mc, Minecraft.class, "blockRenderDispatcher", dispatcher);
        context.global.setWorldAndLoadRenderers(context.fixture.world);
        mixedSettle(context);
        byte[] unaffected = mixedTerrain(context);
        check(visible(unaffected, 0, 64) > 20 && visible(unaffected, 64, 128) > 20,
                "mixed baseline must show both affected and unaffected sections: lower=" + visible(unaffected, 0, 64)
                        + " upper=" + visible(unaffected, 64, 128));
        check(!mixedData(context, 0).culledBlockEntities.contains(ender), "mixed baseline retains same-section Ender Chest");
        check(!mixedData(context, 1).culledBlockEntities.contains(skull), "mixed baseline retains other-section skull");

        var first = tile("border", EnumDyeColor.GREEN);
        var second = tile("border", EnumDyeColor.GREEN);
        place(context, STANDING, first, POS);
        place(context, STANDING, second, SECOND_POS);
        mixedReload(context);
        var scene = new Mixed(first, second, ender, skull, unaffected);
        assertMixedRetained(context, scene, "mixed initial");
        return scene;
    }

    private static void mixedAbsentRenderer(Context context, Mixed scene, byte[] standardExpected) throws Exception {
        renderers().remove(TileEntityBanner.class);
        context.watching.calls.clear();
        byte[] terrain = mixedTerrain(context);
        check(Arrays.equals(scene.unaffectedTerrain, terrain), "absent renderer preserves unaffected terrain before settle");
        assertMixedNative(context, scene, "absent renderer immediate");
        entities(context.global, context.camera);
        check(context.watching.calls.isEmpty(), "absent renderer emits no native banner draw");
        check(Arrays.equals(terrain, pixels()), "absent renderer leaves exactly the unaffected retained frame");

        putRenderer(context.watching);
        Frame immediate = mixedActual(context, scene, context.watching, false, "absent renderer restored immediate");
        mixedCompare(standardExpected, immediate, "absent renderer restored immediate");
        mixedSettle(context);
        assertMixedRetained(context, scene, "absent renderer restored settled");
        Frame settled = mixedActual(context, scene, context.watching, true, "absent renderer restored settled");
        mixedCompare(standardExpected, settled, "absent renderer restored settled");
    }

    private static void mixedTerrainReplacement(Context context) throws Exception {
        var originalDispatcher = context.mc.getBlockRendererDispatcher();
        double oldY = context.camera.posY;
        context.camera.posY = context.camera.prevPosY = context.camera.lastTickPosY = 4.75;
        try {
            Mixed scene = mixedScene(context);
            byte[] standardExpected = mixedNativeReference(context, scene, context.watching, "mixed standard");
            measure(standardExpected, mixedNativeDraw(context, context.watching, "mixed standard native"),
                    0, 0, "mixed standard native");
            Frame standardFixed = mixedFixedNative(context, context.watching, "native fixed");
            mixedCompare(standardExpected, standardFixed, "native fixed versus reference");
            if (Config.entityInstancing()) checkCullOwnership(context, context.watching);
            mixedReload(context);
            assertMixedRetained(context, scene, "mixed standard retained");
            Frame retainedInstanced = mixedActual(context, scene, context.watching, true, "mixed standard retained");
            Frame retainedFixed = mixedFixedActual(context, scene, context.watching, true, "retained fixed");
            mixedCompare(standardFixed.combined(), retainedFixed, "retained fixed versus native fixed");
            mixedCompare(retainedFixed.combined(), retainedInstanced, "retained instanced versus fixed");
            mixedCompare(standardExpected, retainedInstanced, "mixed standard retained");

            for (int variant = 0; variant < 2; variant++) {
                String label = variant == 0 ? "mixed inherited" : "mixed shifted";
                var custom = new Watching(variant == 0 ? new Inherited() : new Shifted());
                putRenderer(custom);
                Frame immediate = mixedActual(context, scene, custom, false, label + " immediate");
                var installed = mixedData(context, 0);
                check(Arrays.equals(scene.unaffectedTerrain, mixedTerrain(context)), label + ": repeated frame needs no rebuild");
                check(installed == mixedData(context, 0) && mixedPending(context) == 0,
                        label + ": renderer-class tracking does not rebuild every frame");

                byte[] customExpected = mixedNativeReference(context, scene, custom, label);
                mixedCompare(customExpected, immediate, label + " immediate");
                mixedReload(context);
                assertMixedNative(context, scene, label + " settled");
                mixedCompare(customExpected, mixedActual(context, scene, custom, false, label + " settled"), label + " settled");

                putRenderer(context.watching);
                Frame restored = mixedActual(context, scene, context.watching, false, label + " restored immediate");
                mixedCompare(standardExpected, restored, label + " restored immediate");
                mixedSettle(context);
                assertMixedRetained(context, scene, label + " restored settled");
                mixedCompare(standardExpected, mixedActual(context, scene, context.watching, true, label + " restored settled"),
                        label + " restored settled");
            }
            mixedAbsentRenderer(context, scene, standardExpected);

            context.global.setWorldAndLoadRenderers(null);
            check(!registered(scene.first) && !registered(scene.second), "mixed world removal retires both banner registrations");
            var chunk = context.fixture.world.getChunkFromChunkCoords(0, 0);
            for (var old : new ArrayList<>(chunk.getTileEntityMap().values())) chunk.removeTileEntity(old.getPos());
            context.fixture.storage.set(POS.getX(), POS.getY(), POS.getZ(), Blocks.air.getDefaultState());
            context.fixture.storage.set(SECOND_POS.getX(), SECOND_POS.getY(), SECOND_POS.getZ(), Blocks.air.getDefaultState());
            context.fixture.storage.set(ORDINARY_POS.getX(), ORDINARY_POS.getY(), ORDINARY_POS.getZ(), Blocks.air.getDefaultState());
            context.fixture.storage.set(ENDER_POS.getX(), ENDER_POS.getY(), ENDER_POS.getZ(), Blocks.air.getDefaultState());
            chunk.getBlockStorageArray()[1] = null;
            check(NativeBuffer.getTotalAllocated() == context.baseline, "mixed world removal balances native outputs");
            System.out.println("BannerTerrainChecks: mixed ordinary/Ender/skull terrain, shared-section banners, immediate inherited/shifted/absent/restored frames passed");
        } finally {
            context.global.setWorldAndLoadRenderers(null);
            putRenderer(context.nativeRenderer);
            set(null, Config.class, "blockEntityBaking", true);
            set(context.mc, Minecraft.class, "blockRenderDispatcher", originalDispatcher);
            context.fixture.world.getChunkFromChunkCoords(0, 0).getBlockStorageArray()[1] = null;
            context.camera.posY = context.camera.prevPosY = context.camera.lastTickPosY = oldY;
            check(NativeBuffer.getTotalAllocated() == context.baseline, "mixed fixture restores native allocation balance");
        }
    }

    static void run(CpuMeshingTest.Fixture fixture, Minecraft mc, RenderGlobal global, EntityArmorStand camera,
            long baseline) throws Exception {
        var originalRenderer = (TileEntityBannerRenderer) renderers().get(TileEntityBanner.class);
        var context = new Context(fixture, mc, global, camera, originalRenderer, baseline);
        var uploaded = uploaded(mc.getTextureMapBlocks());
        var originalRegion = uploaded.get(BakedBlockEntities.BANNER);
        var oldSounds = mc.getSoundHandler();
        var oldCameraY = camera.posY;
        boolean oldBaking = Config.blockEntityBaking();
        var unsafe = (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null);
        set(mc, Minecraft.class, "mcSoundHandler", unsafe.allocateInstance(EnderTerrainChecks.SilentSounds.class));
        @SuppressWarnings("unchecked") var designs = (Map<String, Object>) field(TileEntityBannerRenderer.class, "DESIGNS").get(null);
        var originalDesigns = new HashMap<>(designs);
        camera.posY = camera.prevPosY = camera.lastTickPosY = 4.75;
        try {
            inventoryFallback(context);
            for (Kind kind : List.of(STANDING, WALL)) {
                var proofs = new byte[4][];
                int index = 0;
                for (String pattern : List.of("border", "stripe_bottom")) {
                    for (EnumDyeColor color : List.of(EnumDyeColor.GREEN, EnumDyeColor.RED)) {
                        var tile = tile(pattern, color);
                        install(context, kind, tile, kind.label(pattern + "/" + color));
                        check(Arrays.equals(checkedTerrain(global, camera), terrain(global, camera)),
                                kind.name() + ": nonzero caller GL state preserves retained pixels");
                        var phases = new Frame[PHASES.length];
                        for (int phaseIndex = 0; phaseIndex < PHASES.length; phaseIndex++) {
                            int phase = PHASES[phaseIndex];
                            if (phaseIndex > 0) for (int tick = PHASES[phaseIndex - 1]; tick < phase; tick++) fixture.world.tick();
                            phases[phaseIndex] = frame(context, context.watching, kind, tile, true,
                                    kind.label(pattern + "/" + color + " phase=" + phase));
                            check(data(global.getArgentumTerrain()).hasStaticBanner(tile), "static metadata survives animation");
                        }
                        check(!Arrays.equals(phases[0].combined(), phases[1].combined())
                                && !Arrays.equals(phases[1].combined(), phases[2].combined()),
                                kind.label(pattern + "/" + color + ": cloth animation continues across phases"));
                        proofs[index++] = phases[phases.length - 1].reference();
                    }
                }
                check(!Arrays.equals(proofs[0], proofs[2]) && !Arrays.equals(proofs[0], proofs[1])
                        && !Arrays.equals(proofs[2], proofs[3]), kind.name() + ": generated patterns and colors are visible");
                var last = tile("border", EnumDyeColor.GREEN);
                install(context, kind, last, kind.label("lifecycle"));
                var neighbour = tile("stripe_bottom", EnumDyeColor.RED);
                check(suppresses(last) && !suppresses(neighbour), kind.name() + ": scope is exact to the installed tile");
                reload(context, kind, last);
                remove(context, last, kind.label("removal"));
                retire(context, kind, kind.label("world retirement"));
            }
            var original = uploaded.get(BakedBlockEntities.BANNER);
            nativeCase(context, STANDING, tile("border", EnumDyeColor.GREEN), context.watching,
                    "disabled baking", true, false, original);
            nativeCase(context, STANDING, tile("border", EnumDyeColor.GREEN), context.watching,
                    "absent BANNER atlas region", false, true, original);
            nativeCase(context, STANDING, customTile("border", EnumDyeColor.GREEN), context.watching,
                    "custom tile before rebuild", false, false, original);
            nativeCase(context, STANDING, tile("border", EnumDyeColor.GREEN), new Watching(new Shifted()),
                    "custom renderer before rebuild", false, false, original);
            customRendererReplacement(context);
            mixedTerrainReplacement(context);
            System.out.println("BannerTerrainChecks: standing/wall, four patterned colors, three animation phases, "
                    + "direct/inventory/native fallbacks, custom replacement, reload/removal/retirement and GL/cache cleanup passed");
        } finally {
            context.global.setWorldAndLoadRenderers(null);
            putRenderer(originalRenderer);
            if (originalRegion != null) uploaded.put(BakedBlockEntities.BANNER, originalRegion);
            for (var entry : designs.entrySet()) {
                if (!originalDesigns.containsKey(entry.getKey())) {
                    var location = (ResourceLocation) field(entry.getValue().getClass(), "bannerTexture").get(entry.getValue());
                    mc.getTextureManager().deleteTexture(location);
                }
            }
            designs.clear();
            designs.putAll(originalDesigns);
            set(null, Config.class, "blockEntityBaking", oldBaking);
            set(mc, Minecraft.class, "mcSoundHandler", oldSounds);
            camera.posY = camera.prevPosY = camera.lastTickPosY = oldCameraY;
            check(NativeBuffer.getTotalAllocated() == baseline, "banner fixture restores native allocation balance");
        }
    }
}
