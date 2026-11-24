package myau.account;

import java.io.IOException;

public interface AuthApi {
    DeviceStart startDevice(String clientLabel) throws IOException, AuthException;

    PollResult poll(String pollToken) throws IOException, AuthException;

    AuthSession refresh(String refreshToken) throws IOException, AuthException;

    void health() throws IOException, AuthException;

    void verify(String accessToken) throws IOException, AuthException;

    default void logout(String accessToken, String refreshToken) throws IOException, AuthException {
        if (accessToken != null) logout(accessToken);
    }

    void logout(String accessToken) throws IOException, AuthException;

    record DeviceStart(String pollToken, String verificationUri, int expiresIn, int interval) {}

    record PollResult(String status, AuthSession session, int interval) {}

    record AuthSession(
            String accessToken,
            String refreshToken,
            String username,
            String userId,
            String avatarUrl) {}
}
