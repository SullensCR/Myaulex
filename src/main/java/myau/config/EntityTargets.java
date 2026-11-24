package myau.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayer;

/**
 * Client-wide Entity Targets selection: stable entity type identifiers plus the
 * conditions that apply to each selected type. Menu labels and ordering are
 * presentation only; saved data never stores menu indexes.
 */
public final class EntityTargets {
    /** Enabled conditions on one type must all pass (AND). */
    public record Condition(String name, boolean outside, boolean attacked) {
        public static final Condition EMPTY = new Condition("", false, false);

        public boolean enabled() {
            return !name.isBlank() || outside || attacked;
        }
    }

    /** 1.8.9 living type identifiers offered by the selector, in menu order. */
    private static final List<String> AVAILABLE = List.of(
            "Player", "Zombie", "Skeleton", "Creeper", "Spider", "CaveSpider", "Enderman", "Witch",
            "Slime", "MagmaCube", "Blaze", "Ghast", "PigZombie", "Silverfish", "Guardian", "IronGolem",
            "SnowMan", "Villager", "Wolf", "Ocelot", "Horse", "Cow", "MushroomCow", "Pig", "Sheep",
            "Chicken", "Rabbit", "Bat", "Squid", "WitherBoss", "EnderDragon", "Giant");

    private final Set<String> selected = new TreeSet<>();
    private final Map<String, Condition> conditions = new TreeMap<>();

    public static List<String> available() {
        return AVAILABLE;
    }

    public static String typeOf(Entity entity) {
        if (entity == null) return "";
        String type = EntityList.getEntityString(entity);
        return type != null ? type : entity instanceof EntityPlayer ? "Player" : "";
    }

    /** Menu label derived from the stable identifier, never the other way round. */
    public static String label(String type) {
        StringBuilder label = new StringBuilder();
        for (char character : type.toCharArray()) {
            if (label.length() > 0 && Character.isUpperCase(character)) label.append(' ');
            label.append(character);
        }
        return label.toString();
    }

    public boolean selected(String type) {
        return type != null && selected.contains(type);
    }

    public void select(String type, boolean value) {
        if (type == null || type.isBlank()) return;
        if (value) selected.add(type);
        else selected.remove(type);
    }

    public Condition condition(String type) {
        return conditions.getOrDefault(type, Condition.EMPTY);
    }

    public void condition(String type, Condition value) {
        if (type == null || type.isBlank() || value == null) return;
        if (value.enabled()) conditions.put(type, value);
        else conditions.remove(type);
    }

    public int selectedCount() {
        return selected.size();
    }

    public Set<String> types() {
        return Set.copyOf(selected);
    }

    public Map<String, Condition> conditions() {
        return Map.copyOf(conditions);
    }

    public EntityTargets copy() {
        EntityTargets copy = new EntityTargets();
        copy.selected.addAll(selected);
        copy.conditions.putAll(conditions);
        return copy;
    }

    /** Commits a dialog draft; the caller marks the client configuration dirty. */
    public void apply(EntityTargets draft) {
        selected.clear();
        selected.addAll(draft.selected);
        conditions.clear();
        conditions.putAll(draft.conditions);
    }

    /** Reads its own client.json section; invalid data is rejected, never half-applied. */
    public void read(JsonObject section) {
        Set<String> next = new TreeSet<>();
        Map<String, Condition> nextConditions = new TreeMap<>();
        if (section.has("types")) {
            if (!section.get("types").isJsonArray())
                throw new IllegalArgumentException("Expected an entity type array");
            for (JsonElement entry : section.getAsJsonArray("types")) {
                if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString())
                    throw new IllegalArgumentException("Expected an entity type identifier");
                String type = entry.getAsString().trim();
                if (type.isEmpty() || type.length() > 64)
                    throw new IllegalArgumentException("Invalid entity type identifier");
                next.add(type);
            }
        }
        if (section.has("conditions")) {
            if (!section.get("conditions").isJsonObject())
                throw new IllegalArgumentException("Expected an entity conditions object");
            for (Map.Entry<String, JsonElement> entry : section.getAsJsonObject("conditions").entrySet()) {
                if (entry.getKey().isEmpty() || entry.getKey().length() > 64 || !entry.getValue().isJsonObject())
                    throw new IllegalArgumentException("Invalid entity condition entry");
                JsonObject value = entry.getValue().getAsJsonObject();
                String name = "";
                if (value.has("name")) {
                    if (!value.get("name").isJsonPrimitive() || !value.get("name").getAsJsonPrimitive().isString())
                        throw new IllegalArgumentException("Expected a condition name string");
                    name = value.get("name").getAsString();
                    if (name.length() > 64) throw new IllegalArgumentException("Condition name is too long");
                }
                boolean outside = conditionFlag(value, "outside");
                boolean attacked = conditionFlag(value, "attacked");
                Condition condition = new Condition(name, outside, attacked);
                if (condition.enabled()) nextConditions.put(entry.getKey(), condition);
            }
        }
        selected.clear();
        selected.addAll(next);
        conditions.clear();
        conditions.putAll(nextConditions);
    }

    public void write(JsonObject section) {
        JsonArray types = new JsonArray();
        selected.forEach(type -> types.add(new JsonPrimitive(type)));
        section.add("types", types);
        JsonObject values = new JsonObject();
        for (Map.Entry<String, Condition> entry : conditions.entrySet()) {
            JsonObject value = new JsonObject();
            if (!entry.getValue().name().isEmpty()) value.addProperty("name", entry.getValue().name());
            if (entry.getValue().outside()) value.addProperty("outside", true);
            if (entry.getValue().attacked()) value.addProperty("attacked", true);
            values.add(entry.getKey(), value);
        }
        section.add("conditions", values);
    }

    public List<String> labels() {
        List<String> labels = new ArrayList<>();
        for (String type : selected) labels.add(label(type));
        return labels;
    }

    private static boolean conditionFlag(JsonObject value, String name) {
        if (!value.has(name)) return false;
        JsonElement flag = value.get(name);
        if (!flag.isJsonPrimitive() || !flag.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("Expected a boolean condition flag");
        return flag.getAsBoolean();
    }
}
