package myau.config;

import com.google.gson.JsonObject;
import java.util.Collection;

public final class SettingOverrides {
    private final JsonObject values;

    public SettingOverrides() { this(new JsonObject()); }
    private SettingOverrides(JsonObject values) { this.values = values.deepCopy(); }

    public SettingOverrides copy() { return new SettingOverrides(values); }
    public boolean has(SharedSetting<?> setting) { return values.has(setting.name()); }
    public <T> T value(SharedSetting<T> setting) {
        if (!has(setting)) throw new IllegalStateException("Setting inherits Client: " + setting.name());
        return setting.read(values.get(setting.name()));
    }
    public <T> void set(SharedSetting<T> setting, T value) { values.add(setting.name(), setting.write(value)); }
    public <T> void setJson(SharedSetting<T> setting, com.google.gson.JsonElement value) {
        set(setting,setting.read(value));
    }
    public void inherit(SharedSetting<?> setting) { values.remove(setting.name()); }

    public static SettingOverrides read(JsonObject values, Collection<SharedSetting<?>> settings) {
        for (SharedSetting<?> setting : settings)
            if (values.has(setting.name())) setting.read(values.get(setting.name()));
        return new SettingOverrides(values);
    }

    public void write(JsonObject destination, Collection<SharedSetting<?>> settings) {
        for (SharedSetting<?> setting : settings) destination.remove(setting.name());
        for (var entry : values.entrySet()) destination.add(entry.getKey(), entry.getValue().deepCopy());
    }

    public boolean sameValues(SettingOverrides other) { return values.equals(other.values); }
}
