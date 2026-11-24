package myau.argentum.ext;

import java.nio.IntBuffer;

public interface BufferBuilderExtension {
    void argentum$appendTranslated(int[] vertices, float x, float y);

    void argentum$appendVertices(int[] vertices, int length);

    IntBuffer argentum$rawIntBuffer();
}
