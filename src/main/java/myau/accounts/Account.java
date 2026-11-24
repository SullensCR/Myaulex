package myau.accounts;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * One Minecraft account held by the account manager.
 *
 * <p>Offline identities use vanilla's {@code OfflinePlayer:<name>} UUID convention, so renaming
 * one also changes its profile id. Microsoft identities keep the profile id issued by Mojang.
 */
public final class Account {
    private final UUID id;
    private final AccountType type;
    private final long createdAt;
    private String name;
    private UUID minecraftId;
    private String accessToken;
    private String refreshToken;
    private MicrosoftRegistration registration;
    private long accessExpiresAt;
    private boolean keyringBacked;
    private long lastLogin;
    private String skin;
    private boolean banned;

    public Account(UUID id, AccountType type, String name, UUID minecraftId, long createdAt,
                   String accessToken, String refreshToken, long lastLogin, String skin, boolean banned) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.createdAt = createdAt;
        setName(name);
        this.minecraftId = minecraftId;
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.lastLogin = lastLogin;
        this.skin = skin;
        this.banned = banned;
    }

    public static Account offline(String name, long now) {
        return new Account(UUID.randomUUID(), AccountType.OFFLINE, name, offlineId(name), now,
                null, null, 0L, null, false);
    }

    public static UUID offlineId(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public UUID id() { return id; }
    public AccountType type() { return type; }
    public String name() { return name; }
    public UUID minecraftId() { return minecraftId; }
    public String accessToken() { return accessToken; }
    public String refreshToken() { return refreshToken; }
    public MicrosoftRegistration registration() { return registration; }
    public long accessExpiresAt() { return accessExpiresAt; }
    public boolean keyringBacked() { return keyringBacked; }
    public long createdAt() { return createdAt; }
    public long lastLogin() { return lastLogin; }
    public String skin() { return skin; }
    public boolean banned() { return banned; }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name");
        if (type == AccountType.OFFLINE) this.minecraftId = offlineId(name);
    }

    public void setTokens(String accessToken, String refreshToken) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
    }

    void setRegistration(MicrosoftRegistration registration) { this.registration = registration; }
    void setKeyringBacked(boolean value) { this.keyringBacked = value; }
    void setAccessExpiresAt(long value) { this.accessExpiresAt = value; }
    void setMinecraftId(UUID value) { this.minecraftId = value; }
    MicrosoftAccounts.Credentials credentials() {
        return new MicrosoftAccounts.Credentials(accessToken, refreshToken, registration);
    }

    public void markLogin(long when) { this.lastLogin = when; }
    public void setSkin(String skin) { this.skin = skin; }
    public void setBanned(boolean banned) { this.banned = banned; }
}
