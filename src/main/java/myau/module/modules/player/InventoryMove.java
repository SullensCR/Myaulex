package myau.module.modules.player;

import java.util.ArrayDeque;
import java.util.function.IntPredicate;
import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.InputResetEvent;
import myau.events.PacketEvent;
import myau.events.ScreenOpenedEvent;
import myau.events.TickEvent;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.util.KeyBindUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.Slot;
import net.minecraft.network.play.client.C0DPacketCloseWindow;

/**
 * Keeps movement keys active while a container or GUI screen has focus. Vanilla
 * releases every key binding when a screen opens and stops updating bindings
 * from the keyboard, so the physical state is mirrored back each tick. Movement
 * that was already in progress when the screen opened is left untouched, so the
 * options only gate input started while the screen is up.
 */
public final class InventoryMove extends Module {
    /** Container actions are replayed one tick later, so a stall must not grow the backlog. */
    private static final int MAX_PENDING = 4;

    public final BooleanProperty allowJump = new BooleanProperty("allow-jump", true);
    public final BooleanProperty allowSprint = new BooleanProperty("allow-sprint", true);
    public final BooleanProperty cancelOnAction = new BooleanProperty("cancel-on-action", false,
            () -> this.allowSprint.getValue());
    public final BooleanProperty allowSneak = new BooleanProperty("allow-sneak", true);
    public final BooleanProperty cancelClosePacket = new BooleanProperty("cancel-close-packet", false);

    private final IntPredicate physicalDown;
    private final ArrayDeque<PendingAction> pending = new ArrayDeque<>();
    private boolean replaying;
    private boolean sprintPending;
    private GuiScreen movementScreen;
    private boolean protectedJump;
    private boolean protectedSneak;
    private boolean protectedSprintKey;
    private boolean protectedSprintState;

    public InventoryMove() {
        this(KeyBindUtil::isKeyDown);
    }

    InventoryMove(IntPredicate physicalDown) {
        super("InventoryMove", false);
        this.physicalDown = physicalDown;
        cancelOnAction.childOf(allowSprint);
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (event.getType() != EventType.PRE) {
            return;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        EntityPlayerSP player = minecraft == null ? null : minecraft.thePlayer;
        GuiScreen screen = minecraft == null ? null : minecraft.currentScreen;
        if (!isOperational() || minecraft.theWorld == null || player == null || player.isDead
                || screen == null || screen.myauCapturesTextInput()) {
            clearPreOpenedMovement();
            releaseAll();
            return;
        }
        if (movementScreen != screen) {
            movementScreen = screen;
            capturePreOpenedMovement(minecraft, player);
        }
        replayPending(minecraft, player);
        mirrorMovement(minecraft, player);
    }

    /**
     * Defers a container action while sprinting. The player update later this
     * tick sends the sprint stop, and {@link #replayPending} runs the action on
     * the next tick before vanilla can restart sprinting.
     *
     * @return true when the action was queued and the screen must not run it now
     */
    public boolean deferContainerAction(GuiContainer screen, Slot slot, int slotId, int button, int clickType) {
        if (replaying || !isOperational() || !allowSprint.getValue() || !cancelOnAction.getValue()) {
            return false;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        EntityPlayerSP player = minecraft == null ? null : minecraft.thePlayer;
        if (player == null || player.isDead || minecraft.theWorld == null
                || minecraft.currentScreen != screen || player.openContainer != screen.inventorySlots
                || (!player.isSprinting() && !sprintPending) || pending.size() >= MAX_PENDING) {
            return false;
        }
        // Another owner keeps sprint alive, so the sprint stop could not reach the server first.
        if (!Myau.sprint().suppress(this)) {
            return false;
        }
        sprintPending = true;
        pending.addLast(new PendingAction(screen, player, slot, slotId, button, clickType,
                screen.inventorySlots, screen.inventorySlots.windowId));
        return true;
    }

    private void replayPending(Minecraft minecraft, EntityPlayerSP player) {
        if (pending.isEmpty()) {
            return;
        }
        replaying = true;
        try {
            for (PendingAction action; (action = pending.pollFirst()) != null; ) {
                if (minecraft.currentScreen != action.screen || player != action.player
                        || player.openContainer != action.container
                        || action.screen.inventorySlots.windowId != action.windowId) {
                    continue;
                }
                action.screen.myauReplayWindowClick(action.slot, action.slotId, action.button, action.clickType);
            }
        } finally {
            replaying = false;
        }
        if (sprintPending) {
            sprintPending = false;
            Myau.sprint().release(this);
            player.setSprinting(true);
        }
    }

    /**
     * Records the movement that was already running when the screen appeared. A
     * key keeps its exemption only while it stays held, so options apply again to
     * keys pressed later. Sprint is exempt while the sprint state itself lasts.
     */
    private void capturePreOpenedMovement(Minecraft minecraft, EntityPlayerSP player) {
        var keys = minecraft.gameSettings;
        protectedJump = physicalDown.test(keys.keyBindJump.getKeyCode());
        protectedSneak = physicalDown.test(keys.keyBindSneak.getKeyCode());
        protectedSprintKey = physicalDown.test(keys.keyBindSprint.getKeyCode());
        protectedSprintState = player.isSprinting();
    }

    private void clearPreOpenedMovement() {
        movementScreen = null;
        protectedJump = false;
        protectedSneak = false;
        protectedSprintKey = false;
        protectedSprintState = false;
    }

    private void mirrorMovement(Minecraft minecraft, EntityPlayerSP player) {
        var keys = minecraft.gameSettings;
        apply(keys.keyBindForward, true);
        apply(keys.keyBindBack, true);
        apply(keys.keyBindLeft, true);
        apply(keys.keyBindRight, true);
        boolean jumpHeld = physicalDown.test(keys.keyBindJump.getKeyCode());
        if (protectedJump && !jumpHeld) {
            protectedJump = false;
        }
        apply(keys.keyBindJump, allowJump.getValue() || protectedJump);
        boolean sneakHeld = physicalDown.test(keys.keyBindSneak.getKeyCode());
        if (protectedSneak && !sneakHeld) {
            protectedSneak = false;
        }
        apply(keys.keyBindSneak, allowSneak.getValue() || protectedSneak);
        boolean sprintHeld = physicalDown.test(keys.keyBindSprint.getKeyCode());
        if (protectedSprintKey && !sprintHeld) {
            protectedSprintKey = false;
        }
        boolean sprintOngoing = protectedSprintState && player.isSprinting();
        if (sprintOngoing) {
            // Keep the active sprint alive; another owner can still suppress it.
            Myau.sprint().force(this);
        } else if (allowSprint.getValue() || protectedSprintKey) {
            Myau.sprint().permit(this);
        } else {
            Myau.sprint().suppress(this);
        }
        if (!player.isSprinting()) {
            protectedSprintState = false;
        }
    }

    private void apply(KeyBinding binding, boolean allowed) {
        if (!allowed) {
            // Suppress the binding so a held key cannot act behind the disabled option.
            Myau.inputs().request(this, binding, false);
        } else if (physicalDown.test(binding.getKeyCode())) {
            Myau.inputs().hold(this, binding);
        } else {
            Myau.inputs().release(this, binding);
        }
    }

    private void releaseAll() {
        boolean restoreSprint = sprintPending;
        sprintPending = false;
        pending.clear();
        Myau.sprint().release(this);
        if (Myau.inputs() != null) {
            Myau.inputs().releaseOwner(this);
        }
        if (restoreSprint) {
            Minecraft minecraft = Minecraft.getMinecraft();
            EntityPlayerSP player = minecraft == null ? null : minecraft.thePlayer;
            if (player != null && !player.isDead) {
                player.setSprinting(true);
            }
        }
    }

    /**
     * Drops the CLOSE_WINDOW packet sent when a screen closes. The client still
     * closes the screen locally; the server simply keeps the container registered.
     */
    @EventTarget(Priority.LOWEST)
    public void onPacket(PacketEvent event) {
        if (event.getType() != EventType.SEND || event.isCancelled() || !isOperational()
                || !cancelClosePacket.getValue() || !(event.getPacket() instanceof C0DPacketCloseWindow)) {
            return;
        }
        event.setCancelled(true);
    }

    @EventTarget
    public void onInputReset(InputResetEvent event) {
        releaseAll();
    }

    /**
     * Vanilla releases the movement keys as the screen opens, and the player update later in
     * the same frame stops sprint from them. Capture and hold here, before that update.
     */
    @EventTarget
    public void onScreenOpened(ScreenOpenedEvent event) {
        Minecraft minecraft = Minecraft.getMinecraft();
        EntityPlayerSP player = minecraft == null ? null : minecraft.thePlayer;
        if (!isOperational() || player == null || minecraft.theWorld == null || player.isDead
                || event.screen() == null || event.screen().myauCapturesTextInput()) {
            return;
        }
        movementScreen = event.screen();
        capturePreOpenedMovement(minecraft, player);
        mirrorMovement(minecraft, player);
    }

    @Override
    public void onDisabled() {
        releaseAll();
    }

    private record PendingAction(GuiContainer screen, EntityPlayerSP player, Slot slot, int slotId,
                                 int button, int clickType, Object container, int windowId) {}
}
