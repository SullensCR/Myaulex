package myau.argentum.render.blockentity;

import net.minecraft.client.model.ModelBanner;
import net.minecraft.tileentity.TileEntity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks installed terrain data that contains successfully baked static banner
 * parts and limits native post/bar suppression to the world block-entity pass.
 * Direct TESR calls (inventory, probes, other owners) never consult this state.
 */
public final class BannerBaking {
    private static final Map<TileEntity, Integer> INSTALLED = new ConcurrentHashMap<>();
    private static final ThreadLocal<TileEntity> WORLD_RENDER = new ThreadLocal<>();

    private BannerBaking() { }

    /** Called when section data carrying a static banner becomes installed. */
    public static void install(TileEntity tile) {
        if (tile != null) INSTALLED.merge(tile, 1, Integer::sum);
    }

    /** Called when installed section data is retired; unadopted outputs never register. */
    public static void retire(TileEntity tile) {
        if (tile == null) return;
        INSTALLED.computeIfPresent(tile, (key, count) -> count <= 1 ? null : count - 1);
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

    /** True only for the tile currently rendered by the owned world block-entity pass. */
    public static boolean suppresses(TileEntity tile) {
        return tile != null && WORLD_RENDER.get() == tile && INSTALLED.containsKey(tile);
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
