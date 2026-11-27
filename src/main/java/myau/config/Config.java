package myau.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import myau.Myau;
import myau.module.Module;
import myau.property.Property;
import myau.property.properties.BooleanProperty;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.apache.logging.log4j.LogManager;

/** Client-thread mutation; synchronized disk writes also support the shutdown fallback. */
public final class Config {
    private static Path directory;
    private static boolean entityInstancing = true;
    public static boolean entityInstancing() { return entityInstancing; }
    private static boolean fontBatching = true;
    public static boolean fontBatching() { return fontBatching; }
    private static boolean blockEntityBaking = true;
    public static boolean blockEntityBaking() { return blockEntityBaking; }
    private static myau.argentum.render.terrain.TerrainOptions terrain=myau.argentum.render.terrain.TerrainOptions.DEFAULT;
    public static myau.argentum.render.terrain.TerrainOptions terrain(){return terrain;}
    private static myau.argentum.render.entity.EntityCullingOptions entityCulling=myau.argentum.render.entity.EntityCullingOptions.DEFAULT;
    public static myau.argentum.render.entity.EntityCullingOptions entityCulling(){return entityCulling;}
    private static myau.argentum.render.particle.ParticleCullingOptions particleCulling=myau.argentum.render.particle.ParticleCullingOptions.DEFAULT;
    public static myau.argentum.render.particle.ParticleCullingOptions particleCulling(){return particleCulling;}
    private static myau.argentum.render.particle.ParticleGroupOptions particleGroups=myau.argentum.render.particle.ParticleGroupOptions.DEFAULT;
    public static myau.argentum.render.particle.ParticleGroupOptions particleGroups(){return particleGroups;}
    private static volatile boolean loading;
    private static volatile boolean modulesDirty;
    private static volatile boolean bindsDirty;
    private static volatile boolean clientDirty;
    private static boolean modulesWritable;
    private static boolean bindsWritable;
    private static boolean clientWritable;
    private static long lastSave;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Set<String> RESERVED =
            Set.of("latest", "keybinds", "client", "default", "friends", "targets");
    /** Phase 6 bumps the schema after retiring settings, modules and bindings. */
    private static final int CONFIG_VERSION = 3;
    private static final String BACKUP_DIRECTORY = "backup-pre-v3";
    /** Modules retired by Phase 2/6; their saved entries and bindings are dropped. */
    private static final Set<String> RETIRED_MODULES = Set.of("NoHitDelay", "NoJumpDelay");

    private Config() {}

    public static synchronized void preloadBlockEntityBaking(Path path) {
        blockEntityBaking = true;
        JsonObject client = loadSection(path.resolve("client.json"), "client");
        if (client != null) {
            try { blockEntityBaking = readBlockEntityBaking(client); }
            catch (IllegalArgumentException invalid) { warn("Invalid block entity baking setting; original client file retained", invalid); }
        }
    }

    private static boolean readBlockEntityBaking(JsonObject client) {
        if (!client.has("block-entity-baking")) return true;
        JsonElement value = client.get("block-entity-baking");
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("Expected a boolean for block-entity-baking");
        return value.getAsBoolean();
    }

    public static synchronized void initialize(Path path) throws IOException {
        if (!path.equals(directory)) {
            modulesDirty = false;
            bindsDirty = false;
            clientDirty = false;
            modulesWritable = false;
            bindsWritable = false;
            clientWritable = false;
        }

        directory = path;
        try {
            Files.createDirectories(path);
        } catch (IOException exception) {
            modulesDirty = false;
            bindsDirty = false;
            clientDirty = false;
            modulesWritable = false;
            bindsWritable = false;
            clientWritable = false;
            throw exception;
        }
        backupLegacyConfig(path);
        loading = true;
        try {
            entityInstancing = true;
            fontBatching = true;
            blockEntityBaking = true;
            terrain=myau.argentum.render.terrain.TerrainOptions.DEFAULT;
            entityCulling=myau.argentum.render.entity.EntityCullingOptions.DEFAULT;
            particleCulling=myau.argentum.render.particle.ParticleCullingOptions.DEFAULT;
            particleGroups=myau.argentum.render.particle.ParticleGroupOptions.DEFAULT;
            Myau.settings().setWelcomeCompleted(false);
            Myau.settings().clearAccount();
            JsonObject modules = loadSection(path.resolve("latest.json"), "modules");
            modulesWritable = modules != null;
            if (modules != null) {
                try { readModules(modules); }
                catch (IOException invalid) { modulesWritable = false; warn("Invalid module overrides; original module file retained", invalid); }
            }

            JsonObject bindings = loadSection(path.resolve("keybinds.json"), "keybinds");
            bindsWritable = bindings != null;
            if (bindings != null) {
                readBindings(bindings);
            }

            JsonObject client = loadSection(path.resolve("client.json"), "client");
            clientWritable = client != null;
            if (client != null) {
                try { Myau.settings().setConnectionDefaults(myau.network.server.ConnectionOptions.read(client)); }
                catch (IllegalArgumentException invalid) { clientWritable=false; warn("Invalid connection preferences; original client file retained", invalid); }
                if (client.has("entity-instancing")) {
                    JsonElement value = client.get("entity-instancing");
                    if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) entityInstancing = value.getAsBoolean();
                    else { clientWritable = false; warn("Invalid entity instancing setting; original client file retained", null); }
                }
                if (client.has("font-batching")) {
                    JsonElement value = client.get("font-batching");
                    if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) fontBatching = value.getAsBoolean();
                    else { clientWritable = false; warn("Invalid font batching setting; original client file retained", null); }
                }
                try { blockEntityBaking = readBlockEntityBaking(client); }
                catch (IllegalArgumentException invalid) { clientWritable = false; warn("Invalid block entity baking setting; original client file retained", invalid); }
                try { terrain=myau.argentum.render.terrain.TerrainOptions.read(client); }
                catch(IllegalArgumentException invalid){clientWritable=false;warn("Invalid terrain settings; original client file retained",invalid);}
                try { entityCulling=myau.argentum.render.entity.EntityCullingOptions.read(client); }
                catch(IllegalArgumentException invalid){clientWritable=false;warn("Invalid entity culling settings; original client file retained",invalid);}
                try { particleCulling=myau.argentum.render.particle.ParticleCullingOptions.read(client); }
                catch(IllegalArgumentException invalid){clientWritable=false;warn("Invalid particle culling settings; original client file retained",invalid);}
                try { particleGroups=myau.argentum.render.particle.ParticleGroupOptions.read(client); }
                catch(IllegalArgumentException invalid){clientWritable=false;warn("Invalid particle group settings; original client file retained",invalid);}
                try { Myau.settings().entityTargets.read(client.has("entity-targets")
                        ? requiredObject(client, "entity-targets", path.resolve("client.json")) : new JsonObject()); }
                catch (IllegalArgumentException | IOException invalid) { clientWritable=false; warn("Invalid entity targets; original client file retained", null); }
                readWelcomeCompleted(client);
                readAccount(client);
                Myau.settings().migrateLegacy(client);
                readProperties(client, Myau.settings().properties());
                migrateRetiredModules(modules, client);
            }
        } finally {
            loading = false;
            lastSave = System.nanoTime();
        }

        modulesDirty = modulesWritable;
        bindsDirty = bindsWritable;
        clientDirty = clientWritable;
        Myau.refreshSharedSettings();
    }

    public static void markDirty(Module owner) {
        if (!loading) {
            modulesDirty = true;
        }
    }

    public static void markKeybindDirty() {
        if (!loading) {
            bindsDirty = true;
        }
    }

    public static void markClientDirty() {
        if (!loading) {
            clientDirty = true;
            Myau.refreshSharedSettings();
        }
    }

    public static void autosaveTick() {
        if (System.nanoTime() - lastSave >= 30_000_000_000L) {
            savePersistent();
            lastSave = System.nanoTime();
        }
    }

    public static synchronized void savePersistent() {
        if (directory == null) {
            return;
        }

        try {
            if (modulesDirty && modulesWritable) {
                writeModules(directory.resolve("latest.json"));
                modulesDirty = false;
            }
        } catch (IOException e) {
            warn("Module configuration was not saved; existing data retained", e);
        }

        try {
            if (bindsDirty && bindsWritable) {
                Path file = directory.resolve("keybinds.json");
                JsonObject root = readObject(file);
                JsonObject bindings = writableObject(root, "keybinds");
                for (String retired : RETIRED_MODULES) bindings.remove(retired);
                for (Module module : Myau.modules().ordinaryModules()) {
                    bindings.addProperty(module.getName(), module.getKey());
                }
                writeAtomic(file, root);
                bindsDirty = false;
            }
        } catch (IOException e) {
            warn("Bindings were not saved; existing data retained", e);
        }

        try {
            if (clientDirty && clientWritable) {
                Path file = directory.resolve("client.json");
                JsonObject root = readObject(file);
                JsonObject client = writableObject(root, "client");
                client.addProperty("welcome-completed", Myau.settings().welcomeCompleted());
                writeAccount(client);
                client.addProperty("entity-instancing", entityInstancing);
                client.addProperty("font-batching", fontBatching);
                client.addProperty("block-entity-baking", blockEntityBaking);
                terrain.write(client);
                entityCulling.write(client);
                particleCulling.write(client);
                particleGroups.write(client);
                Myau.settings().connectionDefaults().write(client);
                Myau.settings().entityTargets.write(writableObject(client, "entity-targets"));
                // Retired by Phase 4; their replacements are written below.
                client.remove("hide-rotations");
                client.remove("ui-motion");
                // Retired when Item Use Speed was unified into Swing Speed; migrated on load.
                client.remove("item-use-speed");
                // Retired with the swing playback feature; vanilla swing progress is used now.
                client.remove("swing-playback");
                // Retired by Phase 6; they have no replacement.
                client.remove("unsafe-module-override");
                client.remove("chat-split-cooldown");
                for (Property<?> property : Myau.settings().properties()) {
                    property.write(client);
                }
                writeAtomic(file, root);
                clientDirty = false;
            }
        } catch (IOException e) {
            warn("Client configuration was not saved; existing data retained", e);
        }
    }

    public static boolean isValidProfileName(String name) {
        return name != null
                && name.matches("[A-Za-z0-9_-]{1,64}")
                && !RESERVED.contains(name.toLowerCase(Locale.ROOT));
    }

    private static Path profile(String name) {
        if (!isValidProfileName(name)) {
            throw new IllegalArgumentException(
                    "Use a non-reserved profile name containing letters, numbers, - or _.");
        }
        return directory.resolve(name + ".json");
    }

    public static synchronized void save(String name) throws IOException {
        writeModules(profile(name));
    }

    public static synchronized void load(String name) throws IOException {
        Path file = profile(name);
        if (!Files.isRegularFile(file)) {
            throw new IOException("Profile not found: " + name);
        }
        readModules(requiredObject(readObject(file), "modules", file));
        modulesDirty = true;
    }

    private static JsonObject loadSection(Path file, String section) {
        try {
            JsonObject root = readObject(file);
            if (!root.has(section)) {
                return new JsonObject();
            }
            return requiredObject(root, section, file);
        } catch (IOException e) {
            warn("Could not safely load " + file.getFileName() + "; original data retained", e);
            return null;
        }
    }

    private static void readBindings(JsonObject bindings) {
        for (Module module : Myau.modules().ordinaryModules()) {
            if (!bindings.has(module.getName())) {
                continue;
            }
            try {
                int key = bindings.get(module.getName()).getAsBigDecimal().intValueExact();
                if (key >= -100 && key <= 255) {
                    module.setKey(key);
                }
            } catch (RuntimeException e) {
                warn("Invalid binding for " + module.getName(), e);
            }
        }
    }

    private static void readModules(JsonObject modules) throws IOException {
        var overrides = new LinkedHashMap<Module, SettingOverrides>();
        for (Module module : Myau.modules().ordinaryModules()) {
            JsonObject saved = modules.has(module.getName()) && modules.get(module.getName()).isJsonObject()
                    ? modules.getAsJsonObject(module.getName()) : new JsonObject();
            JsonObject values = saved.has("shared-overrides")
                    ? requiredObject(saved, "shared-overrides", directory) : new JsonObject();
            migrateMovementCorrection(module, saved, values);
            try { overrides.put(module, SettingOverrides.read(values, module.sharedSettings())); }
            catch (RuntimeException invalid) { throw new IOException("Invalid shared overrides for " + module.getName(), invalid); }
        }
        var graph = new LinkedHashMap<Module, Collection<Module>>();
        for (Module module : Myau.modules().ordinaryModules()) {
            module.setSharedOverrides(overrides.get(module));
            module.setLocked(false);
            graph.put(module, new ArrayList<>());
        }
        for (Module module : Myau.modules().ordinaryModules()) {
            if (!modules.has(module.getName()) || !modules.get(module.getName()).isJsonObject()) {
                continue;
            }

            JsonObject value = modules.getAsJsonObject(module.getName());
            if (value.has("locked")) {
                try {
                    if (!value.get("locked").isJsonPrimitive() || !value.getAsJsonPrimitive("locked").isBoolean())
                        throw new IllegalArgumentException("Expected boolean");
                    module.setLocked(value.get("locked").getAsBoolean());
                } catch (RuntimeException e) {
                    warn("Invalid lock state for " + module.getName(), e);
                }
            }
            if (value.has("linked-modules")) {
                JsonElement linked = value.get("linked-modules");
                if (!linked.isJsonArray()) {
                    warn("Invalid linked modules for " + module.getName() + "; ignoring links", null);
                } else {
                    for (JsonElement item : linked.getAsJsonArray()) {
                        if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                            warn("Invalid linked module for " + module.getName(), null);
                            continue;
                        }
                        Module peer = Myau.modules().getModule(item.getAsString());
                        if (peer != null && peer != module) graph.get(module).add(peer);
                    }
                }
            }
            if (value.has("properties") && value.get("properties").isJsonObject()) {
                JsonObject properties = value.getAsJsonObject("properties");
                readProperties(properties, Myau.properties().propertiesFor(module));
            }
            if (!value.has("enabled")) {
                continue;
            }

            try {
                if (!value.get("enabled").getAsJsonPrimitive().isBoolean()) {
                    throw new IllegalArgumentException("Expected boolean");
                }
                module.setEnabled(value.get("enabled").getAsBoolean());
            } catch (RuntimeException e) {
                warn("Invalid enabled state for " + module.getName(), e);
            }
        }
        Myau.modules().loadLinkedModules(graph);
    }

    /**
     * Legacy correction settings become ordinary module properties so they appear in Module Options.
     * STRICT also moves the player along the sent yaw, so it maps to on.
     */
    private static void migrateMovementCorrection(Module module, JsonObject saved, JsonObject overrides) {
        String name = module.getName();
        if (!name.equals("AimAssist") && !name.equals("Aura") && !name.equals("AntiFireball")
                && !name.equals("Scaffold")) {
            return;
        }
        JsonObject properties = saved.has("properties") && saved.get("properties").isJsonObject()
                ? saved.getAsJsonObject("properties") : new JsonObject();
        Boolean value = properties.has("movement-correction")
                && properties.get("movement-correction").isJsonPrimitive()
                        && properties.getAsJsonPrimitive("movement-correction").isBoolean()
                ? properties.get("movement-correction").getAsBoolean() : null;
        if (value == null && overrides.has("movement-correction")
                && overrides.get("movement-correction").isJsonPrimitive()
                && overrides.getAsJsonPrimitive("movement-correction").isBoolean()) {
            value = overrides.get("movement-correction").getAsBoolean();
        }
        overrides.remove("movement-correction");
        if (value == null) {
            JsonElement legacy = properties.get("move-fix");
            if (legacy == null && name.equals("AimAssist")) legacy = properties.get("silent_move_correct");
            if (legacy != null && legacy.isJsonPrimitive()) {
                if (legacy.getAsJsonPrimitive().isBoolean()) {
                    value = legacy.getAsBoolean();
                } else if (legacy.getAsJsonPrimitive().isString()) {
                    value = switch (legacy.getAsString().trim().toUpperCase(java.util.Locale.ROOT)) {
                        case "NONE" -> false;
                        case "SILENT", "STRICT" -> true;
                        default -> null;
                    };
                }
            }
        }
        if (value != null) {
            if (!saved.has("properties") || !saved.get("properties").isJsonObject()) {
                saved.add("properties", properties);
            }
            properties.addProperty("movement-correction", value);
        }
    }

    private static void readProperties(JsonObject root, List<Property<?>> properties) {
        for (Property<?> property : properties) {
            if (!root.has(property.getName())) {
                continue;
            }
            try {
                if (!property.read(root)) {
                    throw new IllegalArgumentException("Value out of range");
                }
            } catch (RuntimeException e) {
                warn("Invalid property " + property.getName() + "; keeping prior value", e);
            }
        }
    }

    /**
     * Retired delay modules only exist in saved module files. An enabled state is
     * preserved as the matching delay toggle, except that the retired jump module used
     * an adjustable delay, so a non-zero delay becomes the new zero-delay boolean.
     * Explicit values for the new keys always win.
     */
    private static void migrateRetiredModules(JsonObject modules, JsonObject client) {
        migrateDelay(modules, client, "NoHitDelay", Myau.settings().noClickDelay);
        migrateDelay(modules, client, "NoJumpDelay", Myau.settings().noJumpDelay);
    }

    private static void migrateDelay(JsonObject modules, JsonObject client, String legacy, BooleanProperty target) {
        if (modules == null || !modules.has(legacy) || !modules.get(legacy).isJsonObject()
                || client.has(target.getName())) {
            return;
        }
        JsonElement enabled = modules.getAsJsonObject(legacy).get("enabled");
        if (enabled == null || !enabled.isJsonPrimitive() || !enabled.getAsJsonPrimitive().isBoolean()) {
            return;
        }
        if (enabled.getAsBoolean()) {
            target.setValue(true);
        }
    }

    /** Copies the live files once, before the first Phase 6 write changes them. */
    private static void backupLegacyConfig(Path directory) {
        Path backup = directory.resolve(BACKUP_DIRECTORY);
        if (Files.exists(backup) || readConfigVersion(directory.resolve("latest.json")) >= CONFIG_VERSION) {
            return;
        }
        List<String> names = List.of("latest.json", "client.json", "keybinds.json");
        if (names.stream().noneMatch(name -> Files.isRegularFile(directory.resolve(name)))) {
            return;
        }
        try {
            Files.createDirectories(backup);
            for (String name : names) {
                Path source = directory.resolve(name);
                if (Files.isRegularFile(source)) {
                    Files.copy(source, backup.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException e) {
            warn("Legacy configuration was not backed up; original files retained", e);
        }
    }

    private static int readConfigVersion(Path file) {
        try {
            JsonElement version = readObject(file).get("config-version");
            return version != null && version.isJsonPrimitive() && version.getAsJsonPrimitive().isNumber()
                    ? version.getAsInt() : 0;
        } catch (IOException | RuntimeException unreadable) {
            // A malformed original is still worth backing up before it is rewritten.
            return 0;
        }
    }

    private static void readWelcomeCompleted(JsonObject root) {
        if (!root.has("welcome-completed")) {
            return;
        }
        JsonElement value = root.get("welcome-completed");
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            warn("Invalid welcome completion state; keeping first-run default", null);
            return;
        }
        Myau.settings().setWelcomeCompleted(value.getAsBoolean());
    }

    private static void readAccount(JsonObject root) {
        if (root.has("account-guest")) {
            JsonElement guest = root.get("account-guest");
            if (guest.isJsonPrimitive() && guest.getAsJsonPrimitive().isBoolean()) Myau.settings().setGuestMode(guest.getAsBoolean());
            else warn("Invalid guest preference; keeping the default", null);
        }
        String username = accountString(root, "account-username", 20);
        String userId = accountString(root, "account-user-id", 64);
        String avatarUrl = accountString(root, "account-avatar-url", 512);
        if (avatarUrl != null && !avatarUrl.matches("(?i)https?://\\S+")) {
            warn("Invalid account avatar URL; clearing it", null);
            avatarUrl = null;
        }
        if (username == null) {
            userId = null;
            avatarUrl = null;
        }
        Myau.settings().setAccount(username, userId, avatarUrl);
    }

    private static String accountString(JsonObject root, String key, int maxLength) {
        if (!root.has(key)) {
            return null;
        }
        JsonElement value = root.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            warn("Invalid account value " + key + "; clearing it", null);
            return null;
        }
        String text = value.getAsString().trim();
        if (text.isEmpty() || text.length() > maxLength) {
            if (!text.isEmpty()) {
                warn("Account value " + key + " is too long; clearing it", null);
            }
            return null;
        }
        return text;
    }

    private static void writeAccount(JsonObject client) {
        client.addProperty("account-guest", Myau.settings().guestMode());
        writeAccountString(client, "account-username", Myau.settings().accountUsername());
        writeAccountString(client, "account-user-id", Myau.settings().accountUserId());
        writeAccountString(client, "account-avatar-url", Myau.settings().accountAvatarUrl());
    }

    private static void writeAccountString(JsonObject client, String key, String value) {
        if (value == null || value.isBlank()) {
            client.remove(key);
        } else {
            client.addProperty(key, value);
        }
    }

    private static void writeModules(Path file) throws IOException {
        JsonObject root = readObject(file);
        JsonObject modules = writableObject(root, "modules");
        for (String retired : RETIRED_MODULES) modules.remove(retired);
        root.addProperty("config-version", CONFIG_VERSION);

        for (Module module : Myau.modules().ordinaryModules()) {
            JsonObject value = writableObject(modules, module.getName());
            value.addProperty("enabled", module.isEnabled());
            value.addProperty("locked", module.isLocked());
            var linkedNames = new LinkedHashSet<String>();
            if (value.has("linked-modules") && value.get("linked-modules").isJsonArray()) {
                for (JsonElement item : value.getAsJsonArray("linked-modules")) {
                    if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()
                            && Myau.modules().getModule(item.getAsString()) == null) {
                        linkedNames.add(item.getAsString());
                    }
                }
            }
            for (Module peer : Myau.modules().linkedModules(module)) linkedNames.add(peer.getName());
            var linked = new com.google.gson.JsonArray();
            linkedNames.forEach(name -> linked.add(new com.google.gson.JsonPrimitive(name)));
            value.add("linked-modules", linked);
            JsonObject overrides = writableObject(value, "shared-overrides");
            try { SettingOverrides.read(overrides, module.sharedSettings()); }
            catch (RuntimeException invalid) { throw new IOException("Invalid saved overrides for " + module.getName(), invalid); }
            module.sharedOverrides().write(overrides, module.sharedSettings());
            for (Property<?> property : Myau.properties().propertiesFor(module)) {
                property.write(writableObject(value, "properties"));
            }
        }
        writeAtomic(file, root);
    }

    public static JsonObject object(JsonObject root, String name) {
        try {
            return writableObject(root, name);
        } catch (IOException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    private static JsonObject writableObject(JsonObject root, String name) throws IOException {
        if (!root.has(name)) {
            JsonObject child = new JsonObject();
            root.add(name, child);
            return child;
        }
        if (!root.get(name).isJsonObject()) {
            throw new IOException("Expected object section '" + name + "'");
        }
        return root.getAsJsonObject(name);
    }

    private static JsonObject requiredObject(JsonObject root, String name, Path file)
            throws IOException {
        if (!root.has(name) || !root.get(name).isJsonObject()) {
            throw new IOException("Expected object section '" + name + "' in " + file);
        }
        return root.getAsJsonObject(name);
    }

    public static JsonObject readObject(Path file) throws IOException {
        if (!Files.exists(file)) {
            return new JsonObject();
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement root = new JsonParser().parse(reader);
            if (!root.isJsonObject()) {
                throw new IOException("Expected JSON object in " + file);
            }
            return root.getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            throw new IOException("Invalid JSON in " + file + "; file retained", e);
        }
    }

    public static void writeAtomic(Path file, JsonObject value) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), ".myaulex-", ".tmp");
        try {
            Files.writeString(temp, GSON.toJson(value), StandardCharsets.UTF_8);
            try {
                Files.move(
                        temp,
                        file,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void warn(String message, Exception e) {
        LogManager.getLogger("Myaulex-Config").warn(message, e);
    }
}
