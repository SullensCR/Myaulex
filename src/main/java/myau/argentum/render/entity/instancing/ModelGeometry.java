package myau.argentum.render.entity.instancing;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import myau.argentum.api.render.instancing.BoxTemplate;
import myau.argentum.api.render.instancing.InstanceDataBuffer;
import myau.argentum.api.render.instancing.InstancedGeometryBuffer;
import myau.argentum.api.render.instancing.ModelPartGeometry;

import net.minecraft.client.model.ModelRenderer;
import org.embeddedt.embeddium.impl.gl.device.CommandList;
import org.joml.Matrix4f;
import org.joml.Vector4fc;

/** Parts and scale must remain unchanged until this owner is retired. */
public final class ModelGeometry {
    private final ObjectArrayList<PartGeometry> parts = new ObjectArrayList<>();
    private int partIndex;

    public void begin() {
        this.partIndex = 0;
    }

    public InstanceGeometry getGeometry(ModelRenderer part, float scale) {
        if (this.partIndex < this.parts.size()) {
            PartGeometry geometry = this.parts.get(this.partIndex++);
            if (geometry.part() == part) {
                return geometry;
            }
        } else {
            this.partIndex++;
        }
        for (PartGeometry geometry : this.parts) {
            if (geometry.part() == part) {
                return geometry;
            }
        }
        PartGeometry geometry = new PartGeometry(part, scale);
        this.parts.add(geometry);
        return geometry;
    }

    void delete(CommandList commandList) {
        this.parts.forEach(geometry -> geometry.delete(commandList));
        this.parts.clear();
    }
}

final class PartGeometry extends InstanceGeometry {
    private final ModelRenderer part;
    private final InstancedGeometryBuffer buffers;
    private final int vertexCount;

    PartGeometry(ModelRenderer part, float scale) {
        this.part = part;
        ModelPartGeometry geometry = ModelPartGeometry.create(part, scale);
        this.vertexCount = geometry.vertexCount();
        this.buffers = new InstancedGeometryBuffer(geometry.vertices(), InstancedVertexFormats.ENTITY_VERTEX, InstancedVertexFormats.ENTITY_INSTANCE);
    }

    ModelRenderer part() {
        return this.part;
    }

    @Override
    public void render(CommandList commandList, Instances instances) {
        this.buffers.draw(commandList, instances.upload(), this.vertexCount, instances.count());
    }

    @Override
    InstancedGeometryBuffer buffers() {
        return this.buffers;
    }

    @Override
    public void delete(CommandList commandList) {
        this.buffers.delete(commandList);
    }

}

