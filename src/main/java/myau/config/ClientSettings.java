package myau.config;

import java.util.List;

import myau.property.Property;
import myau.property.properties.BooleanProperty;
import myau.property.properties.EntityTargetsProperty;
import myau.property.properties.IntProperty;
import myau.property.properties.ModeProperty;
import myau.property.properties.PercentProperty;

public final class ClientSettings {
    /** Sword block + swing presets; the first entry is Myaulex's existing 1.7 transform. */
    public static final String[] ITEM_USE_ANIMATION_MODES = {"1.7", "VANILLA", "BOUNCE", "STASIS", "HORIZONTAL",
            "DIG", "SHOVE", "TAP", "SLIDE", "ATTRACT", "DETRACT", "SWANK", "PUNCH"};
    /** Ordinary and eating swing presets are render-path amplitudes, not sword presets. */
    public static final String[] SWING_ANIMATION_MODES = {"DEFAULT", "SUBTLE", "WIDE"};
    public static final String[] EAT_ANIMATION_MODES = {"DEFAULT", "SUBTLE", "WIDE"};
    /** The only sound pack; the selector stays so future packs keep saved values. */
    public static final String[] SOUND_PACK_MODES = {"DEFAULT"};

    public static final SharedSetting<Boolean> ALLOW_MODULES_ON_OVERLAYS = SharedSetting.bool(
            "allow-modules-on-overlays", "Allow modules on overlays",
            client -> client.allowModulesOnOverlays.getValue(), List.of());

    public static final SharedSetting<Boolean> UNLOCK_INTERACTIONS = SharedSetting.bool(
            "unlock-interactions", "Unlock interactions",
            client -> client.unlockInteractions.getValue(), List.of());
    public static final SharedSetting<String> INTERACTION_ROTATION = SharedSetting.choice(
            "interaction-rotation", "Interaction rotation", List.of("ROTATIONLESS", "SNAP", "TICK"),
            client -> client.interactionRotation.getModeString(), List.of(UNLOCK_INTERACTIONS));
    /** Maximum aim travel per Snap step, shared so each relevant module can override it. */
    public static final SharedSetting<Integer> INTERACTION_SNAP_STEP = SharedSetting.integer(
            "interaction-snap-step", "Snap step", 1, 90, 45,
            client -> client.interactionSnapStep.getValue(), List.of())
            .requiring(INTERACTION_ROTATION, "SNAP"::equals);
    public static final SharedSetting<Boolean> ITEM_USE_ANIMATIONS = SharedSetting.bool(
            "item-use-animations", "Item use animations",
            client -> client.itemUseAnimations.getValue(), List.of());
    public static final SharedSetting<Boolean> ALLOW_OUTSIDE_BLOCK_FACES = SharedSetting.bool(
            "allow-outside-block-faces", "Allow outside of block faces",
            client -> client.allowOutsideBlockFaces.getValue(), List.of(ITEM_USE_ANIMATIONS));
    public static final SharedSetting<Boolean> OPTIMIZED_BLOCK_HITS = SharedSetting.bool(
            "optimized-block-hits", "Optimized Block-hits",
            client -> client.optimizedBlockHits.getValue(), List.of())
            .requiring(ITEM_USE_ANIMATIONS, enabled -> !enabled);
    public static final SharedSetting<Boolean> SEND_ANIMATIONS = SharedSetting.bool(
            "send-animations", "Send animations",
            client -> client.sendAnimations.getValue(), List.of(ITEM_USE_ANIMATIONS));
    public static final SharedSetting<Boolean> ALLOW_MULTI_ACTIONS = SharedSetting.bool(
            "allow-multi-actions", "Allow multi actions",
            client -> client.allowMultiActions.getValue(), List.of(SEND_ANIMATIONS));
    public static final SharedSetting<Boolean> MULTI_MODULE_ACTIONS = SharedSetting.bool(
            "multi-module-actions", "Multi module actions",
            client -> client.multiModuleActions.getValue(), List.of());
    public static final SharedSetting<Boolean> RAYCAST = SharedSetting.bool(
            "raycast", "Raycast", client -> client.raycast.getValue(), List.of());
    /** The player moves along the yaw a module sent instead of the camera yaw. */
    public static final SharedSetting<Boolean> MOVEMENT_CORRECTION = SharedSetting.bool(
            "movement-correction", "Movement correction",
            client -> client.movementCorrection.getValue(), List.of());

    public static final SharedSetting<Boolean> TARGET_PLAYERS = SharedSetting.bool(
            "target-players", "Players", client -> client.targetPlayers.getValue(), List.of());
    public static final SharedSetting<Boolean> TARGET_ENTITIES = SharedSetting.bool(
            "target-entities", "Entities", client -> client.targetEntities.getValue(), List.of());

    public static final SharedSetting<Boolean> TEAMMATES = SharedSetting.bool(
            "teams", "Ignore teammates", client -> client.teams.getValue(), List.of());
    public static final SharedSetting<Boolean> TEAMMATE_VANILLA_TEAM = SharedSetting.bool(
            "teammate-vanilla-team", "Vanilla team",
            client -> client.teammateVanillaTeam.getValue(), List.of(TEAMMATES));
    public static final SharedSetting<Boolean> TEAMMATE_NAME_COLOR = SharedSetting.bool(
            "teammate-name-color", "Name color",
            client -> client.teammateNameColor.getValue(), List.of(TEAMMATES));
    public static final SharedSetting<Boolean> TEAMMATE_ARMOR_COLOR = SharedSetting.bool(
            "teammate-armor-color", "Armor color",
            client -> client.teammateArmorColor.getValue(), List.of(TEAMMATES));
    public static final SharedSetting<Boolean> TEAMMATE_VISUALS = SharedSetting.bool(
            "teammates-in-visuals", "Allow teammates in visuals",
            client -> client.teammatesInVisuals.getValue(), List.of(TEAMMATES));
    public static final SharedSetting<Boolean> TEAMMATE_ATTACK_THROUGH = SharedSetting.bool(
            "teammates-attack-through", "Attack through teammates",
            client -> client.teammatesAttackThrough.getValue(), List.of(TEAMMATES))
            .requiring(RAYCAST, value -> !value);
    public static final SharedSetting<Boolean> TEAMMATE_INTERACT_THROUGH = SharedSetting.bool(
            "teammates-interact-through", "Interact through teammates",
            client -> client.teammatesInteractThrough.getValue(), List.of(TEAMMATES))
            .requiring(RAYCAST, value -> !value);

    public static final SharedSetting<Boolean> NPC_DETECTION = SharedSetting.bool(
            "npc-detection", "NPC detection", client -> client.npcDetection.getValue(), List.of());
    public static final SharedSetting<Boolean> NPC_TABLIST = SharedSetting.bool(
            "npc-tablist", "Tablist detection", client -> client.npcTablist.getValue(), List.of(NPC_DETECTION));
    public static final SharedSetting<Boolean> NPC_MOTION = SharedSetting.bool(
            "npc-motion", "Motion detection", client -> client.npcMotion.getValue(), List.of(NPC_DETECTION));
    public static final SharedSetting<Boolean> NPC_CLOSE_SPAWN = SharedSetting.bool(
            "npc-close-spawn", "Spawned close to player",
            client -> client.npcCloseSpawn.getValue(), List.of(NPC_DETECTION));

    public static final SharedSetting<String> HEALTH_SOURCE = SharedSetting.choice(
            "health-source", "Health source",
            List.of("ENTITY_METADATA", "TABLIST", "BELOW_NAME", "PREDICT"),
            client -> client.healthSource.getModeString(), List.of());

    public static final SharedSetting<Boolean> NO_JUMP_DELAY = SharedSetting.bool(
            "no-jump-delay", "No jump delay", client -> client.noJumpDelay.getValue(), List.of());
    public static final SharedSetting<Boolean> NO_CLICK_DELAY = SharedSetting.bool(
            "no-click-delay", "No click delay", client -> client.noClickDelay.getValue(), List.of());
    public static final SharedSetting<Boolean> NO_USE_DELAY = SharedSetting.bool(
            "no-use-delay", "No use delay", client -> client.noUseDelay.getValue(), List.of());
    public static final SharedSetting<Boolean> NO_BREAK_DELAY = SharedSetting.bool(
            "no-break-delay", "No break delay", client -> client.noBreakDelay.getValue(), List.of());

    public enum Page {
        INTERACTIONS("Interactions", ""),
        ITEM_MODEL("Item Model", ""),
        DISCORD("Discord Rich Presence", ""),
        TARGETING("Targeting", ""),
        FILTERING("Filtering", ""),
        MISCELLANEOUS("Miscellaneous", ""),
        THEMING("Theming", "");

        private final String title, pending;
        Page(String title, String pending) { this.title = title; this.pending = pending; }
        public String title() { return title; }
        public String pending() { return pending; }
    }

    public static Page page(Property<?> property) {
        return switch (property.getName()) {
            case "unlock-interactions", "interaction-rotation", "interaction-snap-step",
                    "item-use-animations", "allow-outside-block-faces", "optimized-block-hits",
                    "send-animations", "allow-multi-actions", "multi-module-actions", "raycast",
                    "movement-correction" -> Page.INTERACTIONS;
            case "item-use-animation", "swing-animation", "swing-speed",
                    "swing-speed-third-person", "swing-speed-other-players", "eat-animation",
                    "model-scale", "model-rotation-x", "model-rotation-y", "model-rotation-z" -> Page.ITEM_MODEL;
            case "discord-presence", "discord-advertisement", "discord-server-sharing",
                    "discord-server-icon" -> Page.DISCORD;
            case "target-players", "target-entities", "entity-targets",
                    "npc-detection", "npc-tablist", "npc-motion", "npc-close-spawn" -> Page.TARGETING;
            case "teams", "teammate-vanilla-team", "teammate-name-color", "teammate-armor-color",
                    "teammates-in-visuals", "teammates-attack-through", "teammates-interact-through" -> Page.FILTERING;
            case "modern-glyphs", "reduce-motion", "ui-sounds", "ui-sound-pack" -> Page.THEMING;
            default -> Page.MISCELLANEOUS;
        };
    }

    private myau.network.server.ConnectionOptions connectionDefaults = myau.network.server.ConnectionOptions.DEFAULT;
    public myau.network.server.ConnectionOptions connectionDefaults() { return connectionDefaults; }
    public void setConnectionDefaults(myau.network.server.ConnectionOptions value) {
        java.util.Objects.requireNonNull(value);
        if (!connectionDefaults.equals(value)) { connectionDefaults=value; Config.markClientDirty(); }
    }
    private boolean welcomeCompleted;
    private String accountUsername;
    private String accountUserId;
    private String accountAvatarUrl;

    private boolean accountGuest;

    public boolean guestMode() { return accountGuest; }
    public void setGuestMode(boolean guest) {
        if (accountGuest != guest) { accountGuest = guest; Config.markClientDirty(); }
    }

    public final BooleanProperty unlockInteractions = new BooleanProperty("unlock-interactions", true);
    public final ModeProperty interactionRotation = new ModeProperty("interaction-rotation", 0,
            new String[]{"ROTATIONLESS", "SNAP", "TICK"}, unlockInteractions::getValue);
    public final IntProperty interactionSnapStep = new IntProperty("interaction-snap-step", 45, 1, 90,
            () -> unlockInteractions.getValue() && interactionRotation.getValue() == 1);
    public final BooleanProperty itemUseAnimations = new BooleanProperty("item-use-animations", true);
    public final BooleanProperty allowOutsideBlockFaces = new BooleanProperty(
            "allow-outside-block-faces", true, itemUseAnimations::getValue);
    public final BooleanProperty optimizedBlockHits = new BooleanProperty("optimized-block-hits", true,
            null, () -> !itemUseAnimations.getValue());
    public final BooleanProperty sendAnimations =
            new BooleanProperty("send-animations", false, itemUseAnimations::getValue);
    public final BooleanProperty allowMultiActions = new BooleanProperty("allow-multi-actions", false,
            () -> itemUseAnimations.getValue() && sendAnimations.getValue());
    public final BooleanProperty multiModuleActions = new BooleanProperty("multi-module-actions", true);
    public final BooleanProperty raycast = new BooleanProperty("raycast", false);
    public final BooleanProperty movementCorrection = new BooleanProperty("movement-correction", true);
    public final BooleanProperty targetPlayers = new BooleanProperty("target-players", true);
    public final BooleanProperty targetEntities = new BooleanProperty("target-entities", false);
    public final EntityTargets entityTargets = new EntityTargets();
    public final EntityTargetsProperty entityTargetsRow =
            new EntityTargetsProperty("entity-targets", entityTargets);
    public final ModeProperty itemUseAnimation =
            new ModeProperty("item-use-animation", 0, ITEM_USE_ANIMATION_MODES);
    public final ModeProperty swingAnimation = new ModeProperty("swing-animation", 0, SWING_ANIMATION_MODES);
    /** One speed for every held-item animation; Item Use Speed was folded into it. */
    public final PercentProperty swingSpeed = new PercentProperty("swing-speed", 100, 25, 200, null);
    public final BooleanProperty swingSpeedThirdPerson =
            new BooleanProperty("swing-speed-third-person", false);
    public final BooleanProperty swingSpeedOtherPlayers =
            new BooleanProperty("swing-speed-other-players", false);
    public final ModeProperty eatAnimation = new ModeProperty("eat-animation", 0, EAT_ANIMATION_MODES);
    public final PercentProperty modelScale = new PercentProperty("model-scale", 100, 50, 150, null);
    public final IntProperty modelRotationX = new IntProperty("model-rotation-x", 0, -180, 180);
    public final IntProperty modelRotationY = new IntProperty("model-rotation-y", 0, -180, 180);
    public final IntProperty modelRotationZ = new IntProperty("model-rotation-z", 0, -180, 180);
    public final BooleanProperty noHurtTilt = new BooleanProperty("no-hurt-tilt", false);
    /** Replaces Hide rotations with inverted polarity; true renders the server-facing rotations. */
    public final BooleanProperty rotations = new BooleanProperty("rotations", true);
    public final BooleanProperty allowModulesOnOverlays = new BooleanProperty("allow-modules-on-overlays", false);
    public final BooleanProperty teams = new BooleanProperty("teams", false);
    public final BooleanProperty teammateVanillaTeam =
            new BooleanProperty("teammate-vanilla-team", false, teams::getValue);
    public final BooleanProperty teammateNameColor =
            new BooleanProperty("teammate-name-color", false, teams::getValue);
    public final BooleanProperty teammateArmorColor =
            new BooleanProperty("teammate-armor-color", false, teams::getValue);
    public final BooleanProperty teammatesInVisuals =
            new BooleanProperty("teammates-in-visuals", false, teams::getValue);
    public final BooleanProperty teammatesAttackThrough = new BooleanProperty(
            "teammates-attack-through", false, () -> teams.getValue() && !raycast.getValue());
    public final BooleanProperty teammatesInteractThrough = new BooleanProperty(
            "teammates-interact-through", false, () -> teams.getValue() && !raycast.getValue());
    public final BooleanProperty npcDetection = new BooleanProperty("npc-detection", false, targetPlayers::getValue);
    public final BooleanProperty npcTablist =
            new BooleanProperty("npc-tablist", false, npcDetection::getValue);
    public final BooleanProperty npcMotion =
            new BooleanProperty("npc-motion", false, npcDetection::getValue);
    public final BooleanProperty npcCloseSpawn =
            new BooleanProperty("npc-close-spawn", false, npcDetection::getValue);
    public final ModeProperty healthSource = new ModeProperty("health-source", 0,
            new String[]{"ENTITY_METADATA", "TABLIST", "BELOW_NAME", "PREDICT"});

    public final BooleanProperty discordPresence = new BooleanProperty("discord-presence", false);
    public final BooleanProperty discordAdvertisement =
            new BooleanProperty("discord-advertisement", true, discordPresence::getValue);
    public final BooleanProperty discordServerSharing =
            new BooleanProperty("discord-server-sharing", false, discordPresence::getValue);
    public final BooleanProperty discordServerIcon = new BooleanProperty("discord-server-icon", false,
            () -> discordPresence.getValue() && discordServerSharing.getValue());

    public final BooleanProperty noJumpDelay = new BooleanProperty("no-jump-delay", false);
    public final BooleanProperty noClickDelay = new BooleanProperty("no-click-delay", false);
    public final BooleanProperty noUseDelay = new BooleanProperty("no-use-delay", false);
    public final BooleanProperty noBreakDelay = new BooleanProperty("no-break-delay", false);
    /** Render non-ASCII text with the modern Minecraft glyph atlases; outgoing text is unchanged. */
    public final BooleanProperty modernGlyphs = new BooleanProperty("modern-glyphs", false);
    /** Single Full/Off motion toggle; true disables UI motion everywhere. */
    public final BooleanProperty reduceMotion = new BooleanProperty("reduce-motion", false);
    public final BooleanProperty uiSounds = new BooleanProperty("ui-sounds", true);
    public final ModeProperty uiSoundPack =
            new ModeProperty("ui-sound-pack", 0, SOUND_PACK_MODES, uiSounds::getValue);
    public final PercentProperty uiSoundVolume = new PercentProperty("ui-sound-volume", 20);

    public ClientSettings() {
        interactionRotation.childOf(unlockInteractions);
        interactionSnapStep.childOf(interactionRotation);
        allowOutsideBlockFaces.childOf(itemUseAnimations);
        sendAnimations.childOf(itemUseAnimations);
        allowMultiActions.childOf(sendAnimations);
        swingSpeedThirdPerson.childOf(swingSpeed);
        swingSpeedOtherPlayers.childOf(swingSpeed);
        discordAdvertisement.childOf(discordPresence);
        discordServerSharing.childOf(discordPresence);
        discordServerIcon.childOf(discordServerSharing);
        npcDetection.childOf(targetPlayers);
        npcTablist.childOf(npcDetection);
        npcMotion.childOf(npcDetection);
        npcCloseSpawn.childOf(npcDetection);
        entityTargetsRow.childOf(targetEntities);
        teammateVanillaTeam.childOf(teams);
        teammateNameColor.childOf(teams);
        teammateArmorColor.childOf(teams);
        teammatesInVisuals.childOf(teams);
        teammatesAttackThrough.childOf(teams);
        teammatesInteractThrough.childOf(teams);
        uiSoundPack.childOf(uiSounds);
        itemUseAnimation.setDisplayName("Item use animation");
        swingAnimation.setDisplayName("Swing animation");
        swingSpeed.setDisplayName("Swing speed");
        swingSpeedThirdPerson.setDisplayName("Swing speed: third person");
        swingSpeedOtherPlayers.setDisplayName("Swing speed: other players");
        eatAnimation.setDisplayName("Eat animation");
        modelScale.setDisplayName("Model scale");
        modelRotationX.setDisplayName("Model rotation X");
        modelRotationY.setDisplayName("Model rotation Y");
        modelRotationZ.setDisplayName("Model rotation Z");
        noHurtTilt.setDisplayName("No hurt tilt");
        rotations.setDisplayName("Rotations");
        allowModulesOnOverlays.setDisplayName("Allow modules on overlays");
        unlockInteractions.setDisplayName("Unlock interactions");
        interactionRotation.setDisplayName("Interaction rotation");
        interactionSnapStep.setDisplayName("Snap step (° per tick)");
        itemUseAnimations.setDisplayName("Item use animations");
        allowOutsideBlockFaces.setDisplayName("Allow outside of block faces");
        optimizedBlockHits.setDisplayName("Optimized Block-hits");
        sendAnimations.setDisplayName("Send animations");
        allowMultiActions.setDisplayName("Allow multi actions");
        multiModuleActions.setDisplayName("Multi module actions");
        raycast.setDisplayName("Raycast");
        movementCorrection.setDisplayName("Movement correction");
        noJumpDelay.setDisplayName("No jump delay");
        noClickDelay.setDisplayName("No click delay");
        noUseDelay.setDisplayName("No use delay");
        noBreakDelay.setDisplayName("No break delay");
        discordPresence.setDisplayName("Enabled");
        discordAdvertisement.setDisplayName("Show Myaulex advertisement");
        discordServerSharing.setDisplayName("Include currently playing server");
        discordServerIcon.setDisplayName("Show server icon");
        targetPlayers.setDisplayName("Players");
        targetEntities.setDisplayName("Entities");
        entityTargetsRow.setDisplayName("Entity Targets");
        teams.setDisplayName("Ignore teammates");
        teammateVanillaTeam.setDisplayName("Vanilla team");
        teammateNameColor.setDisplayName("Name color");
        teammateArmorColor.setDisplayName("Armor color");
        teammatesInVisuals.setDisplayName("Allow teammates in visuals");
        teammatesAttackThrough.setDisplayName("Attack through teammates");
        teammatesInteractThrough.setDisplayName("Interact through teammates");
        npcDetection.setDisplayName("NPC detection");
        npcTablist.setDisplayName("Tablist detection");
        npcMotion.setDisplayName("Motion detection");
        npcCloseSpawn.setDisplayName("Spawned close to player");
        healthSource.setDisplayName("Health source");
        modernGlyphs.setDisplayName("Use modern Minecraft glyphs");
        reduceMotion.setDisplayName("Reduce motion");
        uiSounds.setDisplayName("Sound effects");
        uiSoundPack.setDisplayName("Sound pack");
        uiSoundVolume.setDisplayName("UI volume");
    }

    public boolean welcomeCompleted() {
        return welcomeCompleted;
    }

    public void setWelcomeCompleted(boolean completed) {
        if (welcomeCompleted != completed) {
            welcomeCompleted = completed;
            Config.markClientDirty();
        }
    }

    public String username() {
        return accountUsername == null || accountUsername.isBlank() ? "Sullens" : accountUsername;
    }

    public String accountUsername() {
        return accountUsername;
    }

    public String accountUserId() {
        return accountUserId;
    }

    public String accountAvatarUrl() {
        return accountAvatarUrl;
    }

    public void setAccount(String username, String userId, String avatarUrl) {
        String nextUsername = trimToNull(username);
        String nextUserId = trimToNull(userId);
        String nextAvatarUrl = trimToNull(avatarUrl);
        if (!same(accountUsername, nextUsername)
                || !same(accountUserId, nextUserId)
                || !same(accountAvatarUrl, nextAvatarUrl)) {
            accountUsername = nextUsername;
            accountUserId = nextUserId;
            accountAvatarUrl = nextAvatarUrl;
            Config.markClientDirty();
        }
    }

    public void clearAccount() {
        setAccount(null, null, null);
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static boolean same(String first, String second) {
        return first == null ? second == null : first.equals(second);
    }

    public List<Property<?>> properties() {
        return List.of(unlockInteractions, interactionRotation, interactionSnapStep,
                itemUseAnimations, allowOutsideBlockFaces, optimizedBlockHits, sendAnimations,
                allowMultiActions, multiModuleActions, raycast, movementCorrection, targetPlayers,
                targetEntities, entityTargetsRow, teams, teammateVanillaTeam, teammateNameColor,
                teammateArmorColor, teammatesInVisuals, teammatesAttackThrough, teammatesInteractThrough,
                npcDetection, npcTablist, npcMotion, npcCloseSpawn, healthSource,
                itemUseAnimation, swingAnimation, swingSpeed, swingSpeedThirdPerson,
                swingSpeedOtherPlayers, eatAnimation, modelScale, modelRotationX, modelRotationY,
                modelRotationZ,
                noHurtTilt, allowModulesOnOverlays, noJumpDelay, noClickDelay, noUseDelay, noBreakDelay,
                discordPresence, discordAdvertisement, discordServerSharing, discordServerIcon,
                rotations, modernGlyphs, reduceMotion, uiSounds, uiSoundPack, uiSoundVolume);
    }

    /**
     * Phase 4 renames. Both replacements keep the value a saved profile already had:
     * Hide rotations -> Rotations (inverted) and Motion mode -> Reduce motion
     * (FULL -> false, REDUCED/OFF -> true). Explicit new keys always win.
     */
    public void migrateLegacy(com.google.gson.JsonObject client) {
        // Renamed "Rotations ignore interactions" -> "Unlock interactions"; the value carries over.
        com.google.gson.JsonElement unlock = client.get(unlockInteractions.getName());
        if (unlock == null) {
            com.google.gson.JsonElement legacy = client.get("rotations-ignore-interactions");
            if (legacy != null && legacy.isJsonPrimitive()
                    && legacy.getAsJsonPrimitive().isBoolean())
                unlockInteractions.setValue(legacy.getAsBoolean());
        }
        com.google.gson.JsonElement hidden = client.get("hide-rotations");
        if (!client.has(rotations.getName()) && hidden != null && hidden.isJsonPrimitive()
                && hidden.getAsJsonPrimitive().isBoolean()) {
            rotations.setValue(!hidden.getAsBoolean());
        }
        com.google.gson.JsonElement motion = client.get("ui-motion");
        if (!client.has(reduceMotion.getName()) && motion != null && motion.isJsonPrimitive()
                && motion.getAsJsonPrimitive().isString()) {
            String token = motion.getAsString().trim().toUpperCase(java.util.Locale.ROOT);
            if (token.equals("REDUCED") || token.equals("OFF")) reduceMotion.setValue(true);
            else if (token.equals("FULL")) reduceMotion.setValue(false);
        }
        // Item Use Speed folded into Swing Speed: a profile that only set the retired control
        // keeps its value, and an explicitly saved Swing Speed always wins.
        com.google.gson.JsonElement useSpeed = client.get("item-use-speed");
        if (!client.has(swingSpeed.getName()) && useSpeed != null && useSpeed.isJsonPrimitive()
                && useSpeed.getAsJsonPrimitive().isNumber()) {
            swingSpeed.setValue(Math.max(25, Math.min(200, useSpeed.getAsInt())));
        }
    }
}
