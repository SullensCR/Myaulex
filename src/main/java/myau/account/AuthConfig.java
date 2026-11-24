package myau.account;

import java.net.URI;

public final class AuthConfig {
    public static final String DEFAULT_BASE_URL = "https://auth.example.com";
    public static final String URL_PROPERTY = "myaulex.auth.url";
    public static final String URL_ENVIRONMENT = "MYAULEX_AUTH_URL";

    private AuthConfig() {}

    public static String baseUrl() {
        String value = System.getProperty(URL_PROPERTY);
        if (value == null || value.isBlank()) {
            value = System.getenv(URL_ENVIRONMENT);
        }
        if (value == null || value.isBlank()) {
            return DEFAULT_BASE_URL;
        }
        value = value.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        try {
            URI uri = URI.create(value);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return DEFAULT_BASE_URL;
            }
            return value;
        } catch (IllegalArgumentException failure) {
            return DEFAULT_BASE_URL;
        }
    }
}
