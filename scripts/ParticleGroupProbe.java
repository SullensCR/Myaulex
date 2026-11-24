package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.particle.ParticleGroupOptions;
import myau.argentum.render.particle.ParticleGroups;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.DefaultResourcePack;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumParticleTypes;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/**
 * Hidden-context qualification of the Extras particle-group filter through the production EffectRenderer and its
 * real particle factories: per-group spawn rejection, no leftover particle, emitter rejection, default-enabled
 * behavior and untouched GL state. Never starts Minecraft.
 */
public final class ParticleGroupProbe {
    static void set(Object object, Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }

    /** Total particles currently queued in every layer; a rejected spawn must not grow it. */
    @SuppressWarnings("unchecked")
    static int particleCount(EffectRenderer effects) throws Exception {
        Field field = EffectRenderer.class.getDeclaredField("fxLayers");
        field.setAccessible(true);
        List<EntityFX>[][] layers = (List<EntityFX>[][]) field.get(effects);
        int total = 0;
        for (List<EntityFX>[] layer : layers) {
            for (List<EntityFX> alphaLayer : layer) {
                total += alphaLayer.size();
            }
        }
        return total;
    }

    @SuppressWarnings("unchecked")
    static int emitterCount(EffectRenderer effects) throws Exception {
        Field field = EffectRenderer.class.getDeclaredField("particleEmitters");
        field.setAccessible(true);
        return ((List<Object>) field.get(effects)).size();
    }

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        try (var gl = new GlfwProbeContext(128, 128)) {
            run();
        }
        System.out.println("Particle group checks passed");
    }

    static void run() throws Exception {
        var sprite = CpuMeshingTest.sprite(255);
        try (var fixture = new CpuMeshingTest.Fixture(Blocks.stone, sprite,
                CpuMeshingTest.model(sprite, false, false, 0, 16), false)) {
            Minecraft mc = (Minecraft) unsafe().allocateInstance(Minecraft.class);
            set(null, Minecraft.class, "theMinecraft", mc);
            mc.gameSettings = new GameSettings();
            var resources = new SimpleReloadableResourceManager(new IMetadataSerializer());
            resources.reloadResourcePack(new DefaultResourcePack(Map.of()));
            var textures = new TextureManager(resources);
            set(mc, Minecraft.class, "renderEngine", textures);
            set(mc, Minecraft.class, "textureMapBlocks", fixture.atlas);
            set(mc, Minecraft.class, "blockRenderDispatcher", fixture.context.dispatcher);

            var world = fixture.world;
            mc.theWorld = world;
            var effects = new EffectRenderer(world, textures);
            var entity = new EntityArmorStand(world);
            entity.setPosition(0, 0, 0);

            var saved = myau.config.Config.particleGroups();
            try {
                String state = TerrainDrawProbe.state();
                int[] ids = {0, 13, 24, 11, 30, 4, 9};
                ParticleGroups.Group[] expected = {
                        ParticleGroups.Group.EXPLOSION, ParticleGroups.Group.SPELL, ParticleGroups.Group.PORTAL,
                        ParticleGroups.Group.SMOKE_AND_FLAME, ParticleGroups.Group.REDSTONE, ParticleGroups.Group.WATER,
                        ParticleGroups.Group.MISCELLANEOUS};

                for (int i = 0; i < ids.length; i++) {
                    int id = ids[i];
                    ParticleGroups.Group group = expected[i];
                    check(ParticleGroups.of(id) == group, "id " + id + " belongs to " + group.key());

                    // Defaults are upstream's enabled values, so every group spawns.
                    set(null, myau.config.Config.class, "particleGroups", ParticleGroupOptions.DEFAULT);
                    int before = particleCount(effects);
                    EntityFX particle = effects.spawnEffectParticle(id, 0.5, 1.0, 0.5, 0.0, 0.0, 0.0);
                    check(particle != null, "group " + group.key() + " spawns when enabled");
                    check(particleCount(effects) == before + 1, "enabled spawn is queued exactly once");
                    check(particle.argentum$isVisible(), "a spawned particle starts visible");

                    // Disabling only that group rejects the spawn before the factory runs.
                    set(null, myau.config.Config.class, "particleGroups", only(group, false));
                    before = particleCount(effects);
                    check(effects.spawnEffectParticle(id, 0.5, 1.0, 0.5, 0.0, 0.0, 0.0) == null,
                            "group " + group.key() + " is rejected when disabled");
                    check(particleCount(effects) == before, "rejected spawn leaves no particle behind");

                    // A sibling group stays enabled, so the filter is per group, not global.
                    ParticleGroups.Group sibling = expected[(i + 1) % ids.length];
                    if (sibling != group) {
                        check(myau.config.Config.particleGroups().enabled(sibling),
                                "disabling " + group.key() + " leaves " + sibling.key() + " enabled");
                    }
                    set(null, myau.config.Config.class, "particleGroups", ParticleGroupOptions.DEFAULT);
                }

                // Emitters are filtered at their own entry point (upstream's addEmitter).
                int emitters = emitterCount(effects);
                effects.emitParticleAtEntity(entity, EnumParticleTypes.CRIT);
                check(emitterCount(effects) == emitters + 1, "enabled emitter is queued");
                set(null, myau.config.Config.class, "particleGroups", only(ParticleGroups.Group.MISCELLANEOUS, false));
                effects.emitParticleAtEntity(entity, EnumParticleTypes.CRIT);
                check(emitterCount(effects) == emitters + 1, "disabled emitter is rejected");
                set(null, myau.config.Config.class, "particleGroups", ParticleGroupOptions.DEFAULT);
                effects.emitParticleAtEntity(entity, EnumParticleTypes.CRIT);
                check(emitterCount(effects) == emitters + 2, "re-enabled emitter is queued again");

                // The filter is a spawn gate only: queued particles still tick and draw through the culling path.
                int before = particleCount(effects);
                effects.spawnEffectParticle(24, 0.5, 1.0, 0.5, 0.0, 0.0, 0.0);
                check(particleCount(effects) == before + 1, "portal spawn queued with the default groups");
                String after = TerrainDrawProbe.state();
                check(state.equals(after), "spawn filter keeps caller GL state");
                check(GL11.glGetError() == 0, "no GL error from the spawn path");
                System.out.println("particle group probe: groups=" + ParticleGroups.Group.values().length
                        + " particles=" + particleCount(effects) + " emitters=" + emitterCount(effects));
            } finally {
                set(null, myau.config.Config.class, "particleGroups", saved);
            }
        }
    }

    /** All groups enabled except {@code disabled}. */
    static ParticleGroupOptions only(ParticleGroups.Group disabled, boolean value) {
        return new ParticleGroupOptions(
                disabled == ParticleGroups.Group.EXPLOSION ? value : true,
                disabled == ParticleGroups.Group.SPELL ? value : true,
                disabled == ParticleGroups.Group.PORTAL ? value : true,
                disabled == ParticleGroups.Group.SMOKE_AND_FLAME ? value : true,
                disabled == ParticleGroups.Group.REDSTONE ? value : true,
                disabled == ParticleGroups.Group.WATER ? value : true,
                disabled == ParticleGroups.Group.MISCELLANEOUS ? value : true);
    }
}
