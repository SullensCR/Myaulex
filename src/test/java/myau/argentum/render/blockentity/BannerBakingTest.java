package myau.argentum.render.blockentity;

import net.minecraft.client.model.ModelBanner;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.init.Bootstrap;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBanner;
import net.minecraft.util.BlockPos;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** CPU-only coverage of the static-banner gate: installed ownership, world-render nesting and flag restoration. */
public class BannerBakingTest {
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    @Test public void suppressionRequiresAnInstalledOwnerAtTheTopOfTheWorldScope() {
        var installed = new TileEntityBanner();
        var other = new TileEntityBanner();
        var uninstalled = new TileEntityBanner();
        BannerBaking.install(installed);
        try {
            assertFalse("outside the world pass nothing is suppressed", BannerBaking.suppresses(installed));
            assertFalse("uninstalled tiles never suppress", inScope(uninstalled));

            TileEntity previous = BannerBaking.enterWorldRender(installed);
            try {
                assertTrue("installed owner suppresses in its own scope", BannerBaking.suppresses(installed));
                assertFalse("a different tile in scope borrows nothing", BannerBaking.suppresses(other));

                TileEntity nested = BannerBaking.enterWorldRender(other);
                try {
                    assertFalse("non-owner top of stack suppresses the outer tile", BannerBaking.suppresses(installed));
                    assertFalse(BannerBaking.suppresses(other));

                    TileEntity reentered = BannerBaking.enterWorldRender(installed);
                    try {
                        assertTrue("re-entering the owner suppresses again", BannerBaking.suppresses(installed));
                    } finally {
                        BannerBaking.leaveWorldRender(reentered);
                    }
                    assertFalse("leaving the inner scope restores the nested tile", BannerBaking.suppresses(installed));
                } finally {
                    BannerBaking.leaveWorldRender(nested);
                }
                assertTrue("leaving the nested scope restores the outer owner", BannerBaking.suppresses(installed));
            } finally {
                BannerBaking.leaveWorldRender(previous);
            }
            assertFalse("the outermost leave clears the world scope", BannerBaking.suppresses(installed));
        } finally {
            BannerBaking.retire(installed);
        }
        assertFalse("retirement clears installed ownership", inScope(installed));
    }

    @Test public void repeatedInstallNeedsMatchingRetirement() {
        var tile = new TileEntityBanner();
        BannerBaking.install(tile);
        BannerBaking.install(tile);
        try {
            BannerBaking.retire(tile);
            assertTrue("one owner still keeps suppression installed", inScope(tile));
        } finally {
            BannerBaking.retire(tile);
        }
        assertFalse("the last owner retires suppression", inScope(tile));
        BannerBaking.retire(tile);
        assertFalse("retiring an uninstalled tile is a no-op", inScope(tile));
    }

    @Test public void rendererReplacementDisablesSuppressionUntilTheStandardRendererReturns() {
        var tile = new TileEntityBanner();
        var standard = new net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer();
        var custom = new net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer() { };
        BannerBaking.install(tile);
        try {
            assertFalse("installed standard renderer does not rebuild", BannerBaking.updateRenderer(tile, standard));
            assertTrue("standard renderer keeps installed suppression", inScope(tile));
            assertTrue("custom replacement needs a rebuild", BannerBaking.updateRenderer(tile, custom));
            assertFalse("custom replacement draws all native parts", inScope(tile));
            assertFalse("unchanged custom renderer does not rebuild again", BannerBaking.updateRenderer(tile, custom));
            assertTrue("standard renderer restoration needs a rebuild", BannerBaking.updateRenderer(tile, standard));
            assertTrue("restored standard renderer can suppress after installation", inScope(tile));
            assertTrue("removing the renderer needs a rebuild", BannerBaking.updateRenderer(tile, null));
            assertFalse("missing renderer cannot suppress", inScope(tile));
            assertTrue("renderer can be restored after removal", BannerBaking.updateRenderer(tile, standard));
        } finally {
            BannerBaking.retire(tile);
        }
    }

    @Test public void installedRendererUpdatesAreScopedAndReportedOnlyOnce() throws Exception {
        var settings = new WorldSettings(1L, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT);
        var current = new WorldClient(null, settings, 0, EnumDifficulty.NORMAL, new Profiler());
        var other = new WorldClient(null, settings, 0, EnumDifficulty.NORMAL, new Profiler());
        var local = new TileEntityBanner();
        var remote = new TileEntityBanner();
        local.setWorldObj(current);
        local.setPos(new BlockPos(4, 4, 4));
        remote.setWorldObj(other);
        remote.setPos(new BlockPos(20, 4, 4));
        var singleton = net.minecraft.client.Minecraft.class.getDeclaredField("theMinecraft");
        singleton.setAccessible(true);
        Object previousMinecraft = singleton.get(null);
        if (previousMinecraft == null) {
            var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            singleton.set(null, ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(net.minecraft.client.Minecraft.class));
        }
        TileEntityRendererDispatcher dispatcher;
        try { dispatcher = TileEntityRendererDispatcher.instance; }
        finally { singleton.set(null, previousMinecraft); }
        var field = TileEntityRendererDispatcher.class.getDeclaredField("mapSpecialRenderers");
        field.setAccessible(true);
        @SuppressWarnings("unchecked") var renderers = (Map<Class<?>, TileEntitySpecialRenderer<?>>) field.get(dispatcher);
        var standard = (TileEntityBannerRenderer) renderers.get(TileEntityBanner.class);
        var custom = new TileEntityBannerRenderer() { };
        BannerBaking.install(local);
        BannerBaking.install(remote);
        try {
            assertTrue("unchanged standard renderers do not rebuild", BannerBaking.updateInstalledRenderers(current).isEmpty());
            renderers.put(TileEntityBanner.class, custom);
            assertEquals("only the current-world installed banner changes", List.of(local.getPos()),
                    BannerBaking.updateInstalledRenderers(current));
            assertTrue("an unchanged custom renderer does not rebuild every frame",
                    BannerBaking.updateInstalledRenderers(current).isEmpty());
            assertEquals("the other world is tracked independently", List.of(remote.getPos()),
                    BannerBaking.updateInstalledRenderers(other));
            renderers.remove(TileEntityBanner.class);
            assertEquals("an absent renderer replaces stale installed geometry", List.of(local.getPos()),
                    BannerBaking.updateInstalledRenderers(current));
            renderers.put(TileEntityBanner.class, standard);
            assertEquals("standard restoration is reported", List.of(local.getPos()),
                    BannerBaking.updateInstalledRenderers(current));
            local.setWorldObj(null);
            renderers.put(TileEntityBanner.class, custom);
            assertTrue("detached and other-world tiles cannot affect the current world",
                    BannerBaking.updateInstalledRenderers(current).isEmpty());
            assertTrue("a null world has no installed terrain", BannerBaking.updateInstalledRenderers(null).isEmpty());
            BannerBaking.retire(local);
            assertTrue("retired tiles are not queried again", BannerBaking.updateInstalledRenderers(current).isEmpty());
            assertFalse("retirement clears installed ownership", inScope(local));
        } finally {
            renderers.put(TileEntityBanner.class, standard);
            BannerBaking.retire(local);
            BannerBaking.retire(remote);
        }
    }

    @Test public void renderWithoutStaticPartsRestoresExactFlagsAfterSuccessAndFailure() {
        var model = new ModelBanner();
        assertTrue(model.bannerStand.showModel);
        assertTrue(model.bannerTop.showModel);

        var calls = new AtomicInteger();
        BannerBaking.renderWithoutStaticParts(model, () -> {
            assertFalse("stand hidden during the draw", model.bannerStand.showModel);
            assertFalse("bar hidden during the draw", model.bannerTop.showModel);
            calls.incrementAndGet();
        });
        assertEquals(1, calls.get());
        assertTrue("originally visible stand restored", model.bannerStand.showModel);
        assertTrue("originally visible bar restored", model.bannerTop.showModel);

        model.bannerStand.showModel = false;
        model.bannerTop.showModel = true;
        BannerBaking.renderWithoutStaticParts(model, () -> {
            assertFalse(model.bannerStand.showModel);
            assertFalse(model.bannerTop.showModel);
        });
        assertFalse("originally hidden stand stays hidden", model.bannerStand.showModel);
        assertTrue("originally visible bar stays visible", model.bannerTop.showModel);

        model.bannerStand.showModel = true;
        model.bannerTop.showModel = false;
        var failure = assertThrows(IllegalStateException.class, () -> BannerBaking.renderWithoutStaticParts(model, () -> {
            assertFalse(model.bannerStand.showModel);
            assertFalse(model.bannerTop.showModel);
            throw new IllegalStateException("render failed");
        }));
        assertEquals("render failed", failure.getMessage());
        assertTrue("throwing draw restores the visible stand", model.bannerStand.showModel);
        assertFalse("throwing draw restores the hidden bar", model.bannerTop.showModel);
    }

    @Test public void nestedRenderWithoutStaticPartsStaysHiddenUntilTheOuterRestore() {
        var model = new ModelBanner();
        model.bannerStand.showModel = false;
        model.bannerTop.showModel = true;
        BannerBaking.renderWithoutStaticParts(model, () -> {
            assertFalse(model.bannerStand.showModel);
            assertFalse(model.bannerTop.showModel);
            BannerBaking.renderWithoutStaticParts(model, () -> {
                assertFalse(model.bannerStand.showModel);
                assertFalse(model.bannerTop.showModel);
            });
            assertFalse("the inner restore must not re-show the stand", model.bannerStand.showModel);
            assertFalse("the inner restore must not re-show the bar", model.bannerTop.showModel);
        });
        assertFalse("outer restore keeps the hidden stand hidden", model.bannerStand.showModel);
        assertTrue("outer restore keeps the visible bar visible", model.bannerTop.showModel);
    }

    private static boolean inScope(TileEntity tile) {
        TileEntity previous = BannerBaking.enterWorldRender(tile);
        try {
            return BannerBaking.suppresses(tile);
        } finally {
            BannerBaking.leaveWorldRender(previous);
        }
    }
}
