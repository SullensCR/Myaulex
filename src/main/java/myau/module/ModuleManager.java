package myau.module;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.function.Consumer;

import myau.event.EventManager;
import myau.property.Property;
import myau.property.PropertyManager;

/** Registration order is lifecycle order; names are presentation-independent lookup keys. */
public final class ModuleManager {
    private final Map<Class<?>, Module> modules = new LinkedHashMap<>();
    private final Map<String, Module> names = new LinkedHashMap<>();
    private final PropertyManager properties;
    private final Map<Module, LinkedHashSet<Module>> links = new LinkedHashMap<>();

    private boolean connectionSuspended;
    public boolean isConnectionSuspended() { return connectionSuspended; }
    public void setConnectionSuspended(boolean value) {
        if (connectionSuspended == value) return;
        connectionSuspended = value;
        Throwable failure = null;
        for (Module module : modules.values()) {
            try { module.refreshOperationalState(); }
            catch (RuntimeException | Error problem) {
                if (failure == null) failure = problem; else if (failure != problem) failure.addSuppressed(problem);
            }
        }
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
    }

    public ModuleManager(PropertyManager properties) {
        this.properties = properties;
    }

    public static String key(String value) {
        return value.replace(" ", "").replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
    }

    public void register(Module module) {
        String key = key(module.getName());
        if (names.containsKey(key) || modules.containsKey(module.getClass())) {
            throw new IllegalArgumentException("Duplicate module");
        }

        ArrayList<Property<?>> moduleProperties = new ArrayList<>();
        try {
            for (var field : module.getClass().getDeclaredFields()) {
                if (!Property.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                field.setAccessible(true);
                Property<?> property = (Property<?>) field.get(module);
                property.setOwner(module);
                moduleProperties.add(property);
            }
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }

        properties.register(module, moduleProperties);
        module.setManager(this);
        modules.put(module.getClass(), module);
        names.put(key, module);
        links.put(module, new LinkedHashSet<>());
        EventManager.register(module);
    }

    public Module getModule(String name) {
        return names.get(key(name));
    }

    public <T extends Module> T getModule(Class<T> type) {
        return type.cast(modules.get(type));
    }

    public Collection<Module> modules() {
        return Collections.unmodifiableCollection(modules.values());
    }

    public Collection<Module> ordinaryModules() {
        return modules();
    }

    public Set<Module> linkedModules(Module module) {
        requireRegistered(module);
        return Collections.unmodifiableSet(new LinkedHashSet<>(links.get(module)));
    }

    /** Replaces direct peers symmetrically; editing links never changes enabled state. */
    public void setLinkedModules(Module module, Collection<Module> peers) {
        requireRegistered(module);
        LinkedHashSet<Module> next = new LinkedHashSet<>();
        for (Module peer : peers) {
            requireRegistered(peer);
            if (peer == module) throw new IllegalArgumentException("A module cannot link to itself");
            next.add(peer);
        }
        for (Module old : new LinkedHashSet<>(links.get(module))) links.get(old).remove(module);
        links.get(module).clear();
        for (Module peer : next) {
            links.get(module).add(peer);
            links.get(peer).add(module);
        }
        myau.config.Config.markDirty(module);
    }

    /** Loads a complete profile graph without toggling modules or persisting during the load. */
    public void loadLinkedModules(Map<Module, ? extends Collection<Module>> graph) {
        links.values().forEach(Set::clear);
        for (Map.Entry<Module, ? extends Collection<Module>> entry : graph.entrySet()) {
            Module module = entry.getKey();
            if (!links.containsKey(module)) continue;
            for (Module peer : entry.getValue()) {
                if (peer != module && links.containsKey(peer)) {
                    links.get(module).add(peer);
                    links.get(peer).add(module);
                }
            }
        }
    }

    public boolean toggle(Module module) {
        requireRegistered(module);
        Set<Module> group = component(module);
        if (group.stream().anyMatch(Module::isLocked)) return false;
        boolean target = !module.isEnabled();
        Throwable failure = null;
        for (Module member : group) {
            try {
                member.setEnabled(target);
            } catch (RuntimeException | Error callbackFailure) {
                if (failure == null) failure = callbackFailure;
                else if (failure != callbackFailure) failure.addSuppressed(callbackFailure);
            }
        }
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
        return true;
    }

    public Set<Module> toggleKey(int key) {
        Set<Module> handled = new LinkedHashSet<>();
        Set<Module> blocked = new LinkedHashSet<>();
        Throwable failure = null;
        for (Module module : modules.values()) {
            if (module.getKey() != key) continue;
            Set<Module> group = component(module);
            if (handled.contains(module)) continue;
            handled.addAll(group);
            if (group.stream().anyMatch(Module::isLocked)) {
                for (Module member : group) if (member.getKey() == key) blocked.add(member);
                continue;
            }
            try {
                toggle(module);
            } catch (RuntimeException | Error callbackFailure) {
                if (failure == null) failure = callbackFailure;
                else if (failure != callbackFailure) failure.addSuppressed(callbackFailure);
            }
        }
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
        return Collections.unmodifiableSet(blocked);
    }

    public boolean isToggleLocked(Module module) {
        requireRegistered(module);
        return component(module).stream().anyMatch(Module::isLocked);
    }

    private Set<Module> component(Module start) {
        LinkedHashSet<Module> result = new LinkedHashSet<>();
        ArrayList<Module> pending = new ArrayList<>();
        pending.add(start);
        for (int i = 0; i < pending.size(); i++) {
            Module current = pending.get(i);
            if (result.add(current)) pending.addAll(links.get(current));
        }
        return result;
    }

    private void requireRegistered(Module module) {
        if (!links.containsKey(module)) throw new IllegalArgumentException("Module is not registered");
    }

    public void start() {
        modules.values().forEach(Module::start);
    }

    public void refresh() {
        modules.values().forEach(Module::refreshOperationalState);
    }

    public void resetSession() {
        cleanModules(modules.values(), Module::resetSession);
    }

    public void stop() {
        var reverse = new ArrayList<>(modules.values());
        Collections.reverse(reverse);
        cleanModules(reverse, Module::stop);
    }

    private static void cleanModules(Iterable<Module> modules, Consumer<Module> cleanup) {
        RuntimeException failure = null;
        for (Module module : modules) {
            try {
                try {
                    cleanup.accept(module);
                } finally {
                    myau.Myau.releaseOwner(module);
                }
            } catch (RuntimeException callbackFailure) {
                if (failure == null) failure = callbackFailure;
                else if (failure != callbackFailure) failure.addSuppressed(callbackFailure);
            }
        }
        if (failure != null) throw failure;
    }
}
