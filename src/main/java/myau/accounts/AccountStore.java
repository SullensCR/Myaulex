package myau.accounts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * JSON persistence for the account list. A file that cannot be read is never overwritten: the
 * manager logs the failure, stays in memory for the session and refuses to save over it.
 */
public final class AccountStore {
    private static final Logger LOGGER = LogManager.getLogger("Myaulex-Accounts");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private record Source(UUID id, JsonObject json) { }
    private final Path file;
    private JsonObject root = new JsonObject();
    private List<Source> sources = new ArrayList<>();
    private boolean writable = true;

    public AccountStore(Path file) {
        this.file = file.toAbsolutePath();
    }

    public Path file() { return file; }
    public boolean writable() { return writable; }

    public boolean hasLegacyCredentials(Account account) {
        JsonObject source = source(account.id());
        return source != null && (source.has("accessToken") || source.has("refreshToken"));
    }

    boolean hasStableId(Account account) {
        JsonObject source = source(account.id());
        return source != null && source.has("id") && account.id().toString().equals(string(source, "id", null));
    }

    public List<Account> load() {
        if (!Files.exists(file)) return new ArrayList<>();
        try {
            if (Files.size(file) > 4 * 1024 * 1024) throw new IOException("Account file is too large");
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) throw new IllegalArgumentException("Invalid account root");
            JsonObject loaded = parsed.getAsJsonObject();
            if (loaded.has("version")) number(loaded, "version", 1);
            JsonArray entries = loaded.has("accounts") ? loaded.getAsJsonArray("accounts") : new JsonArray();
            if (entries == null) throw new IllegalArgumentException("Invalid account array");
            List<Account> out = new ArrayList<>();
            List<Source> originals = new ArrayList<>();
            Set<UUID> ids = new HashSet<>();
            for (JsonElement value : entries) {
                if (!value.isJsonObject()) throw new IllegalArgumentException("Invalid account entry");
                JsonObject entry = value.getAsJsonObject();
                AccountType type;
                try {
                    type = AccountType.valueOf(string(entry, "type", ""));
                } catch (IllegalArgumentException unknown) {
                    originals.add(new Source(null, entry.deepCopy()));
                    continue;
                }
                UUID id = uuid(string(entry, "id", null), UUID.randomUUID());
                if (!ids.add(id)) throw new IllegalArgumentException("Duplicate account ID");
                String name = string(entry, "name", "");
                if (!OfflineNames.valid(name)) throw new IllegalArgumentException("Invalid account name");
                UUID minecraftId = uuid(string(entry, "minecraftId", null), type == AccountType.OFFLINE ? Account.offlineId(name) : null);
                Account account = new Account(id, type, name, minecraftId, number(entry, "createdAt", 0),
                        string(entry, "accessToken", null), string(entry, "refreshToken", null),
                        number(entry, "lastLogin", 0), string(entry, "skin", null), bool(entry, "banned", false));
                if (entry.has("registration")) account.setRegistration(readRegistration(entry.getAsJsonObject("registration")));
                if (entry.has("credentialStorage")) {
                    String storage = string(entry, "credentialStorage", "");
                    if (!storage.equals("keyring") && !storage.equals("session"))
                        throw new IllegalArgumentException("Invalid credential storage");
                }
                out.add(account);
                originals.add(new Source(id, entry.deepCopy()));
            }
            root = loaded.deepCopy();
            sources = originals;
            return out;
        } catch (IOException | RuntimeException failure) {
            writable = false;
            LOGGER.error("Account list could not be read; existing file will not be overwritten");
            return new ArrayList<>();
        }
    }

    public boolean save(List<Account> accounts) {
        if (!writable) {
            LOGGER.warn("Refusing to overwrite an unreadable account list at {}", file);
            return false;
        }
        JsonObject next = root.deepCopy();
        next.addProperty("version", Math.max(2, number(root, "version", 1)));
        Map<UUID, Account> current = new HashMap<>();
        for (Account account : accounts) current.put(account.id(), account);
        JsonArray entries = new JsonArray();
        List<Source> updated = new ArrayList<>();
        for (Source source : sources) {
            Account account = source.id() == null ? null : current.remove(source.id());
            if (source.id() != null && account == null) continue;
            JsonObject entry = account == null ? source.json().deepCopy() : encode(account, source.json());
            entries.add(entry);
            updated.add(new Source(source.id(), entry));
        }
        for (Account account : accounts) if (current.containsKey(account.id())) {
            JsonObject entry = encode(account, new JsonObject());
            entries.add(entry);
            updated.add(new Source(account.id(), entry));
        }
        next.add("accounts", entries);
        Path parent = file.getParent();
        try {
            if (parent != null) Files.createDirectories(parent);
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, GSON.toJson(next), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException noAtomic) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            root = next;
            sources = updated;
            return true;
        } catch (IOException failure) {
            LOGGER.error("Account list could not be saved; original retained");
            return false;
        }
    }

    private static UUID uuid(String value, UUID fallback) {
        if (value == null || value.isBlank()) return fallback;
        if (!value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
            throw new IllegalArgumentException("Invalid account UUID");
        return UUID.fromString(value);
    }

    private JsonObject source(UUID id) {
        for (Source source : sources) if (id.equals(source.id())) return source.json();
        return null;
    }

    private static JsonObject encode(Account account, JsonObject original) {
        JsonObject entry = original.deepCopy();
        entry.addProperty("type", account.type().name());
        entry.addProperty("id", account.id().toString());
        entry.addProperty("name", account.name());
        entry.addProperty("minecraftId", account.minecraftId() == null ? null : account.minecraftId().toString());
        entry.addProperty("createdAt", account.createdAt());
        entry.addProperty("lastLogin", account.lastLogin());
        entry.addProperty("skin", account.skin());
        entry.addProperty("banned", account.banned());
        if (account.keyringBacked()) {
            entry.remove("accessToken");
            entry.remove("refreshToken");
            entry.addProperty("credentialStorage", "keyring");
        } else if (!entry.has("credentialStorage")) entry.addProperty("credentialStorage", "session");
        if (account.registration() != null) {
            JsonObject registration = entry.has("registration") ? entry.getAsJsonObject("registration").deepCopy() : new JsonObject();
            writeRegistration(registration, account.registration());
            entry.add("registration", registration);
        }
        return entry;
    }

    static void writeRegistration(JsonObject json, MicrosoftRegistration registration) {
        json.addProperty("kind", registration.kind().name());
        json.addProperty("clientId", registration.clientId());
        json.addProperty("scope", registration.scope());
        if (registration.redirectUri() != null) json.addProperty("redirectUri", registration.redirectUri());
        else json.remove("redirectUri");
    }

    private static MicrosoftRegistration readRegistration(JsonObject json) {
        if (json == null) throw new IllegalArgumentException("Invalid Microsoft registration");
        return new MicrosoftRegistration(MicrosoftRegistration.Kind.valueOf(string(json, "kind", "")),
                string(json, "clientId", null), string(json, "scope", null), string(json, "redirectUri", null));
    }

    private static String string(JsonObject json, String key, String fallback) {
        JsonElement value = json.get(key);
        if (value == null || value.isJsonNull()) return fallback;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("Invalid account field");
        return value.getAsString();
    }

    private static long number(JsonObject json, String key, long fallback) {
        JsonElement value = json.get(key);
        if (value == null) return fallback;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Invalid numeric account field");
        long number = Long.parseLong(value.getAsString());
        if (number < 0) throw new IllegalArgumentException("Invalid numeric account field");
        return number;
    }

    private static boolean bool(JsonObject json, String key, boolean fallback) {
        JsonElement value = json.get(key);
        if (value == null) return fallback;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("Invalid account flag");
        return value.getAsBoolean();
    }
}
