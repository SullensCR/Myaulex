package myau.accounts;

import java.util.List;
import java.util.Objects;

/** A refresh token stays bound to the registration that originally issued it. */
public record MicrosoftRegistration(Kind kind, String clientId, String scope, String redirectUri) {
    public enum Kind { CONSUMERS, V1_BROWSER, V1_LEGACY }

    public static final MicrosoftRegistration V1_BROWSER = new MicrosoftRegistration(Kind.V1_BROWSER,
            "42a60a84-599d-44b2-a7c6-b00cdef1d6a2", "XboxLive.signin XboxLive.offline_access",
            "http://localhost:25575/callback");
    public static final MicrosoftRegistration V1_LEGACY = new MicrosoftRegistration(Kind.V1_LEGACY,
            "00000000402b5328", "service::user.auth.xboxlive.com::MBI_SSL", null);

    public MicrosoftRegistration {
        Objects.requireNonNull(kind, "kind");
        if (clientId == null || !clientId.matches("[a-zA-Z0-9-]{8,64}"))
            throw new IllegalArgumentException("Invalid Microsoft application ID");
        if (scope == null || scope.isBlank() || scope.length() > 256
                || scope.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid Microsoft scope");
        if ((kind == Kind.V1_BROWSER && !"http://localhost:25575/callback".equals(redirectUri))
                || (kind != Kind.V1_BROWSER && redirectUri != null))
            throw new IllegalArgumentException("Invalid Microsoft redirect URI");
        if (kind == Kind.V1_LEGACY && !"00000000402b5328".equals(clientId))
            throw new IllegalArgumentException("Invalid legacy Microsoft application ID");
        if (kind == Kind.V1_BROWSER && !"42a60a84-599d-44b2-a7c6-b00cdef1d6a2".equals(clientId))
            throw new IllegalArgumentException("Invalid V1 Microsoft application ID");
    }

    public static MicrosoftRegistration consumers(String clientId) {
        return new MicrosoftRegistration(Kind.CONSUMERS, clientId, "XboxLive.signin offline_access", null);
    }

    public static MicrosoftRegistration configured() {
        String id = System.getProperty("myaulex.microsoft.client-id");
        if (id == null || id.isBlank()) id = System.getenv("MYAULEX_MICROSOFT_CLIENT_ID");
        if (id == null || id.isBlank()) return null;
        try { return consumers(id.trim()); }
        catch (IllegalArgumentException invalid) { return null; }
    }

    public String label() {
        return switch (kind) {
            case CONSUMERS -> "Configured application";
            case V1_BROWSER -> "V1 Microsoft login";
            case V1_LEGACY -> "V1 legacy token import";
        };
    }

    public static List<MicrosoftRegistration> imports(MicrosoftRegistration configured) {
        return configured == null ? List.of(V1_BROWSER, V1_LEGACY)
                : List.of(configured, V1_BROWSER, V1_LEGACY);
    }
}
