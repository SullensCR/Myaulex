package myau.account;

public final class AuthException extends Exception {
    private final int status;
    private final String code;

    public AuthException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code == null || code.isBlank() ? "auth_error" : code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}
