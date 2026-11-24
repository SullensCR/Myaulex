package myau.module.modules.combat;

import static org.junit.Assert.*;

import myau.module.Module;
import org.junit.Test;

public class CombatModulePortTest {
    @Test
    public void combatModulesAreRegisteredAsDisabledWithLegacyDefaults() {
        AimAssist aim = new AimAssist();
        AntiFireball fireball = new AntiFireball();
        Aura aura = new Aura();
        for (Module module : new Module[] {aim, fireball, aura}) {
            assertFalse(module.getName(), module.isEnabled());
        }
        assertEquals(15.0F, aim.hSpeed.getValue(), 0.0F);
        assertEquals(0.0F, aim.vSpeed.getValue(), 0.0F);
        assertEquals(50, (int) aim.aimRandomization.getValue());
        assertEquals(4.0F, aim.rangeMax.getValue(), 0.0F);
        assertEquals(60F, aim.fovMax.getValue(), 0F);
        assertFalse(aim.weaponOnly.getValue());
        assertEquals(5.0F, fireball.range.getValue(), 0.0F);
        assertEquals(360, (int) fireball.fov.getValue());
        assertTrue(fireball.rotations.getValue());
        assertTrue(fireball.swing.getValue());
        assertTrue(fireball.sharedSettings().contains(myau.config.ClientSettings.MOVEMENT_CORRECTION));
        assertEquals(0, (int) aura.mode.getValue());
        assertEquals(0, (int) aura.sort.getValue());
        assertEquals(2, (int) aura.autoBlock.getValue());
        assertEquals(10, (int) aura.autoBlockTargetCPS.getValue());
        assertEquals(6.0F, aura.autoBlockRange.getValue(), 0.0F);
        assertEquals(360, (int) aura.fov.getValue());
        assertEquals(10, (int) aura.targetCPS.getValue());
        assertEquals(150, (int) aura.switchDelay.getValue());
        assertEquals(2, (int) aura.rotations.getValue());
        assertTrue(aura.sharedSettings().contains(myau.config.ClientSettings.MOVEMENT_CORRECTION));
        assertEquals(0, (int) aura.smoothing.getValue());
        assertEquals(90, (int) aura.angleStep.getValue());
        assertTrue(aura.throughWalls.getValue());
        assertTrue(aura.allowMining.getValue());
        assertTrue(aura.weaponsOnly.getValue());
        assertTrue(aura.inventoryCheck.getValue());
        assertEquals(3.0F, aura.attackRange.getValue(), 0.0F);
        assertEquals(3.5F, aura.swingRange.getValue(), 0.0F);
        assertEquals(10, (int) aura.targetCPS.getValue());
    }

    @Test
    public void ncpAutoblockRoundTripsWithoutChangingExistingModeIndices() {
        Aura aura = new Aura();
        assertTrue(aura.autoBlock.parseString("ncp"));
        assertEquals(7, (int)aura.autoBlock.getValue());
        var saved = new com.google.gson.JsonObject();
        aura.autoBlock.write(saved);
        Aura restored = new Aura();
        assertTrue(restored.autoBlock.read(saved));
        assertEquals("NCP", restored.autoBlock.getModeString());
        assertEquals(2, (int)new Aura().autoBlock.getValue());
    }

    @Test
    public void onlyOrdinaryAutoblockModesRemainAndRemovedNamesLoadAsNone() {
        Aura aura = new Aura();
        assertArrayEquals(new String[] {"NONE", "VANILLA", "SPOOF", "HYPIXEL", "BLINK", "INTERACT", "SWAP", "NCP"},
                aura.autoBlock.getModes());
        for (String removed : new String[] {"FAKE", "LEGIT", "LAG_LEGIT", "LAG", "LAG_NEW"}) {
            assertTrue(aura.autoBlock.parseString(removed));
            assertEquals("NONE", aura.autoBlock.getModeString());
        }
    }
}
