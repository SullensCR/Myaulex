package myau.render.menu;
import org.junit.Test;
import static org.junit.Assert.*;
public class GuestShortcutTest {
    @Test public void threeDiscretePressesWithinTwoSecondsOpenConfirmation() {
        var shortcut = new GuestShortcut();
        assertFalse(shortcut.press(0, false)); assertFalse(shortcut.press(1, true));
        assertFalse(shortcut.press(1_000_000_000L, false)); assertTrue(shortcut.press(2_000_000_000L, false));
        assertFalse(shortcut.press(2_000_000_001L, false));
    }
    @Test public void timeoutAndCancellationResetTheSequence() {
        var shortcut = new GuestShortcut();
        assertFalse(shortcut.press(0, false)); assertFalse(shortcut.press(3_000_000_000L, false));
        shortcut.reset(); assertFalse(shortcut.press(3_000_000_001L, false));
        assertFalse(shortcut.press(3_000_000_002L, false)); assertTrue(shortcut.press(3_000_000_003L, false));
    }
}
