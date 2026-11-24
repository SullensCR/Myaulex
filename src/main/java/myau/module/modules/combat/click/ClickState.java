package myau.module.modules.combat.click;

import myau.util.math.RotationMath;
import myau.util.math.RotationRandom;

/** Stateful one-button port of the source click scheduler. */
public final class ClickState {
    private static final double MIN_REMAINING = -0.2D;
    private static final double IDLE_REMAINING = 1.035D;
    private static final double INVENTORY_IDLE = 0.001D;
    private static final double INVENTORY_RANDOM_IDLE = 0.05D;
    private static final double INVENTORY_GATE_PERIOD = 10.0D;
    private static final double INVENTORY_PERIOD = 120.0D;
    private static final double AMPLITUDE_PERIOD = 30.0D;
    private static final double SLOW_PERIOD = 120.0D;
    private static final double MEDIUM_PERIOD = 30.0D;
    private static final double FAST_PERIOD = 5.0D;
    private static final double EXHAUST_GATE_PERIOD = 300.0D;
    private static final double DISTANT_TARGET = 25.0D;
    private static final double BUTTERFLY_BASE = 1.0D;
    private static final double BUTTERFLY_OFFSET = -0.014D;
    private static final double EXHAUST_NOISE_SCALE = 0.01D;
    private static final double EXHAUST_INTERVAL_OFFSET = 0.02D;
    private static final float AMPLITUDE_LOW = 0.2F, AMPLITUDE_HIGH = 0.3F;
    private static final float RANDOM_RATE_LOW = -0.1F, RANDOM_RATE_HIGH = 0.1F;
    private static final float FAST_RATE_LOW = -0.05F, FAST_RATE_HIGH = 0.05F;
    private static final float BUTTERFLY_QUICK_LOW = 0.94F, BUTTERFLY_QUICK_HIGH = 0.97F;
    private static final float EXHAUST_COUNT_FIRST_LOW = 0.03F, EXHAUST_COUNT_FIRST_HIGH = 0.06F;
    private static final float EXHAUST_COUNT_NEXT_LOW = 0.12F, EXHAUST_COUNT_NEXT_HIGH = 0.15F;
    private static final float EXHAUST_THRESHOLD_MAX = 1.0F;
    private static final float BASE_CLICK_INTERVAL = 0.5F;
    private static final float TURN_SCALE = 20.0F;
    private static final float MOTION_BIAS = 0.08F;
    private static final float EXHAUST_BIAS = 0.02F, EXHAUST_GATE_RANGE = 0.04F;
    private static final float QUICK_INTERVAL = 0.014000000432133675F;

    private double remaining;
    private double previousInterval;
    private int adjustmentCount;
    private int hitKind;
    private int previousSlot = -1;
    private boolean modifier;
    private boolean inventoryWasPressed;
    private boolean quick;
    private boolean lastAdjusted;
    private boolean releaseRequested;
    private float previousYaw;
    private float previousPitch;
    private boolean orientationReady;
    private final RotationRandom random;
    private final RotationRandom.Smooth inventoryGate = new RotationRandom.Smooth();
    private final RotationRandom.Smooth inventoryDelay = new RotationRandom.Smooth();
    private final RotationRandom.Smooth amplitude = new RotationRandom.Smooth();
    private final RotationRandom.Smooth slow = new RotationRandom.Smooth();
    private final RotationRandom.Smooth medium = new RotationRandom.Smooth();
    private final RotationRandom.Smooth fast = new RotationRandom.Smooth();
    private final RotationRandom.Smooth quickGate = new RotationRandom.Smooth();
    private final RotationRandom.Smooth exhaustGate = new RotationRandom.Smooth();
    private final RotationRandom.Smooth exhaustCountWave = new RotationRandom.Smooth();
    private final RotationRandom.Gaussian wave = new RotationRandom.Gaussian();
    private final RotationRandom.Gaussian exhaustWave = new RotationRandom.Gaussian();

    public ClickState(RotationRandom random) { this.random = random; }

    public void reset() {
        remaining = previousInterval = 0.0D;
        adjustmentCount = hitKind = 0;
        previousSlot = -1;
        modifier = inventoryWasPressed = quick = lastAdjusted = releaseRequested = orientationReady = false;
    }

    public void advance(Input input, Settings settings, double elapsedSeconds, double now) {
        releaseRequested = false;
        if (!orientationReady) captureOrientation(input.yaw(), input.pitch());
        double elapsed = Double.isFinite(elapsedSeconds) ? Math.max(0.0D, elapsedSeconds) : 0.0D;
        if (elapsed > 0.25D) {
            remaining = 0.0D;
            return;
        }
        remaining = Math.max(MIN_REMAINING, remaining - elapsed);
        if (remaining <= 0.0D) {
            boolean hardware = input.hardware();
            int physical = (hardware ^ modifier ? 1 : 0) | (modifier ? 2 : 0);
            int synthetic = modifier ? 1 : 0;
            while (input.ready()) {
                if (((physical | synthetic) & 1) == 0) {
                    cleanup(IDLE_REMAINING);
                    input.release();
                    return;
                }
                boolean reject = hitKind == 1 && settings.blockBreak
                        || settings.weapon && !input.weapon()
                        || settings.notUsingItem && (input.usingItem() || (physical & synthetic & 1) != 0);
                if (reject) {
                    if (synthetic != 1) {
                        cleanup(0.0D);
                        releaseRequested = true;
                        return;
                    }
                    if (!input.emit((physical & 1) == 0)) releaseRequested = true;
                    modifier = false;
                    cleanup(0.0D);
                    return;
                }
                if (!settings.notUsingItem && (physical & synthetic & 1) != 0) {
                    if (!input.emit(false)) releaseRequested = true;
                    modifier = false;
                    cleanup(0.0D);
                    return;
                }
                if ((physical & 1) != 0) {
                    if (!input.emit(false)) {
                        cleanup(0.0D);
                        releaseRequested = true;
                        return;
                    }
                    remaining = previousInterval + remaining;
                } else {
                    if (!input.emit(true)) {
                        cleanup(0.0D);
                        releaseRequested = true;
                        return;
                    }
                    float rate = settings.cps;
                    if (settings.randomize) {
                        float amp = amplitude.sample(AMPLITUDE_LOW, AMPLITUDE_HIGH, AMPLITUDE_PERIOD, now, random);
                        float a = slow.sample(RANDOM_RATE_LOW, RANDOM_RATE_HIGH, SLOW_PERIOD, now, random);
                        float b = medium.sample(RANDOM_RATE_LOW, RANDOM_RATE_HIGH, MEDIUM_PERIOD, now, random);
                        float c = fast.sample(FAST_RATE_LOW, FAST_RATE_HIGH, FAST_PERIOD, now, random);
                        rate *= a + 1.0F + b + c;
                        rate *= wave.sample(random) * amp + 1.0F;
                    }
                    double interval;
                    if (settings.pattern == 1 && quick) {
                        interval = QUICK_INTERVAL;
                        quick = false;
                    } else {
                        interval = settings.pattern == 1
                                ? BUTTERFLY_BASE / rate + BUTTERFLY_OFFSET
                                : BASE_CLICK_INTERVAL / rate;
                        float turn = RotationMath.magnitude(input.yaw() - previousYaw, input.pitch() - previousPitch);
                        float bias = turn / TURN_SCALE;
                        if (!input.target() || input.targetDistanceSquared() > DISTANT_TARGET) bias += MOTION_BIAS;
                        interval = adjust(interval, bias, settings.exhaust, now);
                        if (settings.pattern == 1 && !lastAdjusted)
                            quick = random.chance(quickGate.gate(BUTTERFLY_QUICK_LOW, BUTTERFLY_QUICK_HIGH,
                                    MEDIUM_PERIOD, now, random) ? 1.0F : 0.0F);
                    }
                    remaining += interval;
                    previousInterval = interval;
                }
                physical ^= 1;
                synthetic ^= 1;
                modifier = synthetic != 0;
                if (remaining > 0.0D) return;
            }
            menu(input, settings, now);
        }
    }

    private void menu(Input input, Settings settings, double now) {
        if (modifier) modifier = false;
        if (!input.menu()) {
            cleanup(IDLE_REMAINING);
        } else {
            boolean primary = input.inventoryPrimary();
            if (primary && inventoryWasPressed) {
                int slot = input.slot();
                if (settings.inventory && input.shift() && slot != -1 && !input.cursorStack() && slot != previousSlot) {
                    previousSlot = slot;
                    if (!input.slotStack() && inventoryGate.gate(0.6F, 0.8F, INVENTORY_GATE_PERIOD, now, random)) {
                        idleMenu(settings);
                    } else {
                        if (!input.inventoryClick()) releaseRequested = true;
                        if (settings.inventoryRandomize) {
                            boolean longer = inventoryDelay.gate(0.04F, 0.08F, INVENTORY_GATE_PERIOD, now, random);
                            remaining += inventoryInterval(longer);
                        } else {
                            remaining += INVENTORY_IDLE;
                        }
                    }
                } else {
                    idleMenu(settings);
                }
            } else {
                inventoryWasPressed = primary;
                idleMenu(settings);
            }
        }
    }

    private double inventoryInterval(boolean longer) { return random.interval(longer ? 0.15F : 0.06F, longer ? 0.25F : 0.075F); }

    private void idleMenu(Settings settings) { remaining = (settings.inventoryRandomize ? INVENTORY_RANDOM_IDLE : INVENTORY_IDLE) + remaining; }

    private double adjust(double interval, float bias, boolean exhaust, double now) {
        lastAdjusted = false;
        int count = adjustmentCount;
        if (count < 1) {
            if (!exhaust || !exhaustGate.gate((float)(EXHAUST_BIAS + bias), bias + EXHAUST_GATE_RANGE,
                    EXHAUST_GATE_PERIOD, now, random)) return interval;
            float threshold = random.interval(0.0F, EXHAUST_THRESHOLD_MAX);
            float first = exhaustCountWave.sample(EXHAUST_COUNT_FIRST_LOW, EXHAUST_COUNT_FIRST_HIGH,
                    INVENTORY_PERIOD, now, random);
            count = first > threshold ? 3 : (exhaustCountWave.sample(EXHAUST_COUNT_NEXT_LOW,
                    EXHAUST_COUNT_NEXT_HIGH, INVENTORY_PERIOD, now, random) > threshold ? 1 : 0) + 1;
        }
        adjustmentCount = count - 1;
        lastAdjusted = true;
        return interval + exhaustWave.sample(random) * EXHAUST_NOISE_SCALE + EXHAUST_INTERVAL_OFFSET;
    }

    private void cleanup(double idle) {
        remaining = idle;
        previousSlot = -1;
    }

    public void captureOrientation(float yaw, float pitch) { previousYaw = yaw; previousPitch = pitch; orientationReady = true; }
    public void refreshHitKind(int hitKind) { this.hitKind = hitKind; }

    public boolean releaseRequested() { return releaseRequested; }
    public double remaining() { return remaining; }
    public double previousInterval() { return previousInterval; }
    public boolean modifier() { return modifier; }

    public interface Input {
        boolean ready();
        boolean hardware();
        int hitKind();
        boolean menu();
        boolean inventoryPrimary();
        boolean shift();
        int slot();
        boolean cursorStack();
        boolean slotStack();
        boolean weapon();
        boolean usingItem();
        float yaw();
        float pitch();
        boolean target();
        double targetDistanceSquared();
        boolean emit(boolean down);
        boolean inventoryClick();
        void release();
    }

    public static final class Settings {
        public int pattern;
        public float cps;
        public boolean randomize;
        public boolean exhaust;
        public boolean blockBreak;
        public boolean inventory;
        public boolean inventoryRandomize;
        public boolean weapon;
        public boolean notUsingItem;
    }
}
