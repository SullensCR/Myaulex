package myau;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;

import myau.account.AccountManager;
import myau.account.AuthApi;
import myau.account.HttpAuthApi;
import myau.account.MemoryTokenStore;
import myau.account.TokenStore;
import myau.account.TokenStores;
import myau.command.CommandManager;
import myau.config.ClientSettings;
import myau.config.Config;
import myau.event.EventManager;
import myau.event.types.EventType;
import myau.events.KeyEvent;
import myau.events.LoadWorldEvent;
import myau.events.PlayerActionEvent;
import myau.events.PlayerUpdateEvent;
import myau.events.TickEvent;
import myau.events.UpdateEvent;
import myau.management.BindManager;
import myau.management.CombatActionManager;
import myau.management.MovementManager;
import myau.management.FloatManager;
import myau.management.HotbarManager;
import myau.management.InputManager;
import myau.management.InteractionManager;
import myau.util.KeyBindUtil;
import net.minecraft.client.settings.KeyBinding;
import myau.management.PlayerList;
import myau.management.RotationManager;
import myau.management.RotationState;
import myau.management.SprintManager;
import myau.management.TargetManager;
import myau.module.Module;
import myau.module.ModuleManager;
import myau.module.modules.player.AutoTool;
import myau.module.modules.utilities.FastPlace;
import myau.module.modules.movement.KeepSprint;
import myau.module.modules.combat.AimAssist;
import myau.module.modules.combat.AntiFireball;
import myau.module.modules.combat.Aura;
import myau.module.modules.movement.Sprint;
import myau.network.PacketPipeline;
import myau.platform.DesktopIntegration;
import myau.property.PropertyManager;
import myau.util.ChatUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C01PacketChatMessage;
import org.apache.logging.log4j.LogManager;

/** Client-owned integration boundary. Lifecycle and gameplay mutations run on the client thread. */
public final class Myau {
    public static final String version = "2.0.0-stage1";
    public static final String displayVersion = "V2";

    private static final myau.render.ui.UiRenderer renderer = new myau.render.ui.UiRenderer();

    public static myau.render.ui.UiRenderer renderer() { return renderer; }

    private static myau.network.server.ConnectionGuard connectionGuard;
    public static myau.network.server.ConnectionGuard connectionGuard() { return connectionGuard; }
    private static ModuleManager modules;
    private static PropertyManager properties;
    private static ClientSettings settings;
    private static AccountManager account;
    private static myau.accounts.AccountService accounts;
    private static CommandManager commands;
    private static PlayerList friends;
    private static PlayerList targets;
    private static TargetManager targetManager;
    private static RotationManager rotations;
    private static final RotationState rotationState = new RotationState();
    private static final myau.render.HeadRotationState headRotations = new myau.render.HeadRotationState();
    private static FloatManager floats;
    private static PacketPipeline packets;
    private static HotbarManager hotbar;
    private static myau.management.PlacementManager placements;
    private static InputManager inputs;
    private static CombatActionManager combatActions;
    private static final MovementManager movement = new MovementManager();
    private static final SprintManager sprint = new SprintManager(KeyBindUtil::isKeyDown);
    private static myau.management.ClickActionManager clicks;
    private static myau.management.InteractionManager interactions;
    private static myau.management.HealthManager health;
    private static long lastFrameNanos;
    private static float manualYaw, manualPitch;
    private static myau.presence.DiscordPresence presence;
    private static myau.network.server.ServerPingService serverPings;
    private static final BindManager binds = new BindManager();

    private static volatile boolean ready;
    private static boolean shutdownHookInstalled;
    private static WorldClient world;
    private static EntityPlayerSP player;
    private static boolean dead;
    private static UpdateEvent activeUpdateEvent;
    private static EntityPlayerSP updateEntity;
    private static WorldClient updateWorld;
    private static float updateCameraYaw, updateCameraPitch;
    private static boolean updateScope, walkingPrepared;

    private Myau() {}

    public static ModuleManager modules() { return modules; }
    public static PropertyManager properties() { return properties; }
    public static ClientSettings settings() { return settings; }
    public static AccountManager account() { return account; }
    public static myau.accounts.AccountService accounts() { return accounts; }
    public static CommandManager commands() { return commands; }
    public static PlayerList friends() { return friends; }
    public static PlayerList targets() { return targets; }
    public static TargetManager targetManager() { return targetManager; }
    public static RotationManager rotations() { return rotations; }
    public static RotationState rotationState() { return rotationState; }
    public static FloatManager floats() { return floats; }
    public static PacketPipeline packets() { return packets; }
    public static HotbarManager hotbar() { return hotbar; }

    public static net.minecraft.item.ItemStack renderHeldItem(net.minecraft.entity.player.EntityPlayer player) {
        Minecraft mc = Minecraft.getMinecraft();
        return player == mc.thePlayer && hotbar != null
                ? player.inventory.getStackInSlot(hotbar.renderSlot()) : player.getHeldItem();
    }
    public static myau.management.PlacementManager placements() { return placements; }
    public static myau.management.PlacementManager.Capture capturePlacement() {
        return ready ? placements.capture() : null;
    }
    public static void finishPlacement(myau.management.PlacementManager.Capture capture) {
        if (ready) placements.consume(capture);
    }
    public static InputManager inputs() { return inputs; }
    public static CombatActionManager combatActions() { return combatActions; }
    public static MovementManager movement() { return movement; }
    public static SprintManager sprint() { return sprint; }
    public static myau.management.ClickActionManager clicks() { return clicks; }
    public static myau.management.InteractionManager interactions() { return interactions; }
    public static myau.management.HealthManager health() { return health; }
    public static BindManager binds() { return binds; }
    public static myau.presence.DiscordPresence presence() { return presence; }
    public static myau.network.server.ServerPingService serverPings() { return serverPings; }

    public static void initialize(Minecraft minecraft) throws IOException {
        if (ready) {
            return;
        }
        Path config = minecraft.mcDataDir.toPath().resolve("config/Myaulex");
        myau.network.ViaMCP.initialize(config.resolve("ViaMCP"));
        initializeServices(config, minecraft::addScheduledTask, new HttpAuthApi(), TokenStores.system(),
                AccountManager.threaded(), DesktopIntegration::openURL,
                myau.accounts.MinecraftTokenStores.system(), myau.accounts.AccountService.threaded());
        serverPings = new myau.network.server.ServerPingService();
        try {
            net.minecraft.client.multiplayer.ServerList savedServers = new net.minecraft.client.multiplayer.ServerList(minecraft);
            for (int i = 0; i < savedServers.countServers(); i++) serverPings.ping(savedServers.getServerData(i));
        } catch (RuntimeException failed) {
            LogManager.getLogger("Myaulex").warn("Could not start the boot server pings", failed);
        }
        if (!shutdownHookInstalled) {
            Runtime.getRuntime().addShutdownHook(new Thread(Config::savePersistent, "Myaulex-Config"));
            shutdownHookInstalled = true;
        }
    }

    static void initializeServices(Path configDirectory, Consumer<Runnable> scheduler) throws IOException {
        initializeServices(configDirectory, scheduler, new HttpAuthApi(), new MemoryTokenStore(),
                AccountManager.inline(), url -> false);
    }

    static void initializeServices(
            Path configDirectory,
            Consumer<Runnable> scheduler,
            AuthApi authApi,
            TokenStore tokenStore,
            AccountManager.Background authBackground,
            AccountManager.Browser authBrowser) throws IOException {
        initializeServices(configDirectory, scheduler, authApi, tokenStore, authBackground, authBrowser,
                new myau.accounts.MemoryMinecraftTokenStore(), myau.accounts.AccountService.inline());
    }

    static void initializeServices(
            Path configDirectory,
            Consumer<Runnable> scheduler,
            AuthApi authApi,
            TokenStore tokenStore,
            AccountManager.Background authBackground,
            AccountManager.Browser authBrowser,
            myau.accounts.MinecraftTokenStore minecraftTokens,
            myau.accounts.AccountService.Background minecraftBackground) throws IOException {
        if (serverPings != null) { serverPings.close(); serverPings = null; }
        if (account != null) {
            account.close();
            account = null;
        }
        ready = false;
        world = null;
        player = null;
        dead = false;
        clearPlayerUpdateScope();
        rotationState.reset();
        headRotations.reset();
        EventManager.clear();
        binds.reset();
        sprint.reset();
        properties = new PropertyManager();
        modules = new ModuleManager(properties);
        connectionGuard = new myau.network.server.ConnectionGuard(modules);
        settings = new ClientSettings();
        commands = new CommandManager();
        rotations = new RotationManager();
        interactions = new myau.management.InteractionManager(rotations);
        health = new myau.management.HealthManager();
        floats = new FloatManager();
        targetManager = new TargetManager();
        packets = new PacketPipeline(scheduler);
        inputs = new InputManager(KeyBindUtil::isKeyDown);
        combatActions = new CombatActionManager();
        clicks = new myau.management.ClickActionManager();
        lastFrameNanos = 0;
        manualYaw = manualPitch = 0;
        hotbar = new HotbarManager(() -> Minecraft.getMinecraft().thePlayer,
                () -> Minecraft.getMinecraft().theWorld,
                () -> Minecraft.getMinecraft().thePlayer.inventory.currentItem,
                slot -> Minecraft.getMinecraft().thePlayer.inventory.currentItem = slot);
        placements = new myau.management.PlacementManager(hotbar);
        EventManager.register(rotations);
        EventManager.register(floats);
        modules.register(new Sprint());
        modules.register(new KeepSprint());
        modules.register(new AutoTool());
        modules.register(new FastPlace());
        modules.register(new AimAssist());
        modules.register(new AntiFireball());
        modules.register(new Aura());
        modules.register(new myau.module.modules.combat.AutoClicker());
        modules.register(new myau.module.modules.combat.Backtrack());
        modules.register(new myau.module.modules.movement.Blink());
        modules.register(new myau.module.modules.utilities.BridgeAssist());
        modules.register(new myau.module.modules.player.Scaffold());
        modules.register(new myau.module.modules.movement.Speed());
        modules.register(new myau.module.modules.movement.Phase());
        modules.register(new myau.module.modules.combat.Velocity());
        modules.register(new myau.module.modules.movement.Flight());
        modules.register(new myau.module.modules.movement.NoSlow());
        modules.register(new myau.module.modules.combat.Criticals());
        modules.register(new myau.module.modules.visuals.Zoom());
        modules.register(new myau.module.modules.player.InventoryMove());
        modules.register(new myau.module.modules.player.ChestStealer());
        modules.register(new myau.module.modules.player.InventoryManager());

        try {
            Config.initialize(configDirectory);
        } catch (IOException exception) {
            LogManager.getLogger("Myaulex")
                    .error("Configuration read failed; original file retained", exception);
        }
        account = new AccountManager(
                authApi == null ? new HttpAuthApi() : authApi,
                tokenStore == null ? new MemoryTokenStore() : tokenStore,
                settings,
                scheduler,
                authBackground == null ? AccountManager.threaded() : authBackground,
                authBrowser == null ? url -> false : authBrowser);
        accounts = new myau.accounts.AccountService(configDirectory.resolve("accounts.json"),
                new myau.accounts.HttpMicrosoftAccounts(myau.accounts.MicrosoftRegistration.V1_BROWSER),
                minecraftTokens, scheduler, minecraftBackground);
        friends = new PlayerList(configDirectory.resolve("friends.json"));
        targets = new PlayerList(configDirectory.resolve("targets.json"));
        presence = new myau.presence.DiscordPresence();
        ready = true;
        modules.start();
        account.start();
    }

    public static boolean ready() {
        return ready;
    }

    public static void shutdown() {
        if (serverPings != null) { serverPings.close(); serverPings = null; }
        myau.network.ViaMCP.shutdown();
        if (presence != null) { presence.close(); presence = null; }
        renderer.close();
        myau.render.ui.UiAssets.unload();
        myau.render.accounts.AccountAssets.closeShared();
        if (accounts != null) { accounts.close(); accounts = null; }
        myau.benchmark.BenchmarkRecorder.getInstance().stop("client shutdown");
        CommandManager.shutdownDiagnostics();
        if (account != null) {
            account.close();
            account = null;
        }
        if (!ready) {
            return;
        }
        try {
            packets.reset();
        } finally {
            try {
                modules.stop();
            } finally {
                resetGameplayState();
                Config.savePersistent();
                ready = false;
                EventManager.clear();
            }
        }
    }

    public static void resetSession() {
        if (!ready) {
            return;
        }
        try {
            packets.reset();
        } finally {
            hotbar.reset();
            placements.reset();
            inputs.reset();
            try {
                modules.resetSession();
            } finally {
                resetGameplayState();
            }
        }
    }

    private static void resetGameplayState() {
        clearPlayerUpdateScope();
        hotbar.reset();
        placements.reset();
        clicks.reset();
        inputs.reset();
        sprint.reset();
        combatActions.reset();
        if (interactions != null) interactions.reset();
        if (health != null) health.reset();
        if (targetManager != null) targetManager.resetSession();
        lastFrameNanos = 0;
        manualYaw = manualPitch = 0;
        rotations.resetRotationState();
        rotationState.reset();
        headRotations.reset();
        floats.reset();
        binds.reset();
    }

    /** A module releases only resources held under its own identity. Client thread only. */
    public static void releaseOwner(Object owner) {
        try {
            if (packets != null) packets.releaseOwner(owner, true);
        } finally {
            try {
                if (placements != null) placements.releaseOwner(owner);
                else if (hotbar != null) hotbar.releaseOwner(owner);
            } finally {
                try {
                    if (clicks != null) clicks.releaseOwner(owner);
                    sprint.release(owner);
                    if (inputs != null) inputs.releaseOwner(owner);
                } finally {
                    if (rotations != null) rotations.cancelOwner(owner);
                    if (combatActions != null) combatActions.releaseOwner(owner);
                    movement.releaseOwner(owner);
                    if (activeUpdateEvent != null) activeUpdateEvent.releaseRotation(owner);
                    rotationState.releaseOwner(owner);
                    headRotations.releaseOwner(owner);
                }
            }
        }
    }

    public static boolean keyState(KeyBinding key, boolean pressed) {
        return ready && inputs != null ? inputs.resolve(key, pressed) : pressed;
    }

    public static void screenOpened(net.minecraft.client.gui.GuiScreen screen) {
        if (ready) EventManager.call(new myau.events.ScreenOpenedEvent(screen));
    }

    public static void clearInputHolds() {
        if (inputs != null) inputs.clear();
        if (ready) EventManager.call(new myau.events.InputResetEvent());
    }

    public static void manualHotbarSelection() {
        if (ready) { hotbar.manualSelection(); placements.manualSelection(); }
    }

    /** @return false when a held hotbar claim keeps its slot, so the physical change must be skipped. */
    public static boolean manualHotbarSelection(int requestedSlot) {
        if (!ready) return true;
        if (!hotbar.manualSelection(requestedSlot)) return false;
        placements.manualSelection();
        return true;
    }

    /** @return true when the wheel notch adjusted Zoom instead of selecting a hotbar slot. */
    public static boolean zoomScroll(int direction) {
        if (!ready || modules == null) return false;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.currentScreen != null || minecraft.thePlayer == null
                || minecraft.thePlayer.isSpectator()) return false;
        var zoom = modules.getModule(myau.module.modules.visuals.Zoom.class);
        return zoom != null && zoom.scroll(direction);
    }

    /** Renderer hook for the eased zoom FOV; modules absent or inactive leave it unchanged. */
    public static float cameraFov(float configuredFov) {
        if (!ready || modules == null) return configuredFov;
        var zoom = modules.getModule(myau.module.modules.visuals.Zoom.class);
        return zoom == null ? configuredFov : zoom.cameraFov(configuredFov);
    }

    public static void worldChanging() {
        myau.benchmark.BenchmarkRecorder.getInstance().stop("world changed");
        if (ready) {
            resetSession();
            Config.savePersistent();
            EventManager.call(new LoadWorldEvent());
        }
    }

    public static void attachNetwork(NetworkManager next) {
        if (ready) {
            packets.bind(next);
            connectionGuard.attached(next);
        }
    }

    public static void disconnected(NetworkManager old) {
        if (ready && packets.disconnect(old)) {
            Minecraft minecraft = Minecraft.getMinecraft();
            minecraft.addScheduledTask(() -> {
                if (!packets.connected()) {
                    resetSession();
                    connectionGuard.disconnected(old);
                    // Return to Myau's server list instead of Minecraft's server list / disconnect screen.
                    minecraft.displayGuiScreen(new myau.render.serverlist.ServerListScreen(new net.minecraft.client.gui.GuiMainMenu()));
                }
            });
        }
    }

    public static boolean handles(NetworkManager candidate) {
        return ready && packets.matches(candidate);
    }

    /** Called before packet construction so local commands retain the full input. */
    public static boolean sendChat(String message) {
        if (!ready) {
            return false;
        }
        if (commands.intercept(message)) {
            return true;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        EntityPlayerSP sender = minecraft.thePlayer;
        if (sender == null || minecraft.theWorld == null || !sender.sendQueue.getNetworkManager().isChannelOpen()) {
            ChatUtil.sendFormatted("&cChat requires an active world connection.");
            return true;
        }
        sender.sendQueue.addToSendQueue(new C01PacketChatMessage(message));
        return true;
    }

    public static boolean command(Packet<?> packet) {
        if (!ready || !(packet instanceof C01PacketChatMessage chat) || !chat.getMessage().startsWith(".")) {
            return false;
        }
        Minecraft.getMinecraft().addScheduledTask(() -> commands.intercept(chat.getMessage()));
        return true;
    }

    public static void accountTick() {
        if (!ready || account == null) return;
        if (accounts != null) accounts.tick(System.currentTimeMillis());
        Minecraft mc = Minecraft.getMinecraft();
        if (account.tick(mc.theWorld != null, System.nanoTime(), message -> ChatUtil.sendFormatted(message))) {
            if (mc.currentScreen instanceof net.minecraft.client.multiplayer.GuiConnecting connecting) connecting.abort();
            mc.displayGuiScreen(new myau.render.menu.MenuScreen());
        }
    }

    public static void tick(boolean before) {
        if (!ready) {
            return;
        }
        if (before && serverPings != null) serverPings.tick();
        Minecraft minecraft = Minecraft.getMinecraft();
        if (before) {
            boolean nowDead = minecraft.thePlayer != null && minecraft.thePlayer.isDead;
            if (world != minecraft.theWorld || player != minecraft.thePlayer || nowDead != dead) {
                resetSession();
                world = minecraft.theWorld;
                player = minecraft.thePlayer;
                dead = nowDead;
            }
            packets.updateWorld(world, player == null ? Integer.MIN_VALUE : player.getEntityId());
            combatActions.beginTick();
            health.tick();
            targetManager.tick();
            modules.refresh();
            Config.autosaveTick();
        }
        if (minecraft.thePlayer != null && minecraft.theWorld != null && !minecraft.thePlayer.isDead
                && (!minecraft.isGamePaused() || pausedModulesAllowed())) {
            EventManager.call(new TickEvent(before ? EventType.PRE : EventType.POST));
            if (before) sprint.resolve();
        }
        if (!before) {
            if (presence != null) presence.tick();
            packets.tick();
        }
    }

    public static void input(int key, boolean down) {
        if (!ready) {
            return;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        boolean overlayIgnored = overlayActive() && !settings.allowModulesOnOverlays.getValue();
        binds.update(key, down, minecraft.thePlayer == null || overlayIgnored, pressedKey -> {
            var blocked = modules.toggleKey(pressedKey);
            for (Module module : modules.ordinaryModules()) if (module.getKey() == pressedKey)
                ChatUtil.sendFormatted(module.getName() + ": " + (blocked.contains(module) ? "locked" : module.isEnabled() ? "ON" : "OFF"));
            EventManager.call(new KeyEvent(pressedKey));
        });
    }

    public static void mouseMotion(float yaw, float pitch) {
        if (Float.isFinite(yaw) && Float.isFinite(pitch)) {
            manualYaw += yaw;
            manualPitch += pitch;
        }
    }

    public static void frame(float partialTicks) {
        if (ready) packets.pollIncoming();
        long now = System.nanoTime();
        Minecraft mc = Minecraft.getMinecraft();
        if (!ready || mc.thePlayer == null || mc.theWorld == null || mc.thePlayer.isDead
                || (mc.isGamePaused() && !pausedModulesAllowed())) {
            lastFrameNanos = now;
            manualYaw = manualPitch = 0;
            return;
        }
        rotations.frame(partialTicks);
        if (lastFrameNanos == 0) lastFrameNanos = now;
        double elapsed = Math.max(0, (now - lastFrameNanos) * 1.0e-9);
        if (elapsed < 0.002) return;
        lastFrameNanos = now;
        try {
            EventManager.call(new myau.events.FrameEvent(partialTicks, elapsed, manualYaw, manualPitch));
        } finally {
            manualYaw = manualPitch = 0;
        }
    }

    public static void clickInputStage() {
        if (ready) clicks.drain();
    }

    public static boolean suppressPhysicalClick(boolean attack) {
        return ready && clicks.suppressPhysical(attack);
    }

    public static boolean suppressHeldUse() {
        return ready && clicks.suppressHeldUse();
    }

    /** Opens PRE before vanilla input/physics so movement correction uses this update's winner. */
    public static boolean beginPlayerUpdate(EntityPlayerSP entity, float lastYaw, float lastPitch) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (!ready || minecraft == null || entity == null || entity != minecraft.thePlayer
                || minecraft.theWorld == null || entity.isDead || updateScope) {
            return false;
        }
        movement.reset();
        updateScope = true;
        updateEntity = entity;
        updateWorld = minecraft.theWorld;
        updateCameraYaw = entity.rotationYaw;
        updateCameraPitch = entity.rotationPitch;
        walkingPrepared = false;
        UpdateEvent event = new UpdateEvent(EventType.PRE, lastYaw, lastPitch,
                updateCameraYaw, updateCameraPitch);
        activeUpdateEvent = event;
        try {
            EventManager.call(event);
            if (!isCurrentPlayerUpdate(entity)) {
                clearPlayerUpdateScope();
                return false;
            }
            rotationState.begin(updateCameraYaw, updateCameraPitch, event, !entity.isRiding());
            if (!entity.isRiding()) {
                if (rotationState.active()) {
                    entity.rotationYaw = rotationState.serverYaw();
                    entity.rotationPitch = rotationState.serverPitch();
                }
                try {
                    // Vanilla hits change sprint momentum before this update's movement is integrated.
                    EventManager.call(new PlayerActionEvent());
                } finally {
                    restoreUpdateCamera();
                }
            }
            if (!isCurrentPlayerUpdate(entity)) {
                clearPlayerUpdateScope();
                return false;
            }
        } catch (RuntimeException | Error failure) {
            headRotations.reset();
            clearPlayerUpdateScope();
            throw failure;
        }
        return true;
    }

    /** Completes the outer player update; failed or replaced sessions receive no combat POST. */
    public static void endPlayerUpdate(EntityPlayerSP entity, float lastYaw, float lastPitch, boolean completed) {
        if (!updateScope || entity != updateEntity) return;
        try {
            restoreUpdateCamera();
            if (completed && isCurrentPlayerUpdate(entity)) {
                headRotations.capture(entity, rotationState.active() ? activeUpdateEvent : null,
                        lastYaw, lastPitch);
                EventManager.call(new UpdateEvent(EventType.POST, lastYaw, lastPitch,
                        entity.rotationYaw, entity.rotationPitch));
            } else {
                headRotations.reset();
            }
        } finally {
            clearPlayerUpdateScope();
        }
    }

    public static void beforeWalk(EntityPlayerSP entity, float lastYaw, float lastPitch) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (!ready || minecraft == null || entity != minecraft.thePlayer) {
            if (entity == updateEntity) clearPlayerUpdateScope();
            return;
        }
        boolean fallback = !updateScope;
        if (fallback && !beginPlayerUpdate(entity, lastYaw, lastPitch)) return;
        if (fallback) updateFallback = true;
        if (updateEntity != entity || walkingPrepared) return;
        if (!isCurrentPlayerUpdate(entity)) {
            clearPlayerUpdateScope();
            return;
        }
        walkingPrepared = true;
        if (!entity.isRiding() && rotationState.active()) {
            entity.rotationYaw = rotationState.serverYaw();
            entity.rotationPitch = rotationState.serverPitch();
        }
        if (!entity.isRiding()) EventManager.call(new PlayerUpdateEvent());
        if (!isCurrentPlayerUpdate(entity)) {
            if (entity == updateEntity) clearPlayerUpdateScope();
            return;
        }
        if (rotationState.active()) {
            entity.rotationYaw = rotationState.serverYaw();
            entity.rotationPitch = rotationState.serverPitch();
        } else restoreUpdateCamera();
    }

    public static boolean isCurrentPlayerUpdate(EntityPlayerSP entity) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return ready && updateScope && minecraft != null && entity == updateEntity
                && minecraft.thePlayer == entity && minecraft.theWorld == updateWorld
                && entity.worldObj == updateWorld && !entity.isDead;
    }

    public static void afterWalk(EntityPlayerSP entity, float lastYaw, float lastPitch, boolean completed) {
        if (!updateScope || entity != updateEntity) return;
        restoreUpdateCamera();
        if (updateFallback) {
            endPlayerUpdate(entity, lastYaw, lastPitch, completed);
        }
    }

    /** Compatibility for callers that complete a direct walking update normally. */
    public static void afterWalk(EntityPlayerSP entity, float lastYaw, float lastPitch) {
        afterWalk(entity, lastYaw, lastPitch, true);
    }

    private static boolean updateFallback;

    private static void restoreUpdateCamera() {
        if (updateEntity != null) {
            updateEntity.rotationYaw = updateCameraYaw;
            updateEntity.rotationPitch = updateCameraPitch;
        }
    }

    private static void clearPlayerUpdateScope() {
        restoreUpdateCamera();
        movement.reset();
        updateScope = false;
        walkingPrepared = false;
        updateFallback = false;
        updateEntity = null;
        updateWorld = null;
        activeUpdateEvent = null;
        rotationState.reset();
    }

    public static void preserveHeadPoseOnRelease(Object owner) {
        headRotations.preserveOnRelease(owner);
    }

    public static myau.render.HeadRotationState.Scope beginHeadRender(net.minecraft.entity.Entity entity, float partialTicks) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return ready && settings.rotations.getValue() && minecraft != null
                && entity instanceof EntityPlayerSP local && local == minecraft.thePlayer
                && minecraft.theWorld != null && local.worldObj == minecraft.theWorld
                ? headRotations.begin(local, partialTicks) : null;
    }

    public static void applyHeadModel(net.minecraft.entity.Entity entity,
                                      net.minecraft.client.model.ModelRenderer head) {
        if (ready && settings.rotations.getValue()) headRotations.applyToModel(entity, head);
    }

    /** Whole-body yaw for the rendered local player, or NaN when client rotations are hidden. */
    public static float serverBodyYaw(net.minecraft.entity.Entity entity) {
        return ready && settings.rotations.getValue() ? headRotations.bodyYaw(entity) : Float.NaN;
    }

    /** Suppresses only the local damage-camera tilt; hurt, death and other camera motion stay. */
    public static boolean suppressHurtTilt() {
        return ready && settings.noHurtTilt.getValue();
    }

    public static boolean safeWalk(net.minecraft.entity.Entity entity, boolean vanilla) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (vanilla || !ready || minecraft == null || entity != minecraft.thePlayer
                || !isCurrentPlayerUpdate(minecraft.thePlayer) || !movement.safeWalk()) return vanilla;
        return entity.onGround && entity.motionY <= 0 && !minecraft.thePlayer.capabilities.isFlying
                && entity.worldObj.getCollidingBoundingBoxes(entity,
                        entity.getEntityBoundingBox().offset(entity.motionX, -1, entity.motionZ)).isEmpty();
    }

    public static boolean groundless() {
        if (!ready) return false;
        var module = modules.getModule(myau.module.modules.combat.Criticals.class);
        return module != null && module.groundless();
    }

    public static void beforeAttack(net.minecraft.entity.player.EntityPlayer player, net.minecraft.entity.Entity target) {
        if (!ready || player != Minecraft.getMinecraft().thePlayer) return;
        var module = modules.getModule(myau.module.modules.combat.Criticals.class);
        if (module != null) module.beforeAttack((EntityPlayerSP) player, target);
    }

    public static boolean phase(net.minecraft.entity.Entity entity, boolean flight) {
        Minecraft mc = Minecraft.getMinecraft();
        return ready && mc != null && entity == mc.thePlayer && isCurrentPlayerUpdate(mc.thePlayer)
                && (flight ? movement.phaseFlight() : movement.phase());
    }

    public static void applyIncomingVelocity(net.minecraft.entity.Entity entity, double x, double y, double z) {
        var module = ready ? modules.getModule(myau.module.modules.combat.Velocity.class) : null;
        if (module != null && module.isOperational() && entity == Minecraft.getMinecraft().thePlayer)
            module.apply(entity, x, y, z);
        else
            entity.setVelocity(x, y, z);
    }

    public static boolean allowExplosionVelocity() {
        var module = ready ? modules.getModule(myau.module.modules.combat.Velocity.class) : null;
        return module == null || !module.isOperational() || module.allowExplosionVelocity.getValue();
    }

    public static boolean overlayActive() {
        Minecraft mc = Minecraft.getMinecraft();
        return ready && mc != null && (mc.currentScreen != null || !mc.inGameHasFocus || mc.isGamePaused());
    }

    public static boolean gameplayAllowed() { return gameplayAllowed(null); }

    public static boolean gameplayAllowed(Object owner) {
        return !overlayActive() || ClientSettings.ALLOW_MODULES_ON_OVERLAYS.effective(settings,
                owner instanceof Module module ? module : null);
    }

    private static boolean pausedModulesAllowed() {
        return settings.allowModulesOnOverlays.getValue() || modules.ordinaryModules().stream()
                .anyMatch(module -> module.isOperational() && gameplayAllowed(module));
    }

    public static void refreshSharedSettings() {
        if (!ready) return;
        for (Module module : modules.ordinaryModules()) module.refreshSharedSettings(settings);
    }

    public static boolean abilityFlight(EntityPlayerSP player) {
        return isCurrentPlayerUpdate(player) && !player.isRiding() && gameplayAllowed(movement.owner())
                && movement.abilityFlight();
    }

    public static double walkingYOffset(EntityPlayerSP player) {
        return isCurrentPlayerUpdate(player) ? movement.walkingYOffset() : 0;
    }

    public static boolean walkingOnGround(EntityPlayerSP player) {
        return isCurrentPlayerUpdate(player) && gameplayAllowed(movement.owner())
                ? movement.walkingOnGround(player.onGround) : player.onGround;
    }

    public static boolean removeItemUseSlowdown(EntityPlayerSP player) {
        if (!ready || player == null || player != Minecraft.getMinecraft().thePlayer) return false;
        var module = modules.getModule(myau.module.modules.movement.NoSlow.class);
        return module != null && module.removesSlowdown(player);
    }

    public static void updateNoSlowMovement(EntityPlayerSP player) {
        if (!ready || player == null || player != Minecraft.getMinecraft().thePlayer) return;
        var module = modules.getModule(myau.module.modules.movement.NoSlow.class);
        if (module != null) module.updateGrimMovement(player);
    }

    public static boolean forceVisualBlock(net.minecraft.entity.EntityLivingBase entity,
                                           net.minecraft.item.ItemStack renderedStack) {
        if (!ready || entity == null || entity != Minecraft.getMinecraft().thePlayer
                || renderedStack == null || renderedStack != entity.getHeldItem()) return false;
        var aura = modules.getModule(Aura.class);
        return aura != null && aura.shouldForceVisualBlock();
    }

    /** Queues a container action behind a sprint stop; false means the screen must handle it now. */
    public static boolean deferContainerAction(net.minecraft.client.gui.inventory.GuiContainer screen,
                                               net.minecraft.inventory.Slot slot, int slotId,
                                               int button, int clickType) {
        if (!ready || modules == null || screen == null) return false;
        var module = modules.getModule(myau.module.modules.player.InventoryMove.class);
        return module != null && module.deferContainerAction(screen, slot, slotId, button, clickType);
    }

    public static boolean allowSprint(net.minecraft.entity.Entity entity) {
        return !ready || entity != Minecraft.getMinecraft().thePlayer
                || (!sprint.suppressed() && !movement.blocksSprint());
    }

    public static boolean sprintSuppressed(EntityPlayerSP player) {
        if (!ready || modules == null || player == null) {
            return false;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || player != minecraft.thePlayer) {
            return false;
        }
        Sprint module = modules.getModule(Sprint.class);
        return module != null && module.suppressesSprintFor(player);
    }

    public static boolean sprintMovementAllowed(EntityPlayerSP player, float moveForward, float moveStrafe) {
        if (!ready || modules == null || player == null) {
            return moveForward >= 0.8F;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || player != minecraft.thePlayer) {
            return moveForward >= 0.8F;
        }
        if (sprint.suppressed()) {
            return false;
        }
        Sprint module = modules.getModule(Sprint.class);
        if (module == null) {
            return moveForward >= 0.8F;
        }
        return module.movementAllowsSprintFor(player, moveForward, moveStrafe);
    }

    public static boolean allowSprintWhileInteracting() {
        if (!ready || modules == null) {
            return false;
        }
        Sprint module = modules.getModule(Sprint.class);
        return module != null && module.isOperational() && module.allowSprintWhileInteracting.getValue();
    }

    public static boolean sprintWhileColliding() {
        if (!ready || modules == null) {
            return false;
        }
        Sprint module = modules.getModule(Sprint.class);
        return module != null && module.isOperational() && module.sprintWhileColliding.getValue();
    }

    /** Whether a sprinting jump should apply the vanilla sprint-jump horizontal boost.
     *  Always Sprint forced while stationary keeps sprinting state (FOV/packets) but must
     *  not generate movement, so the boost is suppressed in that case. */
    public static boolean sprintJumpBoostAllowed(net.minecraft.entity.Entity entity) {
        if (!ready || modules == null || entity == null) {
            return true;
        }
        if (!(entity instanceof net.minecraft.client.entity.EntityPlayerSP)) {
            return true;
        }
        net.minecraft.client.entity.EntityPlayerSP player = (net.minecraft.client.entity.EntityPlayerSP) entity;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || player != minecraft.thePlayer) {
            return true;
        }
        Sprint module = modules.getModule(Sprint.class);
        if (module == null || !module.isOperational() || !module.alwaysSprint.getValue()) {
            return true;
        }
        if (player.movementInput == null) {
            return true;
        }
        return player.movementInput.moveForward != 0.0F || player.movementInput.moveStrafe != 0.0F;
    }

    public static float movementYaw(net.minecraft.entity.Entity entity, float vanillaYaw) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return ready && minecraft != null && entity == minecraft.thePlayer && !entity.isRiding()
                ? rotationState.movementYaw(vanillaYaw) : vanillaYaw;
    }

    public static boolean allowVanillaAttack(net.minecraft.entity.player.EntityPlayer entity) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return !ready || minecraft == null || entity != minecraft.thePlayer || combatActions.allowVanillaAttack();
    }

    public static boolean allowVanillaUse(net.minecraft.entity.player.EntityPlayer entity) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return !ready || minecraft == null || entity != minecraft.thePlayer || combatActions.allowVanillaUse();
    }

    public static boolean cancelUse(net.minecraft.entity.player.EntityPlayer entity) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return ready && minecraft != null && entity == minecraft.thePlayer
                && EventManager.call(new myau.events.CancelUseEvent()).isCancelled();
    }

    public static int hitCooldown(int vanilla) {
        return ready ? InteractionManager.noClickDelay(combatActions.actionOwner(true)) ? 0 : vanilla : vanilla;
    }

    /** Associates an outgoing local attack with its target and server-facing aim. */
    public static void recordAttack(net.minecraft.entity.Entity target) {
        if (!ready || health == null || !(target instanceof net.minecraft.entity.EntityLivingBase living))
            return;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return;
        boolean silent = rotationState.active();
        float yaw = silent ? rotationState.serverYaw() : minecraft.thePlayer.rotationYaw;
        float pitch = silent ? rotationState.serverPitch() : minecraft.thePlayer.rotationPitch;
        health.recordAttack(living, yaw, pitch);
    }

    /** A fresh server hurt animation; Predict matches it against a pending local attack. */
    public static void entityHurt(net.minecraft.entity.EntityLivingBase entity) {
        if (ready && health != null) health.entityHurt(entity);
    }

    /** The local player took damage; identity is used when the event provides one. */
    public static void playerDamaged(net.minecraft.entity.Entity attacker) {
        if (ready && targetManager != null) targetManager.playerDamaged(attacker);
    }

    /** Fresh click lockout for the action that is executing, or direct input when none is. */
    public static Object actionOwner(boolean attack) {
        return combatActions == null ? null : combatActions.actionOwner(attack);
    }

    /** Extra local swing while an item use is running; the requesting action's policy decides. */
    public static boolean itemUseAnimation(Object owner) {
        return ready && InteractionManager.itemUseAnimations(owner);
    }

    public static boolean optimizedBlockHits() {
        return ready && InteractionManager.optimizedBlockHits();
    }

    /** C0A is sent during item use only when the executing action's Send Animations is effective. */
    public static boolean sendSwingAnimation() {
        if (!ready || combatActions == null) return false;
        Object owner = combatActions.actionOwner(false);
        if (owner == null) owner = combatActions.actionOwner(true);
        return InteractionManager.sendAnimations(owner);
    }

    public static boolean allowMultiActions(Object owner) {
        return ready && InteractionManager.multiActions(owner);
    }

    public static boolean multiModuleActions(Object owner) {
        return ready && InteractionManager.multiModuleActions(owner);
    }

    public static boolean raycast(Object owner) {
        return ready && InteractionManager.raycast(owner);
    }

    /** Direct player jump; retains normal jump eligibility and only removes the cooldown. */
    public static int jumpDelay(net.minecraft.entity.Entity entity, int vanilla) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return ready && minecraft != null && entity == minecraft.thePlayer && InteractionManager.noJumpDelay()
                ? 0 : vanilla;
    }

    /** Controller delay between block breaks; block hardness and break progress are untouched. */
    public static int blockBreakDelay(int vanilla) {
        return ready && InteractionManager.noBreakDelay() ? 0 : vanilla;
    }

    /** Repeat-use delay for non-block items; block placement keeps its own timing. */
    public static int useDelay(int vanilla, net.minecraft.item.ItemStack stack) {
        if (!ready || stack == null || myau.management.PlacementManager.isBlock(stack)) return vanilla;
        return InteractionManager.noUseDelay(actionOwner(false)) ? 0 : vanilla;
    }

    public static boolean keepSprint(net.minecraft.entity.player.EntityPlayer entity) {
        if (!ready || entity != Minecraft.getMinecraft().thePlayer) {
            return false;
        }
        KeepSprint module = modules.getModule(KeepSprint.class);
        if (module.isOperational() && module.shouldKeepSprint() && sprint.retain(module)) {
            return true;
        }
        sprint.release(module);
        return false;
    }

    public static double sprintMultiplier(net.minecraft.entity.player.EntityPlayer entity, double vanilla) {
        return keepSprint(entity) ? modules.getModule(KeepSprint.class).getMotionMultiplier(vanilla) : vanilla;
    }
}
