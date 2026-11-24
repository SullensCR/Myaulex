package myau.argentum.render.particle;

import com.google.gson.JsonObject;

/**
 * Extras particle-group preference; Config owns client.json recovery, merging and atomic writes.
 * Missing groups keep upstream's enabled default, and unknown keys survive the rewrite.
 */
public record ParticleGroupOptions(boolean explosion, boolean spell, boolean portal, boolean smokeAndFlame,
                                   boolean redstone, boolean water, boolean miscellaneous) {
    public static final ParticleGroupOptions DEFAULT =
            new ParticleGroupOptions(true, true, true, true, true, true, true);

    private static final String SECTION = "particle-groups";

    public boolean enabled(ParticleGroups.Group group) {
        return switch (group) {
            case EXPLOSION -> this.explosion;
            case SPELL -> this.spell;
            case PORTAL -> this.portal;
            case SMOKE_AND_FLAME -> this.smokeAndFlame;
            case REDSTONE -> this.redstone;
            case WATER -> this.water;
            case MISCELLANEOUS -> this.miscellaneous;
        };
    }

    public static ParticleGroupOptions read(JsonObject client) {
        if (!client.has(SECTION)) {
            return DEFAULT;
        }
        if (!client.get(SECTION).isJsonObject()) {
            throw new IllegalArgumentException("Invalid particle group object");
        }
        JsonObject section = client.getAsJsonObject(SECTION);
        return new ParticleGroupOptions(
                booleanField(section, ParticleGroups.Group.EXPLOSION),
                booleanField(section, ParticleGroups.Group.SPELL),
                booleanField(section, ParticleGroups.Group.PORTAL),
                booleanField(section, ParticleGroups.Group.SMOKE_AND_FLAME),
                booleanField(section, ParticleGroups.Group.REDSTONE),
                booleanField(section, ParticleGroups.Group.WATER),
                booleanField(section, ParticleGroups.Group.MISCELLANEOUS));
    }

    private static boolean booleanField(JsonObject section, ParticleGroups.Group group) {
        String key = group.key();
        if (!section.has(key)) {
            return true;
        }
        if (!section.get(key).isJsonPrimitive() || !section.getAsJsonPrimitive(key).isBoolean()) {
            throw new IllegalArgumentException(key);
        }
        return section.get(key).getAsBoolean();
    }

    public void write(JsonObject client) {
        JsonObject section = client.has(SECTION) && client.get(SECTION).isJsonObject()
                ? client.getAsJsonObject(SECTION) : new JsonObject();
        for (ParticleGroups.Group group : ParticleGroups.Group.values()) {
            section.addProperty(group.key(), enabled(group));
        }
        client.add(SECTION, section);
    }
}
