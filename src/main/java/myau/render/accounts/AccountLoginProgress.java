package myau.render.accounts;

import java.util.ArrayList;
import java.util.List;
import myau.accounts.MicrosoftAccounts.Stage;
import myau.render.ui.UiMotion;

/** Observed authentication stages; presentation can catch up without delaying authentication. */
public final class AccountLoginProgress {
    public enum Method {
        ACCESS("Access Token", List.of(Stage.PROFILE, Stage.FINISHED)),
        REFRESH("Refresh Token", List.of(Stage.MICROSOFT, Stage.XBOX, Stage.XSTS, Stage.MINECRAFT, Stage.PROFILE, Stage.FINISHED)),
        OAUTH("Microsoft OAuth Login", List.of(Stage.WAITING, Stage.MICROSOFT, Stage.XBOX, Stage.XSTS, Stage.MINECRAFT, Stage.PROFILE, Stage.FINISHED));
        final String title;
        final List<Stage> stages;
        Method(String title, List<Stage> stages) { this.title = title; this.stages = stages; }
    }
    private record Row(Stage stage, long observed, long reveal) {}
    private final List<Row> rows = new ArrayList<>();
    private Method method = Method.OAUTH;
    private boolean succeeded;
    private String error = "";

    public void begin(Method method, long now) {
        this.method = method; rows.clear(); succeeded = false; error = "";
        advance(method.stages.getFirst(), now);
    }

    public void advance(Stage stage, long now) {
        if (succeeded || !error.isEmpty() || !method.stages.contains(stage)) return;
        if (!rows.isEmpty() && method.stages.indexOf(stage) <= method.stages.indexOf(rows.getLast().stage())) return;
        long reveal = rows.isEmpty() ? now : Math.max(now, rows.getLast().reveal() + 160_000_000L);
        rows.add(new Row(stage, now, reveal));
        if (stage == Stage.FINISHED) succeeded = true;
    }

    public void fail(String message) { if (!succeeded) error = message == null || message.isBlank() ? "Login failed. Try again." : message.substring(0, Math.min(240, message.length())); }
    public String title() { return method.title; }
    public String error() { return error; }
    public int count() { return rows.size(); }
    public Stage stage(int index) { return rows.get(index).stage(); }
    public boolean active(int index) { return !succeeded && error.isEmpty() && index == rows.size() - 1; }
    public int visible(long now, UiMotion.Mode mode) {
        if (mode != UiMotion.Mode.FULL) return rows.size();
        int count = 0;
        for (Row row : rows) if (row.reveal() <= now) count++;
        return Math.max(Math.min(1, rows.size()), count);
    }
    public float alpha(int index, long now, UiMotion.Mode mode) {
        long duration = UiMotion.duration(mode, 180, false) * 1_000_000L;
        if (duration == 0) return 1;
        Row row = rows.get(index);
        float t = Math.max(0, Math.min(1, (now - (mode == UiMotion.Mode.FULL ? row.reveal() : row.observed())) / (float) duration));
        return t * t * (3 - 2 * t);
    }
    public boolean finished(long now, UiMotion.Mode mode) {
        return succeeded && visible(now, mode) == rows.size() && alpha(rows.size()-1, now, mode) == 1;
    }
    public static String label(Stage stage) {
        return switch (stage) {
            case WAITING -> "Waiting for authorization";
            case MICROSOFT -> "Acquiring Microsoft access tokens";
            case XBOX -> "Acquiring Xbox access token";
            case XSTS -> "Acquiring Xbox XSTS token";
            case MINECRAFT -> "Acquiring Minecraft access token";
            case PROFILE -> "Fetching Minecraft profile";
            case FINISHED -> "Account added successfully";
            default -> throw new IllegalArgumentException("Not a visible login stage");
        };
    }
}
