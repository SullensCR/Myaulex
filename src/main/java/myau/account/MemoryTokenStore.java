package myau.account;

public final class MemoryTokenStore implements TokenStore {
    private String token;

    @Override
    public synchronized String load() {
        return token;
    }

    @Override
    public synchronized void save(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Missing refresh token");
        }
        this.token = token;
    }

    @Override
    public synchronized void clear() {
        token = null;
    }
}
