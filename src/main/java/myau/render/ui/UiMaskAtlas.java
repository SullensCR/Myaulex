package myau.render.ui;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/** Four bounded alpha pages. Generation checks make eviction safe for cached layouts. */
final class UiMaskAtlas implements AutoCloseable {
    static final int SIZE = 2048, PAGE_LIMIT = 4;
    record Mask(Page page, int generation, int x, int y, int width, int height) {
        boolean valid() { return page.generation == generation; }
    }
    static final class Page {
        int texture, generation, x = 1, y = 1, rowHeight;
    }
    private final Page[] pages = new Page[PAGE_LIMIT];
    private final LinkedHashMap<Object,Mask> entries = new LinkedHashMap<>(256, .75f, true);
    private int current, uploads;
    private ByteBuffer upload = BufferUtils.createByteBuffer(4096);

    Mask get(Object key) {
        Mask mask = entries.get(key);
        if (mask != null && !mask.valid()) { entries.remove(key); return null; }
        return mask;
    }
    Mask put(Object key, BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        if (width > SIZE - 2 || height > SIZE - 2) throw new IllegalArgumentException("UI mask exceeds atlas page");
        Page page = page(current);
        if (page.x + width + 1 > SIZE) { page.x = 1; page.y += page.rowHeight + 1; page.rowHeight = 0; }
        if (page.y + height + 1 > SIZE) {
            current = (current + 1) % PAGE_LIMIT;
            page = page(current); page.generation++; page.x = 1; page.y = 1; page.rowHeight = 0;
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,page.texture);
            ByteBuffer empty = BufferUtils.createByteBuffer(SIZE * SIZE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_ALPHA8,SIZE,SIZE,0,GL11.GL_ALPHA,GL11.GL_UNSIGNED_BYTE,empty);
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, page.texture);
        int bytes = Math.multiplyExact(width, height);
        if (upload.capacity() < bytes) upload = BufferUtils.createByteBuffer(bytes);
        upload.clear();
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) upload.put((byte)(image.getRGB(x,y) >>> 24));
        upload.flip();
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, page.x, page.y, width, height, GL11.GL_ALPHA, GL11.GL_UNSIGNED_BYTE, upload);
        Mask mask = new Mask(page, page.generation, page.x, page.y, width, height);
        page.x += width + 1; page.rowHeight = Math.max(page.rowHeight, height);
        entries.put(key, mask); uploads++;
        while (entries.size() > 512) entries.remove(entries.keySet().iterator().next());
        return mask;
    }
    private Page page(int index) {
        if (pages[index] == null) {
            Page page = new Page(); page.texture = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, page.texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            ByteBuffer empty = BufferUtils.createByteBuffer(SIZE * SIZE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_ALPHA8,SIZE,SIZE,0,GL11.GL_ALPHA,GL11.GL_UNSIGNED_BYTE,empty);
            pages[index] = page;
        }
        return pages[index];
    }
    int uploads() { return uploads; }
    int pageCount() { int count=0; for (Page page:pages) if(page!=null) count++; return count; }
    @Override public void close() {
        for(int i=0;i<pages.length;i++) if(pages[i]!=null) { GL11.glDeleteTextures(pages[i].texture); pages[i]=null; }
        entries.clear(); current=0; upload=BufferUtils.createByteBuffer(4096);
    }
}
