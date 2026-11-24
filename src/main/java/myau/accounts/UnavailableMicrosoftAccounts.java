package myau.accounts;

/** Honest placeholder: Microsoft flows render, but report that no provider is configured. */
public final class UnavailableMicrosoftAccounts implements MicrosoftAccounts {
    public static final String REASON = "Microsoft sign-in is not configured";

    private static <T> AccountOperation<T> fail() {
        return AccountOperation.failed(REASON);
    }

    @Override public boolean available() { return false; }
    @Override public String unavailableReason() { return REASON; }
    @Override public MicrosoftRegistration deviceRegistration() { return null; }
    @Override public AccountOperation<Profile> loginWithAccessToken(String token, Observer observer) { return fail(); }
    @Override public AccountOperation<Profile> loginWithRefreshToken(String token, MicrosoftRegistration registration, Observer observer) { return fail(); }
    @Override public AccountOperation<Profile> signIn(Observer observer) { return fail(); }
    @Override public AccountOperation<Profile> refresh(Credentials credentials, Observer observer) { return fail(); }
    @Override public AccountOperation<Long> nameChangeAvailableAt(String accessToken) { return fail(); }
    @Override public AccountOperation<Void> changeName(String accessToken, String name) { return fail(); }
    @Override public void close() {}
}
