package myau.render.ui;

public record UiRect(float x, float y, float width, float height) {
    public UiRect {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(width)
                || !Float.isFinite(height) || width < 0 || height < 0)
            throw new IllegalArgumentException("Invalid UI bounds");
    }
    public UiRect intersect(UiRect other) {
        float left = Math.max(x, other.x), top = Math.max(y, other.y);
        return new UiRect(left, top, Math.max(0, Math.min(x + width, other.x + other.width) - left),
                Math.max(0, Math.min(y + height, other.y + other.height) - top));
    }
    public boolean contains(float px, float py) {
        return px >= x && py >= y && px < x + width && py < y + height;
    }
    public boolean empty() { return width == 0 || height == 0; }
    public boolean containsRounded(float px, float py, float radius) {
        return containsRounded(px, py, radius, UiCorners.SMOOTHING);
    }
    public boolean containsRounded(float px, float py, float radius, float smoothing) {
        if (!Float.isFinite(radius) || radius < 0) throw new IllegalArgumentException("Invalid corner radius");
        if (!contains(px, py)) return false;
        radius = Math.min(radius, Math.min(width, height) / 2);
        float dx = Math.max(0, Math.abs(px - x - width / 2) - width / 2 + radius);
        float dy = Math.max(0, Math.abs(py - y - height / 2) - height / 2 + radius);
        float curve = UiCorners.effective(smoothing, radius, width / 2, height / 2);
        return UiCorners.span(dx, dy, curve) <= radius;
    }
}
