package myau.module.modules.utilities.bridge;

import myau.util.math.RotationMath;
import myau.util.math.RotationRandom;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/** Source Bridge Assist decisions; adapters provide game input and owner-aware writes. */
public final class BridgeAssistState {
    private BridgeAssistState() {}

    public interface Input {
        boolean ready();

        boolean physicalSneak();

        boolean sneak();

        boolean ground();

        boolean block();

        float pitch();

        float yaw();

        float forward();

        double vertical();

        AxisAlignedBB box();

        double[] velocity();

        boolean backward();

        boolean forwardKey();

        boolean left();

        boolean right();

        float speed();

        boolean air(int var1, int var2, int var3);

        void sneak(boolean var1);

        void restore();

        MovingObjectPosition hit();

        Vec3 position();
    }

    public static final class Settings {
        public boolean requireSneak;
        public boolean down;
        public boolean notForward;
        public boolean holding;
        public boolean jump;
        public boolean randomize;
        public boolean avoidDouble;
        public float edge;
        public float unsneak;
        public int select;
    }

    public static final class State {
        public boolean owned;
        public boolean inputGate;
        public boolean actionGate;
        public int cooldown;
        public int grace;
        public float countdown;
        private final RotationRandom.Smooth edge = new RotationRandom.Smooth();
        private final RotationRandom.Smooth unsneak = new RotationRandom.Smooth();
        private final RotationRandom.Smooth extra = new RotationRandom.Smooth();

        public boolean footprintAir(BridgeAssistState.Input i, BridgeAssistState.Settings s, RotationRandom r, double now) {
            AxisAlignedBB b = i.box();
            double baseX = (b.minX + b.maxX) * 0.5D;
            double baseY = b.minY + -0.01D;
            double baseZ = (b.minZ + b.maxZ) * 0.5D;
            double radius = (double)s.edge;
            if (s.randomize) {
                radius -= (double)this.edge.sample(0.0F, 0.15000000596046448F, 5.0D, now, r);
                if (0.0 > radius) {
                    radius = 0.0;
                }
            }

            float forward = i.backward() ? 1.0F : 0.0F;
            if (i.forwardKey()) {
                forward += -1.0F;
            }

            float sideways = i.left() ? 1.0F : 0.0F;
            if (i.right()) {
                sideways += -1.0F;
            }

            double[] generated = RotationMath.movement(i.yaw(), forward, sideways, i.speed());
            double[] velocity = i.velocity();
            double x = baseX + (velocity[0] + generated[0]);
            double y = baseY + velocity[1] + 0.0;
            double z = baseZ + (velocity[2] + generated[1]);
            int lowX = (int) Math.floor(x - radius);
            int lowZ = (int) Math.floor(z - radius);
            int iy = (int) Math.floor(y);
            int highX = (int) Math.floor(x + radius);
            int highZ = (int) Math.floor(radius + z);
            return i.air(lowX, iy, lowZ)
                && (lowZ == highZ || i.air(lowX, iy, highZ))
                && (lowX == highX || i.air(highX, iy, lowZ) && (lowZ == highZ || i.air(highX, iy, highZ)));
        }

        public void update(BridgeAssistState.Input i, BridgeAssistState.Settings s, RotationRandom r, double now) {
            this.inputGate = this.actionGate = false;
            if (i.ready()) {
                if (this.cooldown > 0) {
                    this.cooldown--;
                }

                boolean physical = i.physicalSneak();
                if (s.requireSneak == physical && (!s.down || !(65.0F > i.pitch())) && (!s.notForward || !(i.forward() > 0.0F))) {
                    this.actionGate = s.select != 0;
                    if (s.holding) {
                        if (i.block()) {
                            this.grace = 2;
                        } else {
                            if (this.grace <= 0) {
                                this.release(i);
                                return;
                            }

                            this.grace--;
                        }
                    }

                    this.owned = true;
                    boolean sneaking = i.sneak();
                    if (sneaking) {
                        boolean countdownNeeded = false;
                        if (s.requireSneak) {
                            if (i.forward() >= 0.0F || this.cooldown <= 0) {
                                this.inputGate = s.avoidDouble;
                                return;
                            }
                        } else if (!i.ground() && (!s.jump || 0.0 > i.vertical())) {
                            countdownNeeded = true;
                        }

                        if (!countdownNeeded && this.footprintAir(i, s, r, now)) {
                            this.inputGate = s.avoidDouble;
                        } else {
                            this.countdown = this.countdown + -1.0F;
                            if (this.countdown > 0.0F) {
                                this.inputGate = s.avoidDouble;
                            } else {
                                i.sneak(false);
                                float next = s.unsneak;
                                if (s.randomize) {
                                    next += this.unsneak.sample(-0.5F, 0.5F, 30.0D, now, r);
                                    if (this.extra.gate(0.03999999910593033F, 0.07999999821186066F, 60.0D, now, r)) {
                                        next += r.interval(0.0F, 3.0F);
                                    }
                                }

                                this.countdown += next;
                            }
                        }
                    } else if (i.ground() || s.jump && !(0.0 > i.vertical())) {
                        if (this.footprintAir(i, s, r, now)) {
                            i.sneak(true);
                            this.inputGate = s.avoidDouble;
                        }
                    }
                } else {
                    this.release(i);
                }
            }
        }

        public void release(BridgeAssistState.Input i) {
            if (this.owned) {
                i.restore();
            }

            this.owned = false;
        }

        private static double absolute(double v) {
            return Double.longBitsToDouble(Double.doubleToRawLongBits(v) & 9223372036854775807L);
        }

        public boolean filter(BridgeAssistState.Input i) {
            if (this.cooldown == 20) {
                return false;
            } else {
                MovingObjectPosition hit = i.hit();
                boolean cancel = false;
                if (this.inputGate
                    && hit != null
                    && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                    && hit.sideHit != null
                    && hit.sideHit.ordinal() >= 2
                    && i.ground()
                    && i.forwardKey()
                    && !i.left()
                    && !i.right()) {
                    float folded = Float.intBitsToFloat(
                        Float.floatToRawIntBits((float)((double)i.yaw() % 90.0D)) & 2147483647
                    );
                    if (!(30.0F > folded) && !(folded > 60.0F)) {
                        Vec3 self = i.position();
                        Vec3 point = hit.hitVec;
                        double dy = point.yCoord - self.yCoord;
                        if (!(absolute(point.xCoord - self.xCoord) > 1.0D)
                            && !(-1.0D > dy)
                            && !(dy > 0.0)
                            && !(absolute(point.zCoord - self.zCoord) > 1.0D)) {
                            BlockPos block = hit.getBlockPos().offset(hit.sideHit);
                            double unit = 1.0D;
                            boolean inside = (double)block.getX() < self.xCoord
                                && self.xCoord < (double)block.getX() + unit
                                && (double)block.getZ() < self.zCoord
                                && self.zCoord < (double)block.getZ() + unit;
                            double margin = (inside ? 0.25D : 0.15D);
                            double upper = unit - margin;
                            double rx = absolute((point.xCoord % unit));
                            double rz = absolute((point.zCoord % unit));
                            cancel = !(upper < rx) && !(rx < margin) || !(upper < rz) && !(rz < margin);
                        }
                    }
                }

                if (!cancel && i.block()) {
                    this.cooldown = 20;
                }

                return cancel;
            }
        }

        public void clear(BridgeAssistState.Input i) {
            this.release(i);
            this.inputGate = this.actionGate = false;
            this.cooldown = this.grace = 0;
            this.countdown = 0.0F;
        }
    }
}
