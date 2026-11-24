package myau.render.character;

import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

public class CharacterSystemFailureTest {
    @Test public void failedAssetLoadFallsBackUntilExplicitShutdown() throws Exception {
        String original=System.getProperty("myau.projectDir");
        var missing=Files.createTempDirectory("myau-character-missing-");
        try {
            CharacterSystem.configureStartup(true);
            CharacterSystem.shutdown();System.setProperty("myau.projectDir",missing.toString());
            assertNull(CharacterSystem.model());
            String failure=CharacterSystem.status();assertTrue(failure.startsWith("unavailable:"));
            restore(original);
            assertNull("failure must not retry GPU creation every render",CharacterSystem.model());
            assertEquals(failure,CharacterSystem.status());
            CharacterSystem.shutdown();
            assertTrue("explicit shutdown permits a new CPU load",CharacterSystem.clipIds().contains("walk"));
        } finally {
            restore(original);CharacterSystem.shutdown();CharacterSystem.configureStartup(false);Files.deleteIfExists(missing);
        }
    }
    private static void restore(String original) {
        if(original==null)System.clearProperty("myau.projectDir");else System.setProperty("myau.projectDir",original);
    }
}
