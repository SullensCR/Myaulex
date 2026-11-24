package myau.management;

import myau.Myau;
import myau.util.KeyBindUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.network.NetworkManager;

/** Client-thread click intents. Frames schedule; the next vanilla input stage executes. */
public final class ClickActionManager {
    private static final class Channel {
        Object owner;
        KeyBinding binding;
        EntityPlayerSP player;
        Object world;
        NetworkManager connection;
        GuiScreen screen;
        int pending;
        boolean downThisStage;
    }

    private record Intent(Channel channel, Object owner, boolean attack, GuiContainer screen,
                          int slot, int window) {}
    private final java.util.ArrayDeque<Intent> pending = new java.util.ArrayDeque<>();
    private final java.util.function.IntPredicate physicalDown;
    private final java.util.function.BooleanSupplier shiftDown;

    public ClickActionManager() {
        this(KeyBindUtil::isKeyDown);
    }

    public ClickActionManager(java.util.function.IntPredicate physicalDown) {
        this(physicalDown, GuiScreen::isShiftKeyDown);
    }

    public ClickActionManager(java.util.function.IntPredicate physicalDown,
                              java.util.function.BooleanSupplier shiftDown) {
        this.physicalDown = java.util.Objects.requireNonNull(physicalDown);
        this.shiftDown = java.util.Objects.requireNonNull(shiftDown);
    }

    private final Channel left = new Channel();
    private final Channel right = new Channel();

    private Channel channel(boolean attack) { return attack ? left : right; }

    private boolean current(Channel channel) {
        Minecraft mc = Minecraft.getMinecraft();
        return mc != null && mc.thePlayer == channel.player && mc.theWorld == channel.world
                && channel.player != null && !channel.player.isDead
                && mc.currentScreen == channel.screen
                && channel.player.sendQueue.getNetworkManager() == channel.connection
                && channel.connection.isChannelOpen()
                && clickContextAllowed(mc, channel.owner)
                && Myau.inputs().ownedBy(channel.owner, channel.binding);
    }

    public boolean acquire(Object owner, boolean attack) {
        Minecraft mc = Minecraft.getMinecraft();
        if (owner == null || mc == null || mc.thePlayer == null || mc.theWorld == null
                || mc.thePlayer.isDead || mc.gameSettings == null
                || !clickContextAllowed(mc, owner))
            return false;
        Channel channel = channel(attack);
        if (channel.owner != null && !current(channel)) release(channel);
        if (channel.owner != null) return channel.owner == owner;
        KeyBinding binding = attack ? mc.gameSettings.keyBindAttack : mc.gameSettings.keyBindUseItem;
        if (!Myau.inputs().request(owner, binding, false)) return false;
        channel.owner = owner;
        channel.binding = binding;
        channel.player = mc.thePlayer;
        channel.world = mc.theWorld;
        channel.connection = mc.thePlayer.sendQueue.getNetworkManager();
        channel.screen = mc.currentScreen;
        return true;
    }

    public boolean ownedBy(Object owner, boolean attack) {
        Channel channel = channel(attack);
        return owner != null && channel.owner == owner && current(channel);
    }

    public boolean emit(Object owner, boolean attack, boolean down) {
        if (!ownedBy(owner, attack)) return false;
        Channel channel = channel(attack);
        if (channel.screen != null || !Myau.inputs().request(owner, channel.binding, down)) return false;
        return !down || enqueue(channel, owner, attack, null, -1, 0);
    }

    public boolean emitInventory(Object owner, boolean attack, GuiContainer screen, int slotId) {
        if (!ownedBy(owner, attack)) return false;
        Channel channel = channel(attack);
        if (channel.screen != screen || slotId < 0 || slotId >= screen.inventorySlots.inventorySlots.size())
            return false;
        return enqueue(channel, owner, attack, screen, slotId, screen.inventorySlots.windowId);
    }

    /** A queued DOWN replaces the initial manual pulse; an idle scheduler must not swallow it. */
    public boolean suppressPhysical(boolean attack) {
        Channel channel = channel(attack);
        return channel.owner != null && current(channel) && channel.downThisStage;
    }

    public boolean suppressHeldUse() {
        return right.owner != null && current(right);
    }

    private boolean enqueue(Channel channel, Object owner, boolean attack, GuiContainer screen, int slot, int window) {
        // Enough for normal high-CPS pairs; never retain a stall's unbounded click backlog.
        if (channel.pending >= 4) return false;
        pending.addLast(new Intent(channel, owner, attack, screen, slot, window));
        channel.pending++;
        return true;
    }

    public void drain() {
        left.downThisStage = right.downThisStage = false;
        validate(left);
        validate(right);
        for (Intent intent; (intent = pending.pollFirst()) != null;) {
            Channel channel = intent.channel;
            channel.pending--;
            if (!valid(intent)) continue;
            Minecraft mc = Minecraft.getMinecraft();
            if (intent.screen != null) {
                var screen = intent.screen;
                var slot = screen.myauHoveredSlot();
                int button = channel.binding.getKeyCode() < 0 ? channel.binding.getKeyCode() + 100
                        : intent.attack ? 0 : 1;
                if (button < 0 || button > 1 || screen.inventorySlots.windowId != intent.window
                        || mc.thePlayer.openContainer != screen.inventorySlots || slot == null
                        || slot.slotNumber != intent.slot || !slot.getHasStack()
                        || mc.thePlayer.inventory.getItemStack() != null || !shiftDown.getAsBoolean()) continue;
                boolean permitted = intent.attack ? Myau.combatActions().claimAttack(intent.owner)
                        : Myau.combatActions().claimUse(intent.owner);
                if (permitted) mc.playerController.windowClick(intent.window, intent.slot, button, 1, mc.thePlayer);
            } else if (intent.attack || !mc.thePlayer.isUsingItem()) {
                // Item use keeps scheduled attacks: clickMouse resolves them to the local 1.7
                // block-face swing without attacking or ending use. Use pulses stay suppressed,
                // since replaying them would restart the use action in the same stage.
                channel.downThisStage = true;
                Intent executing = intent;
                Myau.combatActions().runInput(intent.owner, intent.attack,
                        () -> valid(executing), () -> mc.myauClick(executing.attack));
            }
        }
    }

    private boolean valid(Intent intent) {
        return intent.channel.owner == intent.owner && current(intent.channel)
                && physicalDown.test(intent.channel.binding.getKeyCode());
    }

    private void validate(Channel channel) {
        if (channel.owner != null && (!current(channel) || !physicalDown.test(channel.binding.getKeyCode())))
            release(channel);
    }

    public void release(Object owner, boolean attack) {
        Channel channel = channel(attack);
        if (channel.owner == owner) release(channel);
    }

    public void releaseOwner(Object owner) {
        release(owner, true);
        release(owner, false);
    }

    public void reset() {
        release(left);
        release(right);
    }

    private static boolean clickContextAllowed(Minecraft mc, Object owner) {
        return Myau.gameplayAllowed(owner) || mc.currentScreen instanceof GuiContainer;
    }

    private void release(Channel channel) {
        if (channel.owner != null) Myau.inputs().release(channel.owner, channel.binding);
        pending.removeIf(intent -> intent.channel == channel);
        channel.owner = null;
        channel.binding = null;
        channel.player = null;
        channel.world = null;
        channel.connection = null;
        channel.screen = null;
        channel.pending = 0;
        channel.downThisStage = false;
    }
}
