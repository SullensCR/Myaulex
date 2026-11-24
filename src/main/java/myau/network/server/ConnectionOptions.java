package myau.network.server;

import com.google.gson.JsonObject;
import java.util.Objects;
import net.minecraft.nbt.NBTTagCompound;

/** Connection preferences shared by the menu and per-server overrides. */
public record ConnectionOptions(int protocol, String brand, boolean autoAntibot) {
    public static final ConnectionOptions DEFAULT = new ConnectionOptions(47, "vanilla", false);
    public ConnectionOptions {
        Objects.requireNonNull(brand, "brand");
        if (protocol < 0 || brand.isBlank() || brand.length() > 64 || brand.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Use a valid protocol and a brand of 1–64 printable characters.");
    }
    public ConnectionOptions withProtocol(int value) { return new ConnectionOptions(value, brand, autoAntibot); }
    public ConnectionOptions withBrand(String value) { return new ConnectionOptions(protocol, value, autoAntibot); }
    public ConnectionOptions withAntibot(boolean value) { return new ConnectionOptions(protocol, brand, value); }
    public static ConnectionOptions read(JsonObject json) {
        int protocol = DEFAULT.protocol; String brand = DEFAULT.brand; boolean bot = false;
        if (json.has("connection-protocol")) {
            var v=json.get("connection-protocol");
            if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber() || v.getAsDouble()!=v.getAsInt()) throw new IllegalArgumentException("Invalid protocol");
            protocol=v.getAsInt();
        }
        if (json.has("connection-brand")) {
            var v=json.get("connection-brand");
            if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Invalid brand");
            brand=v.getAsString();
        }
        if (json.has("connection-auto-antibot")) {
            var v=json.get("connection-auto-antibot");
            if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("Invalid Auto Antibot");
            bot=v.getAsBoolean();
        }
        return new ConnectionOptions(protocol,brand,bot);
    }
    public void write(JsonObject json) {
        json.addProperty("connection-protocol", protocol); json.addProperty("connection-brand", brand);
        json.addProperty("connection-auto-antibot", autoAntibot);
    }
    public static ConnectionOptions read(NBTTagCompound nbt) {
        if (!nbt.hasKey("protocol",3) || !nbt.hasKey("brand",8)) return DEFAULT;
        try { return new ConnectionOptions(nbt.getInteger("protocol"),nbt.getString("brand"),nbt.getBoolean("auto-antibot")); }
        catch (IllegalArgumentException invalid) { return DEFAULT; }
    }
    public void write(NBTTagCompound nbt) {
        nbt.setInteger("protocol",protocol); nbt.setString("brand",brand); nbt.setBoolean("auto-antibot",autoAntibot);
    }
}
