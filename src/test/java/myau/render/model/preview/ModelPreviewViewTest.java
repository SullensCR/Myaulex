package myau.render.model.preview;

import static org.junit.Assert.*;
import org.junit.Test;

public class ModelPreviewViewTest {
    @Test public void defaultsAreFrontTiltedAndClamped() {
        ModelPreviewView view = new ModelPreviewView(0, 10, 1);
        assertEquals(0f, view.yaw(), 0);
        assertEquals(10f, view.pitch(), 0);
        assertEquals(1f, view.zoom(), 0);
        assertEquals(ModelPreviewView.MAX_PITCH, new ModelPreviewView(0, 999, 1).pitch(), 0);
        assertEquals(ModelPreviewView.MIN_PITCH, new ModelPreviewView(0, -999, 1).pitch(), 0);
        assertEquals(ModelPreviewView.MAX_ZOOM, new ModelPreviewView(0, 0, 99).zoom(), 0);
        assertEquals(ModelPreviewView.MIN_ZOOM, new ModelPreviewView(0, 0, 0.01f).zoom(), 0);
    }

    @Test public void yawWrapsAndResetRestoresDefaults() {
        ModelPreviewView view = new ModelPreviewView(170, 0, 2);
        view.orbit(30, 0);
        assertEquals(-160f, view.yaw(), 0.0001f);
        view.orbit(-40, 0);
        assertEquals(160f, view.yaw(), 0.0001f);
        view.reset();
        assertEquals(ModelPreviewView.DEFAULT_YAW, view.yaw(), 0);
        assertEquals(ModelPreviewView.DEFAULT_PITCH, view.pitch(), 0);
        assertEquals(ModelPreviewView.DEFAULT_ZOOM, view.zoom(), 0);
    }

    @Test public void zoomAndOrbitRejectNonfinite() {
        ModelPreviewView view = new ModelPreviewView(0, 0, 1);
        assertThrows(IllegalArgumentException.class, () -> view.zoomBy(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> view.zoomBy(0));
        assertThrows(IllegalArgumentException.class, () -> view.orbit(Float.POSITIVE_INFINITY, 0));
        view.zoomBy(2);
        assertEquals(2f, view.zoom(), 0);
        view.zoomTo(99);
        assertEquals(ModelPreviewView.MAX_ZOOM, view.zoom(), 0);
    }
}
