package myau.command;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import myau.Myau;
import myau.config.Config;
import myau.management.PlayerList;
import myau.module.Module;
import myau.property.Property;
import myau.util.ChatUtil;
import myau.util.KeyBindUtil;

/** One dispatch path shared by chat and future interfaces. Dot commands never reach the server. */
public final class CommandManager {
    private final Consumer<String> output;

    public CommandManager() {
        this(ChatUtil::sendFormatted);
    }

    public CommandManager(Consumer<String> output) {
        this.output = output;
    }

    public boolean intercept(String message) {
        if (message == null || !message.startsWith(".")) {
            return false;
        }
        try {
            execute(message.substring(1).trim().split("\\s+"));
        } catch (Exception exception) {
            String error =
                    exception.getMessage() == null ? "Invalid command arguments" : exception.getMessage();
            output.accept("&c" + error);
        }
        return true;
    }

    private void execute(String[] args) throws Exception {
        String command = args[0].toLowerCase(Locale.ROOT);
        switch (command) {
            case "help", "" -> showHelp();
            case "list" -> listModules();
            case "toggle", "t" -> toggleModule(args);
            case "bind" -> bindModule(args);
            case "module", "m" -> changeModuleSettings(args);
            case "client" -> changeClientSettings(args);
            case "benchmark", "bench" -> BenchmarkCommands.benchmark(args, output);
            case "profile" -> BenchmarkCommands.profile(args, output);
            case "model" -> ModelCommands.execute(args, output);
            case "config" -> handleConfig(args);
            case "friend", "target" -> handlePlayerList(command, args);
            default -> changeNamedModuleSettings(command, args);
        }
    }

    private void showHelp() {
        output.accept(".list | .toggle <module> | .bind <module> <key/NONE> | .module <module> "
                + "[setting value] | .config <save/load> <name> | .client [setting value] | "
                + ".friend/.target <list/add/remove/clear> [name] | .benchmark start/stop/status | .profile start/stop/status | "
                + ".model [status] | .model scale <number> | .model clip <id|auto> | .model clips | .model base/action/additive/spring <on|off>");
    }

    public static void shutdownDiagnostics() { BenchmarkCommands.shutdownProfiler(); }

    private void listModules() {
        Myau.modules().ordinaryModules().forEach(
                module -> output.accept(module.getName() + ": " + (module.isEnabled() ? "ON" : "OFF")));
    }

    private void toggleModule(String[] args) {
        Module module = module(argument(args, 1));
        if (!module.toggle()) output.accept(module.getName() + ": locked");
        else output.accept(module.getName() + ": " + (module.isEnabled() ? "ON" : "OFF"));
    }

    private void bindModule(String[] args) {
        Module module = module(argument(args, 1));
        String key = argument(args, 2);
        module.setKey(KeyBindUtil.parse(key));
        output.accept("Bound " + module.getName() + " to " + key);
    }

    private void changeModuleSettings(String[] args) {
        Module module = module(argument(args, 1));
        settings(Myau.properties().propertiesFor(module), args, 2);
    }

    private void changeClientSettings(String[] args) {
        settings(Myau.settings().properties(), args, 1);
        Config.markClientDirty();
        Myau.modules().refresh();
    }

    private void handleConfig(String[] args) throws Exception {
        String action = argument(args, 1);
        String name = argument(args, 2);
        if (action.equalsIgnoreCase("save")) {
            Config.save(name);
        } else if (action.equalsIgnoreCase("load")) {
            Config.load(name);
        } else {
            throw new IllegalArgumentException("Use .config save/load <name>");
        }
        output.accept("Config " + action + ": " + name);
    }

    private void handlePlayerList(String command, String[] args) throws IOException {
        PlayerList list = command.equals("friend") ? Myau.friends() : Myau.targets();
        String action = argument(args, 1).toLowerCase(Locale.ROOT);
        if (action.equals("list")) {
            output.accept(String.join(", ", list.names()));
            return;
        }
        list.change(action, action.equals("clear") ? null : argument(args, 2));
        output.accept(command + " list updated");
    }

    private void changeNamedModuleSettings(String name, String[] args) {
        Module module = Myau.modules().getModule(name);
        if (module == null) {
            throw new IllegalArgumentException("Unknown command; use .help");
        }
        settings(Myau.properties().propertiesFor(module), args, 1);
    }

    private Module module(String name) {
        Module module = Myau.modules().getModule(name);
        if (module == null) {
            throw new IllegalArgumentException("Unknown module: " + name);
        }
        return module;
    }

    private static String argument(String[] args, int index) {
        if (args.length <= index) {
            throw new IllegalArgumentException("Missing argument; use .help");
        }
        return args[index];
    }

    private void settings(List<Property<?>> properties, String[] args, int offset) {
        if (args.length <= offset) {
            properties.forEach(property
                    -> output.accept(property.getName() + ": " + property.formatValue() + " ("
                            + property.getValuePrompt() + ")"));
            return;
        }
        String settingName = args[offset];
        Property<?> property = properties.stream()
                                       .filter(candidate -> candidate.getName().equalsIgnoreCase(settingName))
                                       .findFirst()
                                       .orElseThrow(() -> new IllegalArgumentException("Unknown setting"));
        if (!property.parseString(argument(args, offset + 1))) {
            throw new IllegalArgumentException("Expected " + property.getValuePrompt());
        }
        output.accept(property.getName() + ": " + property.formatValue());
    }
}
