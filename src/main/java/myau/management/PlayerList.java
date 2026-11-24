package myau.management;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import myau.config.Config;
import org.apache.logging.log4j.LogManager;

/** Case-insensitive friend/target names; persistence completes before publishing a change. */
public final class PlayerList {
    private final Path file;
    private final boolean writable;
    private Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

    public PlayerList(Path file) {
        this.file = file;
        boolean safe = false;
        try {
            JsonObject root = Config.readObject(file);
            if (root.has("players")) {
                if (!root.get("players").isJsonArray()) {
                    throw new IOException("Expected players array in " + file);
                }
                for (JsonElement entry : root.getAsJsonArray("players")) {
                    if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) {
                        throw new IOException("Expected player name string in " + file);
                    }
                    names.add(entry.getAsString());
                }
            }
            safe = true;
        } catch (IOException e) {
            LogManager.getLogger("Myaulex-Config")
                    .warn("Could not safely load " + file.getFileName() + "; original data retained", e);
        }
        writable = safe;
    }

    public boolean contains(String name) {
        return name != null && names.contains(name);
    }

    public Set<String> names() {
        return Collections.unmodifiableSet(names);
    }

    public void change(String action, String name) throws IOException {
        if (!writable) {
            throw new IOException("Player list could not be safely loaded; original data retained");
        }

        Set<String> next = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        next.addAll(names);
        if (!action.equals("clear") && (name == null || !name.matches("[A-Za-z0-9_]{1,16}"))) {
            throw new IllegalArgumentException("Invalid player name");
        }

        switch (action) {
            case "add" -> next.add(name);
            case "remove" -> next.remove(name);
            case "clear" -> next.clear();
            default -> throw new IllegalArgumentException("Use add, remove, clear or list");
        }

        JsonObject root = Config.readObject(file);
        JsonArray values = new JsonArray();
        next.forEach(value -> values.add(new JsonPrimitive(value)));
        root.add("players", values);
        Config.writeAtomic(file, root);
        names = next;
    }
}
