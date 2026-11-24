package myau.accounts;

import java.util.UUID;
import java.util.List;

/**
 * Boundary between the account manager and Microsoft sign-in. The UI never talks to Microsoft
 * endpoints directly; an implementation can be installed without changing the panel or dialogs.
 */
public interface MicrosoftAccounts extends AutoCloseable {
    record Profile(String name, UUID id, String accessToken, String refreshToken,
                   MicrosoftRegistration registration, long expiresAt) {
        public Profile(String name, UUID id, String accessToken, String refreshToken,
                       MicrosoftRegistration registration) {
            this(name, id, accessToken, refreshToken, registration, 0);
        }
        @Override public String toString() { return "MinecraftProfile[credentials redacted]"; }
    }

    record Credentials(String accessToken, String refreshToken, MicrosoftRegistration registration) {
        @Override public String toString() { return "MinecraftCredentials[redacted]"; }
    }

    record DeviceCode(String userCode, String verificationUri, long expiresAt) {}

    enum Stage { MICROSOFT, WAITING, XBOX, XSTS, MINECRAFT, PROFILE, SAVING, FINISHED }

    interface Observer {
        Observer NONE = new Observer() {};
        default void stage(Stage stage) {}
        default void deviceCode(DeviceCode code) {}
        /** Scalar-only callback: a rotated token can survive a later Xbox/Minecraft failure. */
        default void refreshToken(String token, MicrosoftRegistration registration) {}
    }

    boolean available();

    String unavailableReason();

    MicrosoftRegistration deviceRegistration();

    default List<MicrosoftRegistration> importRegistrations() {
        return MicrosoftRegistration.imports(deviceRegistration());
    }

    AccountOperation<Profile> loginWithAccessToken(String token, Observer observer);

    AccountOperation<Profile> loginWithRefreshToken(String token, MicrosoftRegistration registration, Observer observer);

    AccountOperation<Profile> signIn(Observer observer);

    AccountOperation<Profile> refresh(Credentials credentials, Observer observer);

    /** Epoch millis when a name change is allowed; 0 when it is allowed now. */
    AccountOperation<Long> nameChangeAvailableAt(String accessToken);

    AccountOperation<Void> changeName(String accessToken, String name);

    @Override void close();
}
