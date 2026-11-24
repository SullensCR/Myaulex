package myau.property;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import myau.module.Module;

public final class PropertyManager {
    private final Map<Class<?>, List<Property<?>>> properties = new LinkedHashMap<>();

    public void register(Module module, List<Property<?>> moduleProperties) {
        properties.put(module.getClass(), List.copyOf(moduleProperties));
    }

    public List<Property<?>> propertiesFor(Module module) {
        return properties.getOrDefault(module.getClass(), Collections.emptyList());
    }

    public Property<?> getProperty(Module module, String name) {
        for (Property<?> property : propertiesFor(module)) {
            if (property.getName().replace("-", "").equalsIgnoreCase(name.replace("-", ""))) {
                return property;
            }
        }
        return null;
    }
}
