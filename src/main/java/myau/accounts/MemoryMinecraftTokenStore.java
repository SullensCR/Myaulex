package myau.accounts;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Isolated fallback; selecting it never reads the desktop's credential store. */
public final class MemoryMinecraftTokenStore implements MinecraftTokenStore {
    private final Map<UUID, String> tokens = new HashMap<>();
    @Override public synchronized String load(UUID account) { return tokens.get(account); }
    @Override public synchronized void save(UUID account, String token) { tokens.put(account, token); }
    @Override public synchronized void delete(UUID account) { tokens.remove(account); }
    @Override public boolean persistent() { return false; }
}
