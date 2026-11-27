package myau.module;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Categories for functional modules ported into V2. */
public final class ModuleCatalog {
    private static final Map<String, ModuleCategory> CATEGORIES;

    static {
        Map<String, ModuleCategory> categories = new LinkedHashMap<>();
        categories.put("AimAssist", ModuleCategory.COMBAT);
        categories.put("Aura", ModuleCategory.COMBAT);
        categories.put("AutoClicker", ModuleCategory.COMBAT);
        categories.put("Backtrack", ModuleCategory.COMBAT);
        categories.put("Blink", ModuleCategory.MOVEMENT);
        categories.put("AntiFireball", ModuleCategory.COMBAT);
        categories.put("Criticals", ModuleCategory.COMBAT);
        categories.put("Keep Sprint", ModuleCategory.MOVEMENT);
        categories.put("Sprint", ModuleCategory.MOVEMENT);
        categories.put("Speed", ModuleCategory.MOVEMENT);
        categories.put("Phase", ModuleCategory.MOVEMENT);
        categories.put("NoSlow", ModuleCategory.MOVEMENT);
        categories.put("Flight", ModuleCategory.MOVEMENT);
        categories.put("AutoTool", ModuleCategory.PLAYER);
        categories.put("Scaffold", ModuleCategory.PLAYER);
        categories.put("InventoryMove", ModuleCategory.PLAYER);
        categories.put("ChestStealer", ModuleCategory.PLAYER);
        categories.put("InventoryManager", ModuleCategory.PLAYER);
        categories.put("Velocity", ModuleCategory.COMBAT);
        categories.put("Fullbright", ModuleCategory.VISUALS);
        categories.put("Zoom", ModuleCategory.VISUALS);
        categories.put("FastPlace", ModuleCategory.UTILITIES);
        categories.put("Bridge Assist", ModuleCategory.UTILITIES);
        CATEGORIES = Collections.unmodifiableMap(categories);
    }

    private ModuleCatalog() {}

    public static ModuleCategory category(String moduleName) {
        return CATEGORIES.get(moduleName);
    }

    public static Map<String, ModuleCategory> categories() {
        return CATEGORIES;
    }
}
