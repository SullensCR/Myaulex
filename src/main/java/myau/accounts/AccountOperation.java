package myau.accounts;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/** Cancellation also fences already-queued client callbacks, not just HTTP requests. */
public final class AccountOperation<T> {
    private enum State { RUNNING, FINISHED, CANCELLED }

    private final Result future = new Result();
    private final List<Runnable> cancellation = new ArrayList<>();
    private State state = State.RUNNING;

    private final class Result extends CompletableFuture<T> {
        @Override public boolean cancel(boolean interrupt) { return AccountOperation.this.cancel(); }
        boolean cancelDirect() { return super.cancel(true); }
    }

    public CompletableFuture<T> result() { return future; }
    public synchronized boolean running() { return state == State.RUNNING; }

    public boolean cancel() {
        List<Runnable> callbacks;
        synchronized (this) {
            if (state != State.RUNNING) return false;
            state = State.CANCELLED;
            callbacks = List.copyOf(cancellation);
            cancellation.clear();
        }
        try {
            for (Runnable callback : callbacks) {
                try { callback.run(); }
                catch (RuntimeException ignored) { }
            }
        } finally {
            future.cancelDirect();
        }
        return true;
    }

    void onCancel(Runnable callback) {
        boolean cancelled;
        synchronized (this) {
            cancelled = state == State.CANCELLED;
            if (state == State.RUNNING) cancellation.add(callback);
        }
        if (cancelled) callback.run();
    }

    void track(Future<?> request) {
        Runnable callback = () -> request.cancel(true);
        onCancel(callback);
        if (request instanceof CompletableFuture<?> completion)
            completion.whenComplete((value, failure) -> {
                synchronized (this) { cancellation.remove(callback); }
            });
    }

    synchronized boolean runIfActive(Runnable action) {
        if (state != State.RUNNING) return false;
        action.run();
        return true;
    }

    void succeed(T value) { succeedWith(() -> value); }

    void succeedWith(Supplier<T> commit) {
        T value;
        try {
            synchronized (this) {
                if (state != State.RUNNING) return;
                value = commit.get();
                state = State.FINISHED;
                cancellation.clear();
            }
            future.complete(value);
        } catch (RuntimeException failure) {
            fail(failure);
        }
    }

    void fail(Throwable failure) {
        synchronized (this) {
            if (state != State.RUNNING) return;
            state = State.FINISHED;
            cancellation.clear();
        }
        future.completeExceptionally(failure);
    }

    public static <T> AccountOperation<T> failed(String message) {
        AccountOperation<T> operation = new AccountOperation<>();
        operation.fail(new AccountException(message));
        return operation;
    }

    public static <T> AccountOperation<T> completed(T value) {
        AccountOperation<T> operation = new AccountOperation<>();
        operation.succeed(value);
        return operation;
    }
}
