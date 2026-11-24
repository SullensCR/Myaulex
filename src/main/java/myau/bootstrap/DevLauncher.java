package myau.bootstrap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import java.util.regex.Pattern;
import myau.render.character.preview.CharacterPreview;
import net.minecraft.client.main.Main;

/** Explicit development entry point. Without a session file, it remains offline. */
public final class DevLauncher {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern UUID = Pattern.compile("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private DevLauncher() { }

    public static void main(String[] args) {
        File root = new File(System.getProperty("myau.projectDir", ".")).getAbsoluteFile();
        File natives = new File(root, "target/natives");
        if (!natives.isDirectory()) throw new IllegalStateException("Missing natives; run ./build.sh first.");
        System.setProperty("org.lwjgl.librarypath", natives.getPath());
        if (System.getProperty("myau.window.backend") == null)
            System.setProperty("myau.window.backend", System.getenv().getOrDefault("MYAULEX_WINDOW_BACKEND", "auto"));
        if (wantsPreview(args)) {
            CharacterPreview.main(previewTail(args));
            return;
        }
        Main.main(arguments(root, args, System.getenv()).toArray(new String[0]));
    }

    /** Hidden no-world preview flag; normal launch arguments are preserved when absent. */
    static boolean wantsPreview(String[] args) {
        for (String arg : args) if (arg.equals("--model-preview")) return true;
        return false;
    }

    /** Arguments after the first {@code --model-preview} token, without session/server defaults. */
    static String[] previewTail(String[] args) {
        List<String> tail = new ArrayList<>();
        boolean seen = false;
        for (String arg : args) {
            if (!seen) {
                if (arg.equals("--model-preview")) seen = true;
                continue;
            }
            tail.add(arg);
        }
        return tail.toArray(new String[0]);
    }

    static List<String> arguments(File root, String[] args) {
        return arguments(root, args, System.getenv());
    }

    static List<String> arguments(File root, String[] args, Map<String, String> environment) {
        List<String> arguments = new ArrayList<String>(Arrays.asList(args));
        for (String argument : args) {
            if (argument.equals("--accessToken") || argument.startsWith("--accessToken=")) {
                throw new IllegalArgumentException("Pass credentials through MYAULEX_SESSION_FILE, not command-line arguments.");
            }
        }
        String sessionFile = environment.get("MYAULEX_SESSION_FILE");
        if (sessionFile != null && !sessionFile.trim().isEmpty()) {
            Session session = readSession(new File(sessionFile));
            replaceArgument(arguments, "--username", session.username);
            replaceArgument(arguments, "--uuid", session.uuid);
            replaceArgument(arguments, "--accessToken", session.accessToken);
            replaceArgument(arguments, "--userType", "mojang");
        } else {
            defaultArgument(arguments, "--username", "MyauDev");
            defaultArgument(arguments, "--accessToken", "0");
        }
        defaultArgument(arguments, "--version", "Myaulex-V2");
        defaultArgument(arguments, "--gameDir", valueOr(environment.get("MYAULEX_GAME_DIR"), new File(root, ".run").getPath()));
        defaultArgument(arguments, "--assetsDir", new File(root, ".assets").getPath());
        defaultArgument(arguments, "--assetIndex", "1.8");
        defaultArgument(arguments, "--userProperties", "{}");
        if (hasArgument(arguments, "--server") == false && environment.containsKey("MYAULEX_SERVER")
                && !environment.get("MYAULEX_SERVER").trim().isEmpty()) {
            String port = environment.getOrDefault("MYAULEX_PORT", "25565");
            if (!port.matches("[0-9]{1,5}") || Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535) {
                throw new IllegalArgumentException("MYAULEX_PORT must be between 1 and 65535.");
            }
            arguments.add("--server"); arguments.add(environment.get("MYAULEX_SERVER"));
            arguments.add("--port"); arguments.add(port);
        }
        return arguments;
    }

    private static Session readSession(File file) {
        try {
            if (!Files.isRegularFile(file.toPath())) throw new IllegalArgumentException();
            try {
                Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(file.toPath());
                if (permissions.contains(PosixFilePermission.GROUP_READ) || permissions.contains(PosixFilePermission.GROUP_WRITE)
                        || permissions.contains(PosixFilePermission.GROUP_EXECUTE) || permissions.contains(PosixFilePermission.OTHERS_READ)
                        || permissions.contains(PosixFilePermission.OTHERS_WRITE) || permissions.contains(PosixFilePermission.OTHERS_EXECUTE)) {
                    throw new IllegalArgumentException();
                }
            } catch (UnsupportedOperationException ignored) { }
            try (FileReader reader = new FileReader(file)) {
                JsonElement parsed = new JsonParser().parse(reader);
            if (!parsed.isJsonObject()) throw new IllegalArgumentException();
            JsonObject json = parsed.getAsJsonObject();
            String username = required(json, "username");
            String uuid = required(json, "uuid");
            String accessToken = required(json, "accessToken");
            if (!USERNAME.matcher(username).matches() || !UUID.matcher(uuid).matches()
                    || accessToken.length() < 8 || accessToken.length() > 4096
                    || accessToken.indexOf('\n') >= 0 || accessToken.indexOf('\r') >= 0) {
                throw new IllegalArgumentException();
            }
                return new Session(username, uuid, accessToken);
            }
        } catch (Exception ignored) {
            // Do not include parser or file exceptions: malformed input can contain the secret.
            throw new IllegalArgumentException("Unable to read a valid Minecraft session file (username, uuid, accessToken required).");
        }
    }

    private static String required(JsonObject json, String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
        String text = value.getAsString();
        if (text.trim().isEmpty()) throw new IllegalArgumentException();
        return text;
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    private static void replaceArgument(List<String> args, String key, String value) {
        for (int i = 0; i < args.size(); i++) {
            if (args.get(i).equals(key)) {
                if (i + 1 < args.size()) args.set(i + 1, value); else args.add(value);
                return;
            }
            if (args.get(i).startsWith(key + "=")) { args.set(i, key + "=" + value); return; }
        }
        args.add(key); args.add(value);
    }

    private static boolean hasArgument(List<String> args, String key) {
        for (String argument : args) if (argument.equals(key) || argument.startsWith(key + "=")) return true;
        return false;
    }

    private static void defaultArgument(List<String> args, String key, String value) {
        if (!hasArgument(args, key)) { args.add(key); args.add(value); }
    }

    private static final class Session {
        final String username, uuid, accessToken;
        Session(String username, String uuid, String accessToken) {
            this.username = username; this.uuid = uuid; this.accessToken = accessToken;
        }
    }
}
