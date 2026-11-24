package myau.argentum.render.entity.instancing;

import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.EntityLivingBase;

import java.util.Arrays;

@SuppressWarnings("unchecked")
final class DeferredNameTags {
    private RendererLivingEntity<EntityLivingBase>[] renderers = new RendererLivingEntity[64];
    private EntityLivingBase[] entities = new EntityLivingBase[64];
    private double[] positions = new double[64 * 3];
    private int[] lights = new int[64];
    private int count;

    void clear() {
        Arrays.fill(this.renderers, 0, this.count, null);
        Arrays.fill(this.entities, 0, this.count, null);
        this.count = 0;
    }

    void add(RendererLivingEntity<?> renderer, EntityLivingBase entity, double x, double y, double z, int light) {
        if (this.count == this.entities.length) {
            this.renderers = Arrays.copyOf(this.renderers, this.count * 2);
            this.entities = Arrays.copyOf(this.entities, this.count * 2);
            this.positions = Arrays.copyOf(this.positions, this.count * 6);
            this.lights = Arrays.copyOf(this.lights, this.count * 2);
        }
        this.lights[this.count] = light;
        this.renderers[this.count] = (RendererLivingEntity<EntityLivingBase>) renderer;
        this.entities[this.count] = entity;
        int offset = this.count * 3;
        this.positions[offset] = x;
        this.positions[offset + 1] = y;
        this.positions[offset + 2] = z;
        this.count++;
    }

    void render() {
        try {
            for (int i = 0; i < this.count; i++) {
                int offset = i * 3;
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, this.lights[i] & 0xFFFF, this.lights[i] >>> 16);
                this.renderers[i].renderName(this.entities[i],
                        this.positions[offset], this.positions[offset + 1], this.positions[offset + 2]
                );
            }
        } finally {
            this.clear();
        }
    }
}
