package myau.argentum.render.particle;

/**
 * Extras particle groups: a particle is never created when its group is disabled. Upstream filters
 * ParticleManager's spawn and emitter entry points, so this is a spawn-time preference, not a render gate;
 * {@link ParticleCulling} still owns per-frame visibility.
 */
public final class ParticleGroups {
    /** One upstream Extras toggle each; the key is the client.json field name. */
    public enum Group {
        EXPLOSION("explosion"),
        SPELL("spell"),
        PORTAL("portal"),
        SMOKE_AND_FLAME("smoke-and-flame"),
        REDSTONE("redstone"),
        WATER("water"),
        MISCELLANEOUS("miscellaneous");

        private final String key;

        Group(String key) {
            this.key = key;
        }

        public String key() {
            return this.key;
        }
    }

    private ParticleGroups() {
    }

    /** Upstream's id switch, unchanged; every id it does not name is miscellaneous. */
    public static Group of(int particleId) {
        return switch (particleId) {
            case 0, 1, 2, 3 -> Group.EXPLOSION;
            case 13, 14, 15, 16, 17, 20, 21, 22, 23, 34 -> Group.SPELL;
            case 24, 25 -> Group.PORTAL;
            case 11, 12, 19, 26, 27, 29 -> Group.SMOKE_AND_FLAME;
            case 30 -> Group.REDSTONE;
            case 4, 5, 6, 7, 8, 18, 39 -> Group.WATER;
            default -> Group.MISCELLANEOUS;
        };
    }

    /** Spawn gate read by EffectRenderer; a disabled group leaves no particle to tick or draw. */
    public static boolean isEnabled(int particleId) {
        return myau.config.Config.particleGroups().enabled(of(particleId));
    }
}
