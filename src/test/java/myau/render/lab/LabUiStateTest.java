package myau.render.lab;

import org.junit.Test;
import myau.render.ui.UiTransition;
import static org.junit.Assert.*;

public class LabUiStateTest {
    @Test public void modalBlocksLowerInputButKeepsModalCloseAction() {
        LabUiState state = new LabUiState();
        long now = 1_000_000_000L;
        LabUiState.Layout layout = state.layout(1100, 720, now);
        state.showModal(true, now);
        assertEquals("modal-block",state.hitTest(layout.viewport().x()+3,layout.viewport().y()+3,now));
        state.rebuildHits(layout, now + 300_000_000L);
        assertEquals("modal-block", state.hitTest(layout.viewport().x() + 3, layout.viewport().y() + 3, now + 300_000_000L));
        assertEquals("modal-close", state.hitTest(layout.modal().x() + layout.modal().width() - 50,
                layout.modal().y() + 30, now + 300_000_000L));
    }

    @Test public void modalCardMotionAndCloseHitUseTheSameAnimatedBounds() {
        LabUiState state = new LabUiState();
        long now = 1_500_000_000L;
        LabUiState.Layout layout = state.layout(1000, 700, now);
        state.showModal(true, now);
        LabRect start = state.modalBounds(layout, now);
        LabRect settled = state.modalBounds(layout, now + 300_000_000L);
        assertEquals(8, start.y() - layout.modal().y(), 0.001f);
        assertEquals(layout.modal().y(), settled.y(), 0.001f);
        state.rebuildHits(layout, now + 300_000_000L);
        assertEquals("modal-close", state.hitTest(settled.x() + settled.width() - 50,
                settled.y() + 30, now + 300_000_000L));
    }

    @Test public void popoverHasItsOwnerAndCanBeSelectedOutsideOwnerPanelClip() {
        LabUiState state = new LabUiState();
        long now = 2_000_000_000L;
        LabUiState.Layout layout = state.layout(900, 650, now);
        state.toggleMenu("font", now);
        state.rebuildHits(layout, now + 200_000_000L);
        float escapedX = layout.menu().x() + 250;
        assertTrue(escapedX > layout.typePanel().x() + layout.typePanel().width());
        assertEquals("menu:sn-pro", state.hitTest(escapedX, layout.menu().y() + 12, now + 200_000_000L));
        state.activate("menu:google-sans-flex", layout.menu().x(), layout, now + 200_000_000L);
        assertEquals("Google Sans Flex", state.selectedFont());
        assertEquals("font", state.openMenu());
        state.rebuildHits(layout, now + 500_000_000L);
        assertNull(state.openMenu());
    }

    @Test public void modalPopoverBelongsToModalAndDoesNotLetBackgroundMenuRiseAboveIt() {
        LabUiState state = new LabUiState();
        long now = 2_500_000_000L;
        LabUiState.Layout layout = state.layout(900, 650, now);
        state.toggleMenu("font", now);
        state.showModal(true, now);
        state.rebuildHits(layout, now + 300_000_000L);
        assertEquals("modal-block", state.hitTest(layout.modal().x() + layout.modal().width() + 3,
                layout.menu().y() + 8,
                now + 300_000_000L));
        state.activate("modal-dropdown", layout.modal().x() + 40, layout, now + 300_000_000L);
        state.rebuildHits(layout, now + 500_000_000L);
        assertEquals("modal-menu:sample-a", state.hitTest(layout.modal().x() + 40,
                layout.modal().y() + 190, now + 500_000_000L));
    }

    @Test public void escapeClosesModalThenDropdownThenWaitsForExitAnimation() {
        LabUiState state = new LabUiState();
        long now = 4_000_000_000L;
        state.toggleMenu("font", now);
        state.showModal(true, now);
        assertEquals(LabUiState.EscapeResult.CLOSED_MODAL, state.onEscape(now + 100_000_000L));
        assertFalse(state.modalShown());
        assertEquals(LabUiState.EscapeResult.CLOSED_MENU, state.onEscape(now + 110_000_000L));
        assertFalse(state.menuShown());
        assertEquals(LabUiState.EscapeResult.WAITING_FOR_TRANSITION, state.onEscape(now + 120_000_000L));
        assertEquals(LabUiState.EscapeResult.CLOSE_SCREEN, state.onEscape(now + 500_000_000L));
    }

    @Test public void escapeClosesModalOwnedDropdownBeforeTheModal() {
        LabUiState state = new LabUiState();
        long now = 4_500_000_000L;
        state.showModal(true, now);
        state.toggleMenu("modal", now);
        long settled = now + 300_000_000L;

        assertEquals(LabUiState.EscapeResult.CLOSED_MENU, state.onEscape(settled));
        assertTrue(state.modalShown());
        assertFalse(state.menuShown());
        assertEquals(LabUiState.EscapeResult.WAITING_FOR_TRANSITION, state.onEscape(settled));
        assertEquals(LabUiState.EscapeResult.CLOSED_MODAL, state.onEscape(settled + 300_000_000L));
        assertFalse(state.modalShown());
    }

    @Test public void modalBlocksWheelAndBlurReversesSmoothly() {
        LabUiState state = new LabUiState();
        long now = 5_000_000_000L;
        LabUiState.Layout layout = state.layout(500, 360, now);
        state.showModal(true, now);
        assertFalse(state.onScroll(42, layout, now + 300_000_000L));
        assertEquals(0, state.scroll(), 0.001f);
        state.showModal(false, now + 300_000_000L);
        assertFalse(state.onScroll(42, layout, now + 400_000_000L));
        assertTrue(state.onScroll(42, layout, now + 600_000_000L));
        state.layout(500,360,now+720_000_000L);
        assertEquals(42, state.scroll(), 0.001f);

        state=new LabUiState();
        state.activate("blur-toggle", layout.effectsPanel().x() + 30, layout, now);
        assertEquals(1, state.blurMix(now), 0.001f);
        assertEquals(0, state.blurMix(now + 200_000_000L), 0.001f);
        state.activate("blur-toggle", layout.effectsPanel().x() + 30, layout, now + 200_000_000L);
        assertEquals(0, state.blurMix(now + 200_000_000L), 0.001f);
        assertEquals(1, state.blurMix(now + 400_000_000L), 0.001f);
    }

    @Test public void popupHitRowsFollowVisibleGeometryAndClosingOwnerBlocksInput() {
        LabUiState state = new LabUiState();
        long now = 6_000_000_000L;
        LabUiState.Layout layout = state.layout(900, 650, now);
        state.toggleMenu("font", now);
        float x = layout.menu().x() + 250;
        float y = layout.menu().y() + 5;
        state.rebuildHits(layout, now + 80_000_000L);
        assertEquals("menu:sn-pro", state.hitTest(x, y, now + 80_000_000L));
        assertEquals("menu:google-sans-flex",state.hitTest(x,y+50,now+80_000_000L));
        state.rebuildHits(layout, now + 160_000_000L);
        assertEquals("menu:google-sans-flex", state.hitTest(x, y + 50, now + 160_000_000L));
        state.closeMenu(now + 160_000_000L);
        assertEquals("font", state.openMenu());
        assertTrue(state.menuProgress(now + 160_000_000L) > 0);
        assertEquals("transition-block",state.hitTest(x,y,now+180_000_000L));
        state.rebuildHits(layout, now + 400_000_000L);
        assertNull(state.openMenu());
    }

    @Test public void scrollIsClampedAndDraggedPanelStaysInsideViewport() {
        LabUiState state = new LabUiState();
        long now = 3_000_000_000L;
        LabUiState.Layout layout = state.layout(500, 360, now);
        assertTrue(layout.scrollMax() > 0);
        state.scrollBy(100_000, layout);
        assertEquals(layout.scrollMax(), state.scroll(), 0.001f);
        layout = state.layout(500, 360, now + 1);
        state.beginDrag("composition", 20, 20, layout.backPanel().x(), layout.backPanel().y());
        LabRect moved = state.dragTo(10_000, 10_000, layout.backPanel(), layout.viewport());
        assertEquals(layout.viewport().x() + layout.viewport().width() - moved.width(), moved.x(), 0.001f);
        assertEquals(layout.viewport().y() + layout.viewport().height() - moved.height(), moved.y(), 0.001f);
    }

    @Test public void compactLayoutScrollReachesTheEffectsPanelFooterAndDiagnostics() {
        LabUiState state = new LabUiState();
        long now = 3_500_000_000L;
        LabUiState.Layout layout = state.layout(500, 360, now);
        float diagnosticsBaseline = layout.effectsPanel().y() + 300;
        assertTrue(diagnosticsBaseline > layout.viewport().y() + layout.viewport().height());

        state.scrollBy(layout.scrollMax(), layout);
        LabUiState.Layout scrolled = state.layout(500, 360, now + 1);
        assertTrue(scrolled.effectsPanel().y() + scrolled.effectsPanel().height()
                <= scrolled.viewport().y() + scrolled.viewport().height());
        assertTrue(scrolled.effectsPanel().y() + 300 <= scrolled.viewport().y() + scrolled.viewport().height());
    }

    @Test public void textComparisonRemainsReachableAndBlocksUnderlyingPanelInput() {
        for (float width : new float[]{275, 500, 850, 1100}) {
            LabUiState state = new LabUiState();
            LabUiState.Layout layout = state.layout(width, 360, 0);
            assertTrue(layout.textPanel().y() >= layout.effectsPanel().y() + layout.effectsPanel().height());
            state.scrollBy(layout.scrollMax(), layout);
            layout = state.layout(width, 360, 1);
            assertTrue(layout.textPanel().y() + layout.textPanel().height()
                    <= layout.viewport().y() + layout.viewport().height());
            state.rebuildHits(layout, 1);
            assertEquals("screen", state.hitTest(layout.textPanel().x() + 30,
                    layout.textPanel().y() + layout.textPanel().height() - 30, 1));
        }
    }

    @Test public void textComparisonBlocksControlsOnACardDraggedUnderneathIt() {
        LabUiState state = new LabUiState();
        LabUiState.Layout layout = state.layout(1100, 720, 0);
        state.beginDrag("composition", layout.backPanel().x(), layout.backPanel().y(),
                layout.backPanel().x(), layout.backPanel().y());
        state.dragTo(layout.backPanel().x(), 10_000, layout.backPanel(), layout.viewport());
        layout = state.layout(1100, 720, 1);
        float x = layout.backPanel().x() + 30, y = layout.backPanel().y() + 239;
        assertTrue(layout.textPanel().contains(x, y));
        state.rebuildHits(layout, 1);
        assertEquals("screen", state.hitTest(x, y, 1));
    }

    @Test public void releasingPointerAndClosingSurfaceClearCaptureAndFocus() {
        LabUiState state = new LabUiState();
        state.focus("search");
        state.beginDrag("composition", 10, 10, 0, 0);
        assertNull(state.focused());
        assertEquals("composition", state.captured());
        state.releasePointer();
        assertNull(state.captured());
        state.focus("search");
        state.releaseCaptureAndFocus();
        assertNull(state.focused());
    }

    @Test public void reversingAnimationUsesElapsedTimeAndStartsAtCurrentValue() {
        UiTransition transition = new UiTransition(1_000_000_000L, 0);
        transition.set(true, 10_000_000_000L);
        float halfAt30Fps = transition.value(10_500_000_000L);
        float halfAt144Fps = transition.value(10_500_000_000L);
        assertEquals(halfAt30Fps, halfAt144Fps, 0.0001f);
        transition.set(false, 10_500_000_000L);
        assertEquals(halfAt30Fps, transition.value(10_500_000_000L), 0.0001f);
        assertTrue(transition.value(11_000_000_000L) < halfAt30Fps);
    }

    @Test public void diagnosticsAreSnapshottedAtMostOncePerSecond() {
        LabUiState state = new LabUiState();
        long now = 12_000_000_000L;
        assertTrue(state.diagnosticsDue(now));
        state.sampleDiagnostics("first", now);
        assertEquals("first", state.diagnosticsSnapshot());
        assertFalse(state.diagnosticsDue(now + 999_000_000L));
        assertTrue(state.diagnosticsDue(now + 1_000_000_000L));
    }
    @Test public void reducedAndOffSettleSpatialMotionAndTeardownDropsCaptures() {
        LabUiState state=new LabUiState();
        LabUiState.Layout layout=state.layout(900,650,0);
        state.showModal(true,0);
        state.mode(myau.render.ui.UiMotion.Mode.REDUCED);
        assertEquals(1,state.modalProgress(20_000_000),0);
        assertEquals(layout.modal().y(),state.modalBounds(layout,20_000_000).y(),0);
        state.showModal(false,20_000_000);
        assertEquals(.5f,state.modalProgress(70_000_000),.001f);
        state.mode(myau.render.ui.UiMotion.Mode.OFF);
        assertEquals(0,state.modalProgress(70_000_000),0);
        state.showModal(true,70_000_000);
        assertEquals(1,state.modalProgress(70_000_000),0);
        state.beginDrag("weight-slider",0,0,0,0);state.teardown();
        assertNull(state.captured());assertNull(state.presented());
        assertFalse(state.modalVisible(70_000_000));
    }
    @Test public void closingPopoverRejectsSelectionAndWheelUsesAccumulatedTarget() {
        LabUiState state=new LabUiState();LabUiState.Layout l=state.layout(900,650,0);
        state.toggleMenu("font",0);state.closeMenu(180_000_000);
        state.activate("menu:google-sans-flex",0,l,200_000_000);
        assertEquals("SN Pro",state.selectedFont());
        assertFalse(state.onScroll(42,l,200_000_000));
        assertTrue(state.onScroll(42,l,400_000_000));
        assertTrue(state.onScroll(42,l,410_000_000));
        state.layout(900,650,530_000_000);
        assertEquals(84,state.scroll(),.001f);
    }

    @Test public void keyboardFocusOnlyReachesTheTopVisibleOwner() {
        LabUiState state=new LabUiState();var l=state.layout(1100,720,0);state.rebuildHits(l,0);
        state.focusNext();assertEquals("blur-toggle",state.focused());state.activate(state.focused(),0,l,0);assertFalse(state.blurEnabled());
        state.showModal(true,0);state.rebuildHits(l,180_000_000);state.focusNext();assertEquals("modal-close",state.focused());
        state.toggleMenu("modal",180_000_000);state.rebuildHits(l,360_000_000);state.focusNext();assertEquals("modal-menu:sample-a",state.focused());
    }

}
