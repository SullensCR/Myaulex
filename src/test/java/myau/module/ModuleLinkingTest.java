package myau.module;

import static org.junit.Assert.*;

import java.util.List;
import myau.property.PropertyManager;
import org.junit.After;
import org.junit.Test;
import myau.event.EventManager;

public final class ModuleLinkingTest {
    private static class Probe extends Module {
        int starts;
        int stops;
        boolean failOnDisable;
        Probe(String name) { super(name, false); }
        @Override public void onEnabled() { starts++; }
        @Override public void onDisabled() { stops++; if (failOnDisable) throw new IllegalStateException("probe"); }
    }
    private static final class ProbeA extends Probe { ProbeA() { super("A"); } }
    private static final class ProbeB extends Probe { ProbeB() { super("B"); } }
    private static final class ProbeC extends Probe { ProbeC() { super("C"); } }

    @After public void clearEvents() { EventManager.clear(); }

    @Test public void linksToggleAsCycleSafeGroupAndLockPreflightsWholeGroup() {
        ModuleManager manager = new ModuleManager(new PropertyManager());
        Probe a = new ProbeA(), b = new ProbeB(), c = new ProbeC();
        manager.register(a); manager.register(b); manager.register(c);
        manager.setLinkedModules(a, List.of(b));
        manager.setLinkedModules(b, List.of(a, c));
        manager.setLinkedModules(c, List.of(a, b));
        manager.start();

        assertTrue(a.toggle());
        assertTrue(a.isEnabled() && b.isEnabled() && c.isEnabled());
        assertEquals(1, a.starts); assertEquals(1, b.starts); assertEquals(1, c.starts);
        c.setLocked(true);
        assertFalse(a.toggle());
        assertTrue(a.isEnabled() && b.isEnabled() && c.isEnabled());
        c.setLocked(false);
        assertTrue(a.toggle());
        assertFalse(a.isEnabled() || b.isEnabled() || c.isEnabled());
    }

    @Test public void keyDispatchTogglesEachLinkedComponentOnceEvenWhenSeveralPeersShareKey() {
        ModuleManager manager = new ModuleManager(new PropertyManager());
        Probe a = new ProbeA(), b = new ProbeB(), c = new ProbeC();
        manager.register(a); manager.register(b); manager.register(c);
        manager.setLinkedModules(a, List.of(b));
        manager.setLinkedModules(b, List.of(a, c));
        a.setKey(19); c.setKey(19);
        manager.start();

        assertTrue(manager.toggleKey(19).isEmpty());
        assertEquals(1, a.starts); assertEquals(1, b.starts); assertEquals(1, c.starts);
        assertTrue(a.isEnabled() && b.isEnabled() && c.isEnabled());
        b.setLocked(true);
        assertEquals(List.of(a, c), List.copyOf(manager.toggleKey(19)));
        assertTrue(a.isEnabled() && b.isEnabled() && c.isEnabled());
    }

    @Test public void directStateChangesStillWorkUnderLockAndGroupCleanupContinuesAfterCallbackFailure() {
        ModuleManager manager = new ModuleManager(new PropertyManager());
        Probe a = new ProbeA(), b = new ProbeB();
        manager.register(a); manager.register(b);
        manager.setLinkedModules(a, List.of(b));
        manager.start();
        a.setLocked(true);
        a.setEnabled(true);
        assertTrue(a.isEnabled());
        assertFalse(b.isEnabled());

        a.setLocked(false);
        a.setEnabled(false);
        a.failOnDisable = true;
        a.toggle();
        try { a.toggle(); fail("expected callback failure"); }
        catch (IllegalStateException expected) { assertEquals("probe", expected.getMessage()); }
        assertFalse(a.isEnabled() || b.isEnabled());
        assertEquals(1, b.stops);
    }
}
