package myau.module.modules.combat;

import java.util.concurrent.ThreadLocalRandom;
import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.FrameEvent;
import myau.events.TickEvent;
import myau.module.Module;
import myau.module.modules.combat.click.ClickState;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.ModeProperty;
import myau.util.ItemUtil;
import myau.util.KeyBindUtil;
import myau.util.math.RotationRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.MovingObjectPosition.MovingObjectType;

/** Independent, owner-aware attack and use click schedules. */
public final class AutoClicker extends Module {
    private static Minecraft mc() { return Minecraft.getMinecraft(); }

    public final BooleanProperty leftClicks = new BooleanProperty("left-clicks", true);
    public final FloatProperty leftTargetCPS = new FloatProperty("left-target-cps", 10.0F, 1.0F, 20.0F, leftClicks::getValue);
    public final BooleanProperty rightClicks = new BooleanProperty("right-clicks", true);
    public final FloatProperty rightTargetCPS = new FloatProperty("right-target-cps", 10.0F, 1.0F, 20.0F, rightClicks::getValue);
    public final BooleanProperty breakBlocks = new BooleanProperty("allow-breaking-blocks", true);
    public final BooleanProperty weaponsOnly = new BooleanProperty("weapons-only", true);
    public final ModeProperty leftPattern = new ModeProperty("left-pattern", 0, new String[] {"Jitter", "Butterfly"}, leftClicks::getValue);
    public final BooleanProperty leftRandomize = new BooleanProperty("left-randomize", true, leftClicks::getValue);
    public final BooleanProperty leftExhaust = new BooleanProperty("left-exhaust", true, leftClicks::getValue);
    public final ModeProperty rightPattern = new ModeProperty("right-pattern", 0, new String[] {"Jitter", "Butterfly"}, rightClicks::getValue);
    public final BooleanProperty rightRandomize = new BooleanProperty("right-randomize", true, rightClicks::getValue);
    public final BooleanProperty rightExhaust = new BooleanProperty("right-exhaust", true, rightClicks::getValue);
    public final BooleanProperty inventory = new BooleanProperty("allow-inventory", false);
    public final BooleanProperty inventoryRandomize = new BooleanProperty("inventory-randomize", true, inventory::getValue);
    public final BooleanProperty notUsingItem = new BooleanProperty("require-not-using-item", false);

    private final Channel left = new Channel(true, seed());
    private final Channel right = new Channel(false, seed());

    public AutoClicker() {
        super("AutoClicker", false);
        leftTargetCPS.childOf(leftClicks);
        leftPattern.childOf(leftClicks);
        leftRandomize.childOf(leftClicks);
        leftExhaust.childOf(leftClicks);
        rightTargetCPS.childOf(rightClicks);
        rightPattern.childOf(rightClicks);
        rightRandomize.childOf(rightClicks);
        rightExhaust.childOf(rightClicks);
        inventoryRandomize.childOf(inventory);
    }

    private static RotationRandom seed() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int a = random.nextInt(), b = random.nextInt(), c = random.nextInt(), d = random.nextInt();
        if ((a | b | c | d) == 0) d = 1;
        return new RotationRandom(a, b, c, d);
    }

    @Override
    public void onEnabled() { reset(); }

    @Override
    public void onDisabled() { reset(); }

    @EventTarget
    public void onTick(TickEvent event) {
        if (event.getType() == EventType.PRE && isOperational()) {
            Minecraft minecraft = mc();
            if (minecraft.thePlayer == null || minecraft.theWorld == null) reset();
            else if (minecraft.inGameHasFocus && minecraft.currentScreen == null) {
                left.state.captureOrientation(minecraft.thePlayer.rotationYaw, minecraft.thePlayer.rotationPitch);
                right.state.captureOrientation(minecraft.thePlayer.rotationYaw, minecraft.thePlayer.rotationPitch);
                int hit = left.hitKind();
                left.state.refreshHitKind(hit);
                right.state.refreshHitKind(hit);
            }
        }
    }

    @EventTarget
    public void onFrame(FrameEvent event) {
        Minecraft minecraft = mc();
        if (!isOperational()) return;
        if (minecraft.gameSettings == null || minecraft.thePlayer == null
                || minecraft.theWorld == null || minecraft.thePlayer.isDead) {
            reset();
            return;
        }
        boolean container = minecraft.currentScreen instanceof GuiContainer;
        if (minecraft.currentScreen != null && (!container || !inventory.getValue())) {
            reset();
            return;
        }
        if (!container && !Myau.gameplayAllowed(AutoClicker.this)) {
            reset();
            return;
        }
        left.advance(leftClicks.getValue(), leftTargetCPS.getValue(), leftPattern.getValue(),
                leftRandomize.getValue(), leftExhaust.getValue(), breakBlocks.getValue(), event.elapsedSeconds());
        right.advance(rightClicks.getValue(), rightTargetCPS.getValue(), rightPattern.getValue(),
                rightRandomize.getValue(), rightExhaust.getValue(), false, event.elapsedSeconds());
    }

    private void reset() {
        Myau.clicks().release(this, true);
        Myau.clicks().release(this, false);
        left.state.reset();
        right.state.reset();
    }

    @Override
    public String[] getSuffix() {
        return new String[] {String.format("%.1f / %.1f", leftTargetCPS.getValue(), rightTargetCPS.getValue())};
    }

    private final class Channel implements ClickState.Input {
        private final boolean attack;
        private final ClickState state;

        Channel(boolean attack, RotationRandom random) {
            this.attack = attack;
            this.state = new ClickState(random);
        }

        void advance(boolean enabled, float cps, int pattern, boolean randomize, boolean exhaust,
                     boolean blockBreak, double elapsed) {
            Minecraft minecraft = mc();
            if (!enabled) {
                if (Myau.clicks().ownedBy(AutoClicker.this, attack)) Myau.clicks().release(AutoClicker.this, attack);
                state.reset();
                return;
            }
            boolean mayOwn = ready() || menu() && inventory.getValue() && minecraft.currentScreen instanceof GuiContainer;
            if (mayOwn && hardware() && !Myau.clicks().ownedBy(AutoClicker.this, attack)
                    && !Myau.clicks().acquire(AutoClicker.this, attack)) {
                state.reset();
                return;
            }
            ClickState.Settings settings = new ClickState.Settings();
            settings.cps = cps;
            settings.pattern = pattern;
            settings.randomize = randomize;
            settings.exhaust = exhaust;
            settings.blockBreak = blockBreak;
            settings.inventory = inventory.getValue();
            settings.inventoryRandomize = inventoryRandomize.getValue();
            settings.weapon = weaponsOnly.getValue();
            settings.notUsingItem = notUsingItem.getValue();
            state.advance(this, settings, elapsed, RotationRandom.now());
            if (state.releaseRequested()) {
                Myau.clicks().release(AutoClicker.this, attack);
                state.reset();
            } else if (!hardware()) {
                // Preserve the source scheduler's residual/random phases on physical release.
                Myau.clicks().release(AutoClicker.this, attack);
            }
        }

        @Override public boolean ready() {
            Minecraft minecraft = mc();
            return minecraft.thePlayer != null && minecraft.theWorld != null && Myau.gameplayAllowed(AutoClicker.this);
        }
        @Override public int hitKind() {
            if (mc().objectMouseOver == null || mc().objectMouseOver.typeOfHit == MovingObjectType.MISS) return 0;
            return mc().objectMouseOver.typeOfHit == MovingObjectType.BLOCK ? 1 : 2;
        }
        @Override public boolean hardware() {
            Minecraft minecraft = mc();
            if (minecraft.gameSettings == null) return false;
            KeyBinding key = attack ? minecraft.gameSettings.keyBindAttack : minecraft.gameSettings.keyBindUseItem;
            return KeyBindUtil.isKeyDown(key.getKeyCode());
        }
        @Override public boolean menu() { return mc().currentScreen != null; }
        @Override public boolean inventoryPrimary() { return hardware(); }
        @Override public boolean shift() { return GuiScreen.isShiftKeyDown(); }
        @Override public int slot() {
            return mc().currentScreen instanceof GuiContainer screen && screen.myauHoveredSlot() != null
                    ? screen.myauHoveredSlot().slotNumber : -1;
        }
        @Override public boolean cursorStack() {
            return mc().thePlayer == null || mc().thePlayer.inventory.getItemStack() != null;
        }
        @Override public boolean slotStack() {
            return mc().currentScreen instanceof GuiContainer screen
                    && screen.myauHoveredSlot() != null && screen.myauHoveredSlot().getHasStack();
        }
        @Override public boolean weapon() { return ItemUtil.isCombatWeapon(mc().thePlayer.getHeldItem()); }
        @Override public boolean usingItem() { return mc().thePlayer.isUsingItem(); }
        @Override public float yaw() { return mc().thePlayer.rotationYaw; }
        @Override public float pitch() { return mc().thePlayer.rotationPitch; }
        @Override public boolean target() {
            return mc().objectMouseOver != null && mc().objectMouseOver.typeOfHit == MovingObjectType.ENTITY
                    && mc().objectMouseOver.entityHit != null;
        }
        @Override public double targetDistanceSquared() {
            return target() ? mc().thePlayer.getDistanceSqToEntity(mc().objectMouseOver.entityHit) : Double.POSITIVE_INFINITY;
        }
        @Override public boolean emit(boolean down) {
            if (menu()) return false;
            // The input stage may already have released ownership after observing hardware-up.
            // In that case vanilla has restored the physical state, so its logical up is complete.
            return !down && !Myau.clicks().ownedBy(AutoClicker.this, attack)
                    || Myau.clicks().emit(AutoClicker.this, attack, down);
        }
        @Override public boolean inventoryClick() {
            return mc().currentScreen instanceof GuiContainer screen && slot() >= 0
                    && Myau.clicks().emitInventory(AutoClicker.this, attack, screen, slot());
        }
        @Override public void release() { Myau.clicks().release(AutoClicker.this, attack); }
    }
}
