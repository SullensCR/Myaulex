package myau.render.lab;

/** Small immutable rectangle used by lab layout and hit testing. */
public record LabRect(float x, float y, float width, float height) {
    public boolean contains(float px, float py) {
        return px >= x && py >= y && px < x + width && py < y + height;
    }

    public LabRect intersect(LabRect other) {
        float left = Math.max(x, other.x);
        float top = Math.max(y, other.y);
        float right = Math.min(x + width, other.x + other.width);
        float bottom = Math.min(y + height, other.y + other.height);
        return new LabRect(left, top, Math.max(0, right - left), Math.max(0, bottom - top));
    }

    public LabRect translate(float dx, float dy) {
        return new LabRect(x + dx, y + dy, width, height);
    }
}
