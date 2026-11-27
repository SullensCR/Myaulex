package myau.argentum.render.terrain;

import myau.argentum.render.blockentity.BannerBaking;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import net.minecraft.init.Bootstrap;
import net.minecraft.tileentity.TileEntityBanner;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class BannerSectionAdoptionLifecycleTest {
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    @Test public void queuedDataSuppressesOnlyAfterAdoptionAndInsideOwnedWorldRender() {
        var tile = new TileEntityBanner();
        var data = bannerData(tile);
        try {
            assertFalse("queued data does not suppress", requiresSuppression(tile));
            data.adopt();
            data.adopt();
            assertTrue("installed data suppresses the owned world pass", requiresSuppression(tile));
            assertFalse("direct renderer calls stay unsuppressed", BannerBaking.suppresses(tile));
            data.close();
            assertFalse("repeated adoption registered only once", requiresSuppression(tile));
            data.close();
        } finally {
            data.close();
        }
        assertFalse("retirement clears suppression", requiresSuppression(tile));
    }

    @Test public void closeBeforeAdoptNeverRegistersOrLeaks() {
        var tile = new TileEntityBanner();
        var data = bannerData(tile);
        try {
            data.close();
            assertThrows("closed data cannot be adopted", IllegalStateException.class, data::adopt);
            data.close();
            assertFalse("closed-before-adopt data never registers", requiresSuppression(tile));
            assertFalse(BannerBaking.suppresses(tile));
        } finally {
            data.close();
        }
    }

    @Test public void independentlyAdoptedOwnersKeepSuppressionUntilTheLastClose() {
        var tile = new TileEntityBanner();
        var first = bannerData(tile);
        var second = bannerData(tile);
        try {
            first.adopt();
            second.adopt();
            assertTrue(requiresSuppression(tile));
            first.close();
            assertTrue("remaining owner keeps suppression installed", requiresSuppression(tile));
            second.close();
            assertFalse("final owner retirement clears suppression", requiresSuppression(tile));
        } finally {
            first.close();
            second.close();
        }
    }

    private static PrimitiveBuiltRenderSectionData bannerData(TileEntityBanner tile) {
        var data = new PrimitiveBuiltRenderSectionData();
        data.retainStaticBanner(tile);
        data.bake();
        return data;
    }

    private static boolean requiresSuppression(TileEntityBanner tile) {
        var previous = BannerBaking.enterWorldRender(tile);
        try {
            return BannerBaking.suppresses(tile);
        } finally {
            BannerBaking.leaveWorldRender(previous);
        }
    }
}
