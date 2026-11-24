package myau.argentum.api.render.instancing;

import net.minecraft.client.model.*;
import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;

public record ModelPartGeometry(FloatBuffer vertices, int vertexCount) {
    public static ModelPartGeometry create(ModelRenderer part, float scale) {
        int vertexCount = 0;
        for (ModelBox box : part.cubeList) {
            for (TexturedQuad polygon : box.argentum$getFaces()) {
                vertexCount += polygon.vertexPositions.length;
            }
        }
        FloatBuffer vertices = BufferUtils.createFloatBuffer(vertexCount * 12);
        for (ModelBox box : part.cubeList) {
            for (TexturedQuad polygon : box.argentum$getFaces()) {
                putPolygon(vertices, polygon, scale);
            }
        }
        return new ModelPartGeometry(vertices.flip(), vertexCount);
    }

    private static void putPolygon(FloatBuffer output, TexturedQuad polygon, float scale) {
        PositionTextureVertex[] vertices = polygon.vertexPositions;
        float ax = (float)(vertices[0].vector3D.xCoord - vertices[1].vector3D.xCoord);
        float ay = (float)(vertices[0].vector3D.yCoord - vertices[1].vector3D.yCoord);
        float az = (float)(vertices[0].vector3D.zCoord - vertices[1].vector3D.zCoord);
        float bx = (float)(vertices[2].vector3D.xCoord - vertices[1].vector3D.xCoord);
        float by = (float)(vertices[2].vector3D.yCoord - vertices[1].vector3D.yCoord);
        float bz = (float)(vertices[2].vector3D.zCoord - vertices[1].vector3D.zCoord);
        float nx = by * az - bz * ay;
        float ny = bz * ax - bx * az;
        float nz = bx * ay - by * ax;
        float inverseLength = (nx * nx + ny * ny + nz * nz < 1.0E-8F) ? 0.0F : 1.0F / (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (polygon.argentum$isNormalFlipped()) {
            inverseLength = -inverseLength;
        }
        nx *= inverseLength;
        ny *= inverseLength;
        nz *= inverseLength;
        for (PositionTextureVertex vertex : vertices) {
            output.put((float)vertex.vector3D.xCoord * scale).put((float)vertex.vector3D.yCoord * scale)
                    .put((float)vertex.vector3D.zCoord * scale).put(vertex.texturePositionX).put(vertex.texturePositionY)
                    .put(nx).put(ny).put(nz).put(1.0F).put(1.0F).put(1.0F).put(1.0F);
        }
    }
}
