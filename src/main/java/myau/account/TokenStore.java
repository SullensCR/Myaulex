package myau.account;

import java.io.IOException;

public interface TokenStore {
    String load() throws IOException;

    void save(String token) throws IOException;

    void clear() throws IOException;
}
