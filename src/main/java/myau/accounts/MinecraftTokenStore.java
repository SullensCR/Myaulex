package myau.accounts;

import java.io.IOException;
import java.util.UUID;

public interface MinecraftTokenStore {
    String load(UUID account) throws IOException;
    void save(UUID account, String refreshToken) throws IOException;
    void delete(UUID account) throws IOException;
    boolean persistent();
}
