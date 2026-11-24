package myau.property;

import com.google.gson.JsonObject;
import myau.config.Config;
import myau.module.Module;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public abstract class Property<T> {
    private final String name;
    private final T type;
    private final Predicate<T> validator;
    private final BooleanSupplier visibleChecker;
    private final BooleanSupplier enabledChecker;
    private T value;
    private Module owner;
    private Property<?> parent;
    private String displayName;

    protected Property(String name, Object value, BooleanSupplier visibleChecker) {
        this(name, value, null, visibleChecker);
    }

    protected Property(String name, Object value, Predicate<T> predicate, BooleanSupplier visibleChecker) {
        this(name, value, predicate, visibleChecker, null);
    }

    protected Property(String name, Object value, Predicate<T> predicate,
                       BooleanSupplier visibleChecker, BooleanSupplier enabledChecker) {
        this.name = name;
        this.type = (T) value;
        this.validator = predicate;
        this.visibleChecker = visibleChecker;
        this.enabledChecker = enabledChecker;
        this.value = (T) value;
        this.owner = null;
        this.displayName = null;
    }

    public String getName() {
        return this.name;
    }

    /**
     * Optional UI label. The persistence and command name remains {@link #getName()}.
     */
    public String getDisplayName() {
        return this.displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public abstract String getValuePrompt();

    public boolean isVisible() {
        return this.visibleChecker == null || this.visibleChecker.getAsBoolean();
    }

    public boolean isEnabled() {
        return this.enabledChecker == null || this.enabledChecker.getAsBoolean();
    }

    public T getValue() {
        return this.value;
    }

    public abstract String formatValue();

    public boolean setValue(Object object) {
        if (object == null || !this.type.getClass().isInstance(object) || (this.validator != null && !this.validator.test((T) object))) {
            return false;
        } else {
            this.value = (T) object;
            if (this.owner != null) {
                this.owner.verifyValue(this.name);
                Config.markDirty(this.owner);
            } else {
                Config.markClientDirty();
            }
            return true;
        }
    }

    public void parseString() {
    }

    public void setOwner(Module module) {
        this.owner = module;
    }

    public Property<?> getParent() {
        return parent;
    }

    /**
     * Adds explicit UI hierarchy metadata without changing the property's
     * existing visibility supplier.
     */
    @SuppressWarnings("unchecked")
    public <P extends Property<T>> P childOf(Property<?> parent) {
        this.parent = parent;
        return (P) this;
    }

    public abstract boolean parseString(String string);

    public abstract boolean read(JsonObject jsonObject);

    public abstract void write(JsonObject jsonObject);
}
