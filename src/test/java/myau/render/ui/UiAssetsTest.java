package myau.render.ui;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

public class UiAssetsTest {
    @Test public void requestsShareOneDecodedImageAndUnloadDropsOwnership() {
        String path = "/assets/myau/accounts/add.png";
        var first = UiAssets.request(path);
        assertSame(first, UiAssets.request(path));
        assertSame(first.join(), UiAssets.image(path));
        UiAssets.unload();
        assertNotSame(first.join(), UiAssets.image(path));
    }

    @Test public void generatedAssetsArePreparedOnceOffTheCallingThread() {
        Object key = new Object();
        Thread caller = Thread.currentThread();
        AtomicInteger calls = new AtomicInteger();
        var first = UiAssets.generated(key, () -> {
            calls.incrementAndGet();
            assertNotSame(caller, Thread.currentThread());
            return new Object();
        });
        var second = UiAssets.generated(key, () -> { throw new AssertionError("duplicate preparation"); });
        assertSame(first.join(), second.join());
        assertEquals(1, calls.get());
    }

    @Test public void everyBootImageDecodesAndMissingImagesFailExplicitly() {
        var paths = UiAssets.essentialImages();
        assertEquals(paths.size(), paths.stream().distinct().count());
        for (String path : paths) {
            var image = UiAssets.image(path);
            assertTrue(path, image.getWidth() > 0 && image.getWidth() <= 2046);
            assertTrue(path, image.getHeight() > 0 && image.getHeight() <= 2046);
        }
        assertThrows(CompletionException.class, () -> UiAssets.image("/assets/myau/missing-test.png"));
    }
}
