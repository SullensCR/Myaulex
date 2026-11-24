package myau.argentum.render.particle;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import myau.argentum.render.particle.ParticleGroups.Group;
import org.junit.Test;

import static org.junit.Assert.*;

public class ParticleGroupTest {
    @Test public void upstreamIdSwitchIsPreserved() {
        for (int id : new int[]{0, 1, 2, 3}) {
            assertEquals(Group.EXPLOSION, ParticleGroups.of(id));
        }
        for (int id : new int[]{13, 14, 15, 16, 17, 20, 21, 22, 23, 34}) {
            assertEquals(Group.SPELL, ParticleGroups.of(id));
        }
        for (int id : new int[]{24, 25}) {
            assertEquals(Group.PORTAL, ParticleGroups.of(id));
        }
        for (int id : new int[]{11, 12, 19, 26, 27, 29}) {
            assertEquals(Group.SMOKE_AND_FLAME, ParticleGroups.of(id));
        }
        assertEquals(Group.REDSTONE, ParticleGroups.of(30));
        for (int id : new int[]{4, 5, 6, 7, 8, 18, 39}) {
            assertEquals(Group.WATER, ParticleGroups.of(id));
        }
        for (int id : new int[]{9, 10, 28, 31, 32, 33, 35, 36, 37, 38, 40, 41, 42, 100, -1}) {
            assertEquals("unnamed id " + id, Group.MISCELLANEOUS, ParticleGroups.of(id));
        }
    }

    @Test public void everyGroupHasADistinctSectionKey() {
        assertEquals(7, Group.values().length);
        assertEquals(7, java.util.Arrays.stream(Group.values()).map(Group::key).distinct().count());
        assertEquals("smoke-and-flame", Group.SMOKE_AND_FLAME.key());
    }

    @Test public void absentSectionUsesUpstreamEnabledDefaults() {
        assertTrue(ParticleGroupOptions.read(new JsonObject()).explosion());
        assertTrue(ParticleGroupOptions.DEFAULT.portal());
        for (Group group : Group.values()) {
            assertTrue(group.key(), ParticleGroupOptions.DEFAULT.enabled(group));
        }
    }

    @Test public void roundTripPreservesUnknownFields() {
        JsonObject client = new JsonObject();
        JsonObject section = new JsonObject();
        section.addProperty("future-group", 7);
        client.add("particle-groups", section);

        ParticleGroupOptions.DEFAULT.write(client);

        assertEquals(7, client.getAsJsonObject("particle-groups").get("future-group").getAsInt());
        for (Group group : Group.values()) {
            assertTrue(client.getAsJsonObject("particle-groups").get(group.key()).getAsBoolean());
        }
        assertEquals(ParticleGroupOptions.DEFAULT, ParticleGroupOptions.read(client));
    }

    @Test public void partialSectionKeepsEnabledDefaultsForMissingGroups() {
        JsonObject client = new JsonObject();
        JsonObject section = new JsonObject();
        section.addProperty("portal", false);
        section.addProperty("redstone", false);
        client.add("particle-groups", section);

        ParticleGroupOptions options = ParticleGroupOptions.read(client);

        assertFalse(options.portal());
        assertFalse(options.redstone());
        assertTrue(options.explosion());
        assertTrue(options.spell());
        assertTrue(options.smokeAndFlame());
        assertTrue(options.water());
        assertTrue(options.miscellaneous());
    }

    @Test public void invalidTypesAreRejected() {
        JsonObject client = new JsonObject();
        client.add("particle-groups", new JsonPrimitive("off"));
        assertThrows(IllegalArgumentException.class, () -> ParticleGroupOptions.read(client));

        JsonObject section = new JsonObject();
        section.addProperty("water", 0);
        client.add("particle-groups", section);
        assertThrows(IllegalArgumentException.class, () -> ParticleGroupOptions.read(client));

        section.addProperty("water", false);
        assertFalse(ParticleGroupOptions.read(client).water());
    }

    @Test public void enabledMapsEachGroupToItsOwnField() {
        ParticleGroupOptions onlyWater = new ParticleGroupOptions(false, false, false, false, false, true, false);
        assertEquals(Group.WATER, onlyEnabledGroup(onlyWater));

        ParticleGroupOptions onlyMisc = new ParticleGroupOptions(false, false, false, false, false, false, true);
        assertEquals(Group.MISCELLANEOUS, onlyEnabledGroup(onlyMisc));

        ParticleGroupOptions all = ParticleGroupOptions.DEFAULT;
        for (Group group : Group.values()) {
            assertTrue(group.key(), all.enabled(group));
        }
    }

    private static Group onlyEnabledGroup(ParticleGroupOptions options) {
        Group enabled = null;
        int count = 0;
        for (Group group : Group.values()) {
            if (options.enabled(group)) {
                enabled = group;
                count++;
            }
        }
        assertEquals(1, count);
        return enabled;
    }
}
