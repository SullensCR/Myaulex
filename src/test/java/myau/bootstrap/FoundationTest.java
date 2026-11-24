package myau.bootstrap;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.HashMap;
import net.minecraft.util.Cartesian;
import org.junit.Test;
import static org.junit.Assert.*;

public final class FoundationTest {
    @Test public void offlineDefaultsUseSeparateDevelopmentData() {
        File root = new File("/example/client");
        List<String> args = DevLauncher.arguments(root, new String[0], new HashMap<String, String>());
        assertEquals(new File(root, ".run").getPath(), value(args, "--gameDir"));
        assertEquals(new File(root, ".assets").getPath(), value(args, "--assetsDir"));
        assertEquals("0", value(args, "--accessToken"));
        assertEquals("MyauDev", value(args, "--username"));
    }

    @Test public void explicitArgumentsArePreservedWithoutDuplicateDefaults() {
        String[] input = {"--username=Example", "--gameDir", "/custom"};
        List<String> args = DevLauncher.arguments(new File("/example/client"), input, new HashMap<String, String>());
        assertEquals(Arrays.asList(input), args.subList(0, input.length));
        assertFalse(args.contains("--username"));
        assertEquals(1, Collections.frequency(args, "--gameDir"));
        assertEquals(1, Collections.frequency(args, "--accessToken"));
        assertEquals("/custom", value(args, "--gameDir"));
        assertEquals("0", value(args, "--accessToken"));
    }

    @Test public void serverIsOnlySelectedThroughExplicitEnvironment() {
        HashMap<String, String> env = new HashMap<String, String>();
        env.put("MYAULEX_SERVER", "test.example");
        env.put("MYAULEX_PORT", "25566");
        env.put("MYAULEX_GAME_DIR", "/tmp/myau-isolated-game");
        List<String> args = DevLauncher.arguments(new File("/example/client"), new String[0], env);
        assertEquals("test.example", value(args, "--server"));
        assertEquals("25566", value(args, "--port"));
        assertEquals("/tmp/myau-isolated-game", value(args, "--gameDir"));
        assertFalse(DevLauncher.arguments(new File("/example/client"), new String[0], new HashMap<String, String>()).contains("--server"));
    }

    @Test public void credentialsComeFromSessionFileAndBadInputDoesNotLeakToken() throws Exception {
        File session = File.createTempFile("myau-session", ".json");
        String secret = "secret-access-token-value";
        try {
            java.nio.file.Files.setPosixFilePermissions(session.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            java.nio.file.Files.write(session.toPath(), ("{\"username\":\"Example\",\"uuid\":\"123e4567-e89b-12d3-a456-426614174000\",\"accessToken\":\"" + secret + "\"}").getBytes("UTF-8"));
            HashMap<String, String> env = new HashMap<String, String>();
            env.put("MYAULEX_SESSION_FILE", session.getPath());
            List<String> args = DevLauncher.arguments(new File("/example/client"), new String[0], env);
            assertEquals("Example", value(args, "--username"));
            assertEquals("123e4567-e89b-12d3-a456-426614174000", value(args, "--uuid"));
            assertEquals(secret, value(args, "--accessToken"));
            assertEquals("mojang", value(args, "--userType"));
            java.nio.file.Files.setPosixFilePermissions(session.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
            try {
                DevLauncher.arguments(new File("/example/client"), new String[0], env);
                fail("group-readable credentials must be refused");
            } catch (IllegalArgumentException expected) {
                assertFalse(expected.getMessage().contains(secret));
            }
            java.nio.file.Files.setPosixFilePermissions(session.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            java.nio.file.Files.write(session.toPath(), ("{\"accessToken\":\"" + secret + "\"}").getBytes("UTF-8"));
            try {
                DevLauncher.arguments(new File("/example/client"), new String[0], env);
                fail("missing username and UUID must be rejected");
            } catch (IllegalArgumentException expected) {
                assertFalse(expected.getMessage().contains(secret));
            }
        } finally {
            session.delete();
        }
    }

    @Test public void accessTokensAreNeverAcceptedAsLauncherArguments() {
        try {
            DevLauncher.arguments(new File("/example/client"), new String[]{"--accessToken", "secret"}, new HashMap<String, String>());
            fail("access token on process argv must be rejected");
        } catch (IllegalArgumentException expected) {
            assertFalse(expected.getMessage().contains("secret"));
        }
    }

    @Test public void emptyCartesianProductHasOneTypedEmptyTuple() {
        Iterator<String[]> tuples = Cartesian.cartesianProduct(String.class,
                Collections.<List<String>>emptyList()).iterator();
        assertTrue(tuples.hasNext());
        String[] tuple = tuples.next();
        assertEquals(String[].class, tuple.getClass());
        assertEquals(0, tuple.length);
        assertFalse(tuples.hasNext());
    }

    @Test public void modelPreviewFlagIsHiddenFromNormalLaunch() {
        assertFalse(DevLauncher.wantsPreview(new String[]{"--username", "Example"}));
        assertTrue(DevLauncher.wantsPreview(new String[]{"--model-preview"}));
        assertTrue(DevLauncher.wantsPreview(new String[]{"--model-preview", "--capture", "x.png"}));
        assertArrayEquals(new String[]{"--capture", "x.png", "--item", "stone"},
                DevLauncher.previewTail(new String[]{"--model-preview", "--capture", "x.png", "--item", "stone"}));
        assertArrayEquals(new String[0], DevLauncher.previewTail(new String[]{"--model-preview"}));
        // Normal arguments still go through the existing offline path.
        List<String> normal = DevLauncher.arguments(new File("/example/client"), new String[0], new HashMap<String, String>());
        assertEquals("MyauDev", value(normal, "--username"));
    }

    @Test public void ordinaryCartesianProductPreservesTupleOrder() {
        Iterator<String[]> tuples = Cartesian.cartesianProduct(String.class,
                Arrays.asList(Arrays.asList("a", "b"), Arrays.asList("1", "2"))).iterator();
        assertArrayEquals(new String[]{"a", "1"}, tuples.next());
        assertArrayEquals(new String[]{"a", "2"}, tuples.next());
        assertArrayEquals(new String[]{"b", "1"}, tuples.next());
        assertArrayEquals(new String[]{"b", "2"}, tuples.next());
        assertFalse(tuples.hasNext());
    }

    private static String value(List<String> args, String key) {
        return args.get(args.indexOf(key) + 1);
    }
}
