package myau.render.model;

/** Distance-driven presentation clock; repeated render passes never advance it. */
public final class PlayerModelGait {
    private Object owner, world;
    private int tick = Integer.MIN_VALUE;
    private double phase, step;
    private float amount;

    public void reset() {
        owner = world = null;
        tick = Integer.MIN_VALUE;
        phase = step = amount = 0;
    }

    public float sample(Object nextOwner, Object nextWorld, int nextTick, float partial,
                        double dx, double dz, float facingYaw, boolean grounded,
                        boolean sprint, boolean sneak, float scale) {
        if (owner != nextOwner || world != nextWorld || nextTick < tick || (long) nextTick - tick > 20) {
            reset();
            owner = nextOwner;
            world = nextWorld;
        }
        if (tick != nextTick) {
            // shortcut: missed render ticks use the last pace; use tick sampling if low-FPS transitions need exact travel.
            phase = Math.IEEEremainder(phase + step * (tick == Integer.MIN_VALUE ? 0 : nextTick - tick), Math.PI * 2);
            tick = nextTick;
            double distance = Math.hypot(dx, dz);
            // Treat discontinuous position corrections as relocations, not footsteps.
            if (!grounded || !Double.isFinite(distance) || distance > 4) distance = 0;
            amount = (float) Math.min(1, distance / (sneak ? .065 : sprint ? .28 : .215));
            double yaw = Math.toRadians(facingYaw);
            double forward = -dx * Math.sin(yaw) + dz * Math.cos(yaw);
            double cycleDistance = (sneak ? 1.4 : sprint ? 3.8 : 2.8) * scale / PlayerModelScale.DEFAULT;
            step = Math.copySign(distance * Math.PI * 2 / cycleDistance, forward);
        }
        return (float) (phase + step * Math.max(0, Math.min(1, partial)));
    }

    public float amount() { return amount; }

    public static float facing(float previous, float current, float partial) {
        float delta = (current - previous) % 360;
        if (delta >= 180) delta -= 360;
        if (delta < -180) delta += 360;
        return previous + delta * partial;
    }
}
