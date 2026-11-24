package myau.util.math;

import java.security.SecureRandom;

/** Slinky's small xoshiro-family RNG and its stateful smoothing helpers. */
public final class RotationRandom {
    public static final RotationRandom SHARED = fresh();

    private int a;
    private int b;
    private int c;
    private int d;

    public RotationRandom(int a, int b, int c, int d) {
        if ((a | b | c | d) == 0) {
            throw new IllegalArgumentException("zero random state");
        }
        this.a = a;
        this.b = b;
        this.c = c;
        this.d = d;
    }

    private static RotationRandom fresh() {
        SecureRandom seed = new SecureRandom();
        int a = seed.nextInt();
        int b = seed.nextInt();
        int c = seed.nextInt();
        int d = seed.nextInt();
        if ((a | b | c | d) == 0) {
            d = 1;
        }
        return new RotationRandom(a, b, c, d);
    }

    public static double now() {
        return System.nanoTime() / 1.0E9;
    }

    private int next() {
        int sum = d + a;
        int rotated = Integer.rotateLeft(b ^ d, 11);
        int nextB = c ^ a ^ b;
        int nextA = a ^ b ^ d;
        int nextC = c ^ a ^ b << 9;
        a = nextA;
        b = nextB;
        c = nextC;
        d = rotated;
        return sum;
    }

    public float interval(float low, float high) {
        float value = (float) (next() >>> 8) * 0x1.0p-24F;
        return value * (high - low) + low;
    }

    public boolean chance(float threshold) {
        return threshold > interval(0, 1);
    }

    public int[] state() {
        return new int[] {a, b, c, d};
    }

    public static final class Gaussian {
        private boolean valid;
        private float cached;

        public float sample(RotationRandom random) {
            if (valid) {
                valid = false;
                return cached;
            }
            float x;
            float y;
            float radius;
            do {
                x = random.interval(0, 1) * 2 - 1;
                y = random.interval(0, 1) * 2 - 1;
                // Upstream measures the radius before its logarithm; keep that rounding order.
                radius = (float) Math.sqrt((double) x * x + (double) y * y);
            } while (radius >= 1 || radius == 0);
            // Java Math replaces upstream float log/sqrt; cast after each operation to keep float steps.
            float ratio = (float) Math.log(radius) * -2.0F / radius;
            float factor = (float) Math.sqrt(ratio);
            cached = y * factor;
            valid = true;
            return x * factor;
        }
    }

    public static final class Smooth {
        private double timestamp;
        private float left;
        private float right;

        public float sample(float low, float high, double duration, double now, RotationRandom random) {
            if (now > timestamp + duration) {
                timestamp = now;
                if (left == 0 && right == 0) {
                    do {
                        left = random.interval(0, 1);
                        right = random.interval(0, 1);
                    } while (Math.abs(left - right) < 0.2F);
                } else {
                    left = right;
                    do {
                        right = random.interval(0, 1);
                    } while (Math.abs(left - right) < 0.2F);
                }
            }
            double phase = (now - timestamp) / duration;
            double curve = (right - left) * phase + left;
            return (float) ((high - low) * curve + low);
        }

        public boolean gate(float low, float high, double duration, double now, RotationRandom random) {
            float comparison = random.interval(0, 1);
            return sample(low, high, duration, now, random) > comparison;
        }
    }
}
