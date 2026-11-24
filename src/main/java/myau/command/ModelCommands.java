package myau.command;

import java.util.function.Consumer;
import myau.render.character.CharacterSystem;
import myau.render.model.PlayerModelScale;

final class ModelCommands {
    private ModelCommands() { }

    static void execute(String[] args, Consumer<String> output) {
        if (!CharacterSystem.enabled()) {
            output.accept("Custom models disabled; restart with --custom-models to test them.");
            return;
        }
        if (args.length == 1 || args[1].equalsIgnoreCase("status")) {
            if (args.length > 2) throw new IllegalArgumentException("Use .model status");
            var config = CharacterSystem.config();
            output.accept("Model scale: " + PlayerModelScale.get() + " (temporary)");
            output.accept("Character runtime: " + CharacterSystem.status());
            output.accept("Character clip: configured=" + config.baseClip() + ", active=" + CharacterSystem.currentBaseClip());
            output.accept("Character base: " + on(config.baseEnabled()) + ", action: " + on(config.actionsEnabled())
                    + ", additive: " + on(config.additiveEnabled()) + ", springs: " + on(config.springsEnabled()));
            return;
        }
        var config = CharacterSystem.config();
        switch (args[1].toLowerCase(java.util.Locale.ROOT)) {
            case "scale" -> scale(args, output);
            case "clip" -> clip(args, output);
            case "clips" -> {
                if (args.length != 2) throw new IllegalArgumentException("Use .model clips");
                output.accept("Character clips: " + String.join(", ", CharacterSystem.clipIds().stream().sorted().toList()));
            }
            case "base" -> toggle(args, output, "base", config::baseEnabled, config::baseEnabled);
            case "action", "actions" -> toggle(args, output, "action", config::actionsEnabled, config::actionsEnabled);
            case "additive" -> toggle(args, output, "additive", config::additiveEnabled, config::additiveEnabled);
            case "spring", "springs" -> toggle(args, output, "springs", config::springsEnabled, config::springsEnabled);
            default -> throw new IllegalArgumentException("Use .model status|scale|clip|base|action|additive|spring");
        }
    }

    private static void scale(String[] args, Consumer<String> output) {
        if (args.length > 3) throw new IllegalArgumentException("Use .model scale <0.25-3>");
        if (args.length == 3) {
            try { PlayerModelScale.set(Float.parseFloat(args[2])); }
            catch (NumberFormatException error) { throw new IllegalArgumentException("Model scale must be a number from 0.25 to 3"); }
        }
        CharacterSystem.config().scaleMultiplier(PlayerModelScale.get() / PlayerModelScale.DEFAULT);
        output.accept("Model scale: " + PlayerModelScale.get() + " (temporary)");
    }

    private static void clip(String[] args, Consumer<String> output) {
        var config = CharacterSystem.config();
        if (args.length > 3) throw new IllegalArgumentException("Use .model clip <id|auto>");
        if (args.length == 3) {
            String requested = args[2];
            if (!requested.equalsIgnoreCase("auto") && !CharacterSystem.movementClipIds().contains(requested))
                throw new IllegalArgumentException("Unknown movement clip: " + requested);
            CharacterSystem.baseClip(requested.equalsIgnoreCase("auto") ? "auto" : requested);
        }
        output.accept("Character clip: configured=" + config.baseClip() + ", active=" + CharacterSystem.currentBaseClip());
    }

    private static void toggle(String[] args, Consumer<String> output, String label,
                               java.util.function.Supplier<Boolean> get,
                               java.util.function.Consumer<Boolean> set) {
        if (args.length > 3) throw new IllegalArgumentException("Use .model " + label + " <on|off>");
        if (args.length == 3) {
            if (!args[2].equalsIgnoreCase("on") && !args[2].equalsIgnoreCase("off"))
                throw new IllegalArgumentException("Use .model " + label + " <on|off>");
            set.accept(args[2].equalsIgnoreCase("on"));
        }
        output.accept("Character " + label + ": " + on(get.get()));
    }

    private static String on(boolean enabled) { return enabled ? "ON" : "OFF"; }
}
