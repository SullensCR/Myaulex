package myau.argentum.render.entity.instancing;

import myau.argentum.api.render.instancing.InstancedGeometryBuffer;
import org.embeddedt.embeddium.impl.gl.device.CommandList;

public abstract class InstanceGeometry {
    private InstanceBatcher.TextureBatch batch;
    private Instances instances;

    Instances instances(InstanceBatcher.TextureBatch batch) {
        if (this.batch != batch) {
            this.batch = batch;
            this.instances = batch.instances(this);
        }
        return this.instances;
    }

    abstract void render(CommandList commandList, Instances instances);
    abstract InstancedGeometryBuffer buffers();
    boolean usesBoxInstancing() { return false; }
    public abstract void delete(CommandList commandList);
}
