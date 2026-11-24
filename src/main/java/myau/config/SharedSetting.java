package myau.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import myau.module.Module;

public final class SharedSetting<T> {
    private final String name;
    private final String label;
    private final Function<ClientSettings, T> clientValue;
    private final Function<JsonElement, T> reader;
    private final Function<T, JsonElement> writer;
    private final T inactiveValue;
    private final List<Dependency<?>> dependencies;
    public record Snapshot(boolean available, JsonElement value) {}
    private record Dependency<P>(SharedSetting<P> setting, java.util.function.Predicate<P> condition) {
        boolean satisfied(ClientSettings client, SettingOverrides overrides) {
            return setting.available(client, overrides) && condition.test(setting.effective(client, overrides));
        }
    }

    public SharedSetting(String name, String label, Function<ClientSettings, T> clientValue,
                         Function<JsonElement, T> reader, Function<T, JsonElement> writer,
                         T inactiveValue, List<SharedSetting<Boolean>> parents) {
        this.name = Objects.requireNonNull(name);
        this.label = Objects.requireNonNull(label);
        this.clientValue = Objects.requireNonNull(clientValue);
        this.reader = Objects.requireNonNull(reader);
        this.writer = Objects.requireNonNull(writer);
        this.inactiveValue = Objects.requireNonNull(inactiveValue);
        this.dependencies = parents.stream().<Dependency<?>>map(parent ->
                new Dependency<>(Objects.requireNonNull(parent), Boolean.TRUE::equals)).toList();
    }

    private SharedSetting(SharedSetting<T> source, List<Dependency<?>> dependencies) {
        name=source.name;label=source.label;clientValue=source.clientValue;
        reader=source.reader;writer=source.writer;inactiveValue=source.inactiveValue;
        this.dependencies=List.copyOf(dependencies);
    }

    public <P> SharedSetting<T> requiring(SharedSetting<P> parent, java.util.function.Predicate<P> condition) {
        var next=new java.util.ArrayList<>(dependencies);
        next.add(new Dependency<>(Objects.requireNonNull(parent), Objects.requireNonNull(condition)));
        return new SharedSetting<>(this,next);
    }

    public static SharedSetting<Boolean> bool(String name, String label,
                                              Function<ClientSettings, Boolean> clientValue,
                                              List<SharedSetting<Boolean>> parents) {
        return new SharedSetting<>(name, label, clientValue, json -> {
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isBoolean())
                throw new IllegalArgumentException("Expected boolean for " + name);
            return json.getAsBoolean();
        }, JsonPrimitive::new, false, parents);
    }

    /** A mode-token scalar: Saved and overridden as one of the listed uppercase tokens. */
    public static SharedSetting<String> choice(String name, String label, List<String> choices,
                                               Function<ClientSettings, String> clientValue,
                                               List<SharedSetting<Boolean>> parents) {
        List<String> tokens = choices.stream()
                .map(token -> token.replace(' ', '_').toUpperCase(java.util.Locale.ROOT)).toList();
        if (tokens.isEmpty()) throw new IllegalArgumentException("A choice needs at least one token");
        return new SharedSetting<>(name, label, clientValue, json -> {
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString())
                throw new IllegalArgumentException("Expected a choice for " + name);
            String token = json.getAsString().trim().replace(' ', '_').toUpperCase(java.util.Locale.ROOT);
            if (!tokens.contains(token))
                throw new IllegalArgumentException("Unknown " + name + " choice: " + json.getAsString());
            return token;
        }, JsonPrimitive::new, tokens.get(0), parents);
    }

    /** A bounded whole-number scalar, validated by its own range on load and override. */
    public static SharedSetting<Integer> integer(String name, String label, int minimum, int maximum,
                                                 Function<ClientSettings, Integer> clientValue,
                                                 List<SharedSetting<Boolean>> parents) {
        return integer(name, label, minimum, maximum, minimum, clientValue, parents);
    }

    /** @param inactive value used while a dependency is unsatisfied; keep it the neutral default. */
    public static SharedSetting<Integer> integer(String name, String label, int minimum, int maximum,
                                                 int inactive,
                                                 Function<ClientSettings, Integer> clientValue,
                                                 List<SharedSetting<Boolean>> parents) {
        if (maximum < minimum || inactive < minimum || inactive > maximum)
            throw new IllegalArgumentException("Invalid range for " + name);
        return new SharedSetting<>(name, label, clientValue, json -> {
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isNumber())
                throw new IllegalArgumentException("Expected a number for " + name);
            int value;
            try {
                value = json.getAsBigDecimal().intValueExact();
            } catch (RuntimeException notWhole) {
                throw new IllegalArgumentException(name + " must be a whole number");
            }
            if (value < minimum || value > maximum)
                throw new IllegalArgumentException(name + " must be between " + minimum + " and " + maximum);
            return value;
        }, JsonPrimitive::new, inactive, parents);
    }

    public String name() { return name; }
    public String label() { return label; }
    public List<SharedSetting<?>> parents() {
        return dependencies.stream().<SharedSetting<?>>map(Dependency::setting).distinct().toList();
    }

    public T savedValue(ClientSettings client, SettingOverrides overrides) {
        return overrides != null && overrides.has(this) ? overrides.value(this) : clientValue.apply(client);
    }

    public boolean available(ClientSettings client, SettingOverrides overrides) {
        return dependencies.stream().allMatch(dependency -> dependency.satisfied(client, overrides));
    }

    public T effective(ClientSettings client, SettingOverrides overrides) {
        return available(client, overrides) ? savedValue(client, overrides) : inactiveValue;
    }

    public JsonElement savedJson(ClientSettings client, SettingOverrides overrides) {
        return write(savedValue(client,overrides));
    }

    public Snapshot snapshot(ClientSettings client, SettingOverrides overrides) {
        boolean available=available(client,overrides);
        return new Snapshot(available,write(available?savedValue(client,overrides):inactiveValue));
    }

    public T effective(ClientSettings client, Module module) {
        return effective(client, module != null && module.sharedSettings().contains(this)
                ? module.sharedOverrides() : (SettingOverrides) null);
    }

    T read(JsonElement value) { return Objects.requireNonNull(reader.apply(value)); }
    JsonElement write(T value) {
        JsonElement encoded = Objects.requireNonNull(writer.apply(Objects.requireNonNull(value)));
        read(encoded);
        return encoded.deepCopy();
    }
}
