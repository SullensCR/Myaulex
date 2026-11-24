package myau.platform;

/** Accumulates subpixel input without changing the game's integer input contract. */
public final class FractionalDelta {
    private double remainder;
    public void add(double amount) { if (Double.isFinite(amount)) remainder += amount; }
    public int take() { int result = (int)remainder; remainder -= result; return result; }
    public void clear() { remainder = 0; }
}
