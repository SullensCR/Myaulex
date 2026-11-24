package myau.property.properties;

import com.google.gson.JsonObject;
import java.util.function.BooleanSupplier;
import myau.config.EntityTargets;
import myau.property.Property;

/**
 * Targeting page row that opens the Entity Targets dialog. The selected types and
 * conditions persist in their own client.json section, so this property only shows
 * the count and never round-trips a value of its own.
 */
public final class EntityTargetsProperty extends Property<Integer> {
    private final EntityTargets targets;

    public EntityTargetsProperty(String name, EntityTargets targets) {
        super(name, targets.selectedCount(), value -> value != null && value >= 0, (BooleanSupplier) null);
        this.targets = targets;
    }

    public EntityTargets targets() {
        return targets;
    }

    /** Republished after the dialog commits so the row count follows the saved list. */
    public void refresh() {
        int count = targets.selectedCount();
        if (!Integer.valueOf(count).equals(getValue())) super.setValue(count);
    }

    @Override
    public String getValuePrompt() {
        return "Open Entity Targets";
    }

    @Override
    public String formatValue() {
        int count = targets.selectedCount();
        return count == 0 ? "&cNone" : "&a" + count + (count == 1 ? " type" : " types");
    }

    @Override
    public boolean parseString(String string) {
        return false;
    }

    @Override
    public boolean read(JsonObject jsonObject) {
        // The dialog's own section is read by EntityTargets before this property list runs.
        return true;
    }

    @Override
    public void write(JsonObject jsonObject) {
        // EntityTargets writes its section; this property adds no duplicate value.
    }
}
