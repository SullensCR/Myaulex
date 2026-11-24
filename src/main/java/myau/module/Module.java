package myau.module;

import myau.config.Config;
import myau.Myau;

public abstract class Module {
    private final String name;
    private boolean enabled;
    private boolean operational;
    private boolean started;
    private int key;
    private boolean locked;
    private ModuleManager manager;
    private final java.util.List<myau.config.SharedSetting<?>> sharedSettings = new java.util.ArrayList<>();
    private myau.config.SettingOverrides sharedOverrides = new myau.config.SettingOverrides();
    private java.util.Map<myau.config.SharedSetting<?>,myau.config.SharedSetting.Snapshot> sharedState = java.util.Map.of();

    protected final void useClientSettings(myau.config.SharedSetting<?>... settings) {
        if (started) throw new IllegalStateException("Register shared settings before starting the module");
        for (var setting : settings) {
            if (sharedSettings.stream().anyMatch(existing -> existing.name().equals(setting.name())))
                throw new IllegalArgumentException("Duplicate shared setting: " + setting.name());
            if (!sharedSettings.containsAll(setting.parents()))
                throw new IllegalArgumentException("Register shared parents before their children");
            sharedSettings.add(setting);
        }
    }

    public final java.util.List<myau.config.SharedSetting<?>> sharedSettings() {
        return java.util.List.copyOf(sharedSettings);
    }

    public final myau.config.SettingOverrides sharedOverrides() { return sharedOverrides.copy(); }

    public final void setSharedOverrides(myau.config.SettingOverrides values) {
        var encoded = new com.google.gson.JsonObject();
        values.write(encoded, sharedSettings);
        var next = myau.config.SettingOverrides.read(encoded, sharedSettings);
        if (sharedOverrides.sameValues(next)) return;
        sharedOverrides = next;
        if (Myau.ready()) refreshSharedSettings(Myau.settings());
        Config.markDirty(this);
    }

    public final void refreshSharedSettings(myau.config.ClientSettings client) {
        var next=new java.util.LinkedHashMap<myau.config.SharedSetting<?>,myau.config.SharedSetting.Snapshot>();
        for (var setting:sharedSettings) next.put(setting,setting.snapshot(client,sharedOverrides));
        boolean changed=!sharedState.isEmpty() && !sharedState.equals(next);
        sharedState=java.util.Map.copyOf(next);
        if (Myau.ready() && (changed || Myau.overlayActive() && !Myau.gameplayAllowed(this))) Myau.releaseOwner(this);
    }

    protected Module(String name, boolean enabled) {
        this.name = name;
        this.enabled = enabled;
        useClientSettings(myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS);
    }

    public final ModuleCategory category() { return ModuleCatalog.category(name); }

    public final String getName() { return name; }
    public final boolean isEnabled() { return enabled; }
    public final boolean isOperational() { return operational; }
    public final boolean isLocked() { return locked; }

    public final void setLocked(boolean value) {
        if (locked != value) {
            locked = value;
            Config.markDirty(this);
        }
    }

    final void setManager(ModuleManager value) { manager = value; }

    public final void start() {
        if (Myau.ready()) refreshSharedSettings(Myau.settings());
        started = true;
        refreshOperationalState();
    }

    public final void stop() {
        started = false;
        try {
            refreshOperationalState();
        } finally {
            Myau.releaseOwner(this);
        }
    }

    public final void setEnabled(boolean value) {
        if (value == enabled) {
            return;
        }
        enabled = value;
        try {
            refreshOperationalState();
        } finally {
            Config.markDirty(this);
        }
    }

    public final void refreshOperationalState() {
        boolean nextOperational = started && enabled && (manager == null || !manager.isConnectionSuspended());
        if (nextOperational == operational) {
            return;
        }
        operational = nextOperational;
        if (nextOperational) {
            enableOrRelease();
        } else {
            disableAndRelease();
        }
    }

    private void enableOrRelease() {
        try {
            onEnabled();
        } catch (RuntimeException | Error failure) {
            operational = false;
            Myau.releaseOwner(this);
            throw failure;
        }
    }

    public final boolean toggle() {
        if (locked) return false;
        if (manager != null) return manager.toggle(this);
        setEnabled(!enabled);
        return true;
    }

    public final int getKey() { return key; }

    public final void setKey(int value) {
        if (key != value) {
            key = value;
            Config.markKeybindDirty();
        }
    }

    private void disableAndRelease() {
        try {
            onDisabled();
        } finally {
            Myau.releaseOwner(this);
        }
    }

    public void onEnabled() {}
    public void onDisabled() {}

    /** Called before the old player/world is replaced. Does not change saved preferences. */
    public void resetSession() {
        if (operational) {
            disableAndRelease();
        }
    }

    public void verifyValue(String name) {
        if (operational) {
            disableAndRelease();
            enableOrRelease();
        }
    }

    public String[] getSuffix() { return new String[0]; }
}
