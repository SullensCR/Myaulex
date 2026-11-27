package myau.module;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Locale;
import java.util.Map;
import myau.module.modules.combat.AimAssist;
import myau.module.modules.combat.AntiFireball;
import myau.module.modules.combat.Aura;
import myau.module.modules.movement.Blink;
import myau.module.modules.movement.KeepSprint;
import myau.module.modules.movement.Sprint;
import myau.module.modules.player.AutoTool;
import myau.module.modules.combat.Velocity;
import myau.module.modules.utilities.FastPlace;
import org.junit.Test;

public class ModuleCategoryTest {
    @Test
    public void catalogMatchesFunctionalPackagesAndExistingDisplayNames() {
        Map<String, Class<? extends Module>> modules = Map.of("AimAssist",
                AimAssist.class, "AntiFireball", AntiFireball.class, "Aura", Aura.class, "Keep Sprint",
                KeepSprint.class, "Sprint", Sprint.class, "AutoTool",
                AutoTool.class, "Velocity", Velocity.class, "FastPlace", FastPlace.class);
        Map<String, ModuleCategory> expected = Map.of("AimAssist",
                ModuleCategory.COMBAT, "AntiFireball", ModuleCategory.COMBAT, "Aura", ModuleCategory.COMBAT,
                "Keep Sprint", ModuleCategory.MOVEMENT, "Sprint",
                ModuleCategory.MOVEMENT, "AutoTool", ModuleCategory.PLAYER, "Velocity",
                ModuleCategory.COMBAT, "FastPlace", ModuleCategory.UTILITIES);

        assertEquals(23, ModuleCatalog.categories().size());
        assertNull("The retired delay modules leave the catalog", ModuleCatalog.category("NoHitDelay"));
        assertNull(ModuleCatalog.category("NoJumpDelay"));
        assertEquals(ModuleCategory.VISUALS, ModuleCatalog.category("Fullbright"));
        assertEquals(ModuleCategory.VISUALS, ModuleCatalog.category("Zoom"));
        assertEquals("myau.module.modules.visuals",
                myau.module.modules.visuals.Zoom.class.getPackageName());
        assertEquals(ModuleCategory.COMBAT, ModuleCatalog.category("Criticals"));
        assertEquals(ModuleCategory.MOVEMENT, ModuleCatalog.category("NoSlow"));
        assertEquals(ModuleCategory.MOVEMENT, ModuleCatalog.category("Flight"));
        assertEquals(ModuleCategory.MOVEMENT, ModuleCatalog.category("Phase"));
        assertEquals(ModuleCategory.MOVEMENT, ModuleCatalog.category("Speed"));
        assertEquals(ModuleCategory.MOVEMENT, ModuleCatalog.category("Blink"));
        assertEquals("myau.module.modules.movement", Blink.class.getPackageName());
        for (Map.Entry<String, Class<? extends Module>> entry : modules.entrySet()) {
            ModuleCategory category = ModuleCatalog.category(entry.getKey());
            assertEquals(expected.get(entry.getKey()), category);
            assertEquals("myau.module.modules." + category.name().toLowerCase(Locale.ROOT),
                    entry.getValue().getPackageName());
        }
        assertEquals(ModuleCategory.COMBAT, ModuleCatalog.category("AutoClicker"));
        assertEquals("myau.module.modules.combat", myau.module.modules.combat.AutoClicker.class.getPackageName());
        assertEquals(ModuleCategory.COMBAT, ModuleCatalog.category("Backtrack"));
        assertEquals("myau.module.modules.combat", myau.module.modules.combat.Backtrack.class.getPackageName());
        assertEquals(ModuleCategory.UTILITIES, ModuleCatalog.category("Bridge Assist"));
        assertEquals("myau.module.modules.utilities", myau.module.modules.utilities.BridgeAssist.class.getPackageName());
        assertEquals(ModuleCategory.PLAYER, ModuleCatalog.category("InventoryMove"));
        assertEquals("myau.module.modules.player", myau.module.modules.player.InventoryMove.class.getPackageName());
        assertEquals(ModuleCategory.PLAYER, ModuleCatalog.category("ChestStealer"));
        assertEquals("myau.module.modules.player", myau.module.modules.player.ChestStealer.class.getPackageName());
        assertEquals(ModuleCategory.PLAYER, ModuleCatalog.category("InventoryManager"));
        assertEquals("myau.module.modules.player", myau.module.modules.player.InventoryManager.class.getPackageName());
        assertNull(ModuleCatalog.category("unknown"));
    }
}
