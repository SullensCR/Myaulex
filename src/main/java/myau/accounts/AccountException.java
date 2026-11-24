package myau.accounts;

/** A failure whose message is safe to show in the account-manager UI. */
public final class AccountException extends RuntimeException {
    public AccountException(String message) { super(message); }

    public static String message(Throwable failure) {
        while ((failure instanceof java.util.concurrent.CompletionException
                || failure instanceof java.util.concurrent.ExecutionException) && failure.getCause() != null)
            failure = failure.getCause();
        if (failure instanceof AccountException) return failure.getMessage();
        if (failure instanceof java.util.concurrent.CancellationException) return "The operation was cancelled.";
        return "The account operation failed. Try again.";
    }
}
