package myau.argentum.render.blockentity;

import net.minecraft.client.model.ModelBanner;
import net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBanner;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks installed terrain data that contains successfully baked static banner
 * parts and limits native post/bar suppression to the world block-entity pass.
 * Direct TESR calls (inventory, probes, other owners) never consult this state.
 */
public final class BannerBaking {
    private static final Map<TileEntity, Integer> INSTALLED = new ConcurrentHashMap<>();
    private static final Map<TileEntity, Class<?>> RENDERERS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<TileEntity> WORLD_RENDER = new ThreadLocal<>();

    private BannerBaking() { }

    /** Called when section data carrying a static banner becomes installed. */
    public static void install(TileEntity tile) {
        if (tile != null) {
            INSTALLED.merge(tile, 1, Integer::sum);
            if (tile instanceof TileEntityBanner) RENDERERS.put(tile, TileEntityBannerRenderer.class);
        }
    }

    /** Called when installed section data is retired; unadopted outputs never register. */
    public static void retire(TileEntity tile) {
        if (tile == null) return;
        INSTALLED.computeIfPresent(tile, (key, count) -> count <= 1 ? null : count - 1);
    }

    /** Returns true when a banner renderer change needs fresh section geometry. */
    public static boolean updateRenderer(TileEntity tile, TileEntitySpecialRenderer<?> renderer) {
        if (!(tile instanceof TileEntityBanner)) return false;
        Class<?> current = renderer == null ? null : renderer.getClass();
        synchronized (RENDERERS) {
            boolean known = RENDERERS.containsKey(tile);
            Class<?> previous = RENDERERS.put(tile, current);
            return known && previous != current;
        }
    }

    /** Returns current-world banners whose changed renderer requires replacement of installed section geometry. */
    public static List<BlockPos> updateInstalledRenderers(World world) {
        if (world == null) return List.of();
        List<BlockPos> changed = null;
        for (TileEntity tile : INSTALLED.keySet()) {
            if (tile.getWorld() != world) continue;
            var renderer = TileEntityRendererDispatcher.instance.getSpecialRenderer(tile);
            if (updateRenderer(tile, renderer)) {
                if (changed == null) changed = new ArrayList<>();
                changed.add(tile.getPos());
            }
        }
        return changed == null ? List.of() : changed;
    }

    public static TileEntity enterWorldRender(TileEntity tile) {
        TileEntity previous = WORLD_RENDER.get();
        WORLD_RENDER.set(tile);
        return previous;
    }

    public static void leaveWorldRender(TileEntity previous) {
        if (previous == null) WORLD_RENDER.remove();
        else WORLD_RENDER.set(previous);
    }

    /** True only for the compatible tile currently rendered by the owned world block-entity pass. */
    public static boolean suppresses(TileEntity tile) {
        if (tile == null || WORLD_RENDER.get() != tile || !INSTALLED.containsKey(tile)) return false;
        synchronized (RENDERERS) {
            return !RENDERERS.containsKey(tile) || RENDERERS.get(tile) == TileEntityBannerRenderer.class;
        }
    }

    /**
     * Hides the shared model's post and bar for the duration of the draw and
     * restores their original flags even when the renderer throws.
     */
    public static void renderWithoutStaticParts(ModelBanner model, Runnable render) {
        boolean stand = model.bannerStand.showModel;
        boolean top = model.bannerTop.showModel;
        model.bannerStand.showModel = false;
        model.bannerTop.showModel = false;
        try {
            render.run();
        } finally {
            model.bannerStand.showModel = stand;
            model.bannerTop.showModel = top;
        }
    }
}
