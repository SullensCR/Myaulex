package myau.platform;

public record DisplayMode(int width, int height, int bitsPerPixel, int frequency) {
    public DisplayMode(int width, int height) { this(width,height,0,0); }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getBitsPerPixel() { return bitsPerPixel; }
    public int getFrequency() { return frequency; }
}
