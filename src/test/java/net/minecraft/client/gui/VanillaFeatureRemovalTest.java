package net.minecraft.client.gui;

import static org.junit.Assert.*;

import com.google.gson.JsonParser;
import com.mojang.authlib.properties.PropertyMap;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.resources.DefaultResourcePack;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.Locale;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.event.ClickEvent;
import net.minecraft.util.Session;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public class VanillaFeatureRemovalTest
{
    private static Minecraft mc;
    private static Object previousMinecraft;
    private static Object previousLocale;
    private static Path gameDirectory;

    @BeforeClass
    public static void createHeadlessClient() throws Exception
    {
        previousMinecraft = field(Minecraft.class, "theMinecraft").get(null);
        previousLocale = field(I18n.class, "i18nLocale").get(null);
        gameDirectory = Files.createTempDirectory("myau-removed-features-");
        var directory = gameDirectory.toFile();
        mc = new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(new Session("RemovalTest",
                        "00000000-0000-0000-0000-000000000001", "0", "legacy"),
                        new PropertyMap(), new PropertyMap(), Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(854, 480, false, false),
                new GameConfiguration.FolderInformation(directory, directory, directory, null),
                new GameConfiguration.GameInformation(false, "test"),
                new GameConfiguration.ServerInformation(null, 0)));
        field(I18n.class, "i18nLocale").set(null, new Locale());
        mc.gameSettings = new GameSettings(mc, directory);
    }

    @AfterClass
    public static void restoreClient() throws Exception
    {
        field(Minecraft.class, "theMinecraft").set(null, previousMinecraft);
        field(I18n.class, "i18nLocale").set(null, previousLocale);
        Files.deleteIfExists(gameDirectory.resolve("options.txt"));
        Files.deleteIfExists(gameDirectory);
    }

    @Test
    public void legacyFeatureOptionsDoNotAffectRemainingSettings() throws Exception
    {
        Path options = gameDirectory.resolve("options.txt");
        Files.writeString(options, "streamKbps:obsolete\nstreamPreferredServer:obsolete\n"
                + "snooperEnabled:true\nrealmsNotifications:true\nkey_key.streamStartStop:64\n"
                + "useVbo:false\ngamma:0.75\nmipmapLevels:2\nkey_key.fullscreen:87\n");
        mc.gameSettings.loadOptions();
        assertFalse(mc.gameSettings.useVbo);
        assertEquals(0.75F, mc.gameSettings.gammaSetting, 0.0F);
        assertEquals(2, mc.gameSettings.mipmapLevels);
        assertEquals(87, mc.gameSettings.keyBindFullscreen.getKeyCode());
        mc.gameSettings.saveOptions();
        String saved = Files.readString(options);
        assertFalse(saved.contains("stream"));
        assertFalse(saved.contains("snooper"));
        assertFalse(saved.contains("realms"));
        assertTrue(saved.contains("useVbo:false"));
        assertTrue(saved.contains("key_key.fullscreen:87"));
        for (GameSettings.Options option : GameSettings.Options.values())
        {
            assertSame(option, GameSettings.Options.getEnumOptions(option.returnEnumOrdinal()));
            assertFalse(option.name().startsWith("STREAM_"));
            assertFalse(option.name().startsWith("SNOOPER_"));
            assertFalse(option.name().startsWith("REALMS_"));
        }
        for (var binding : mc.gameSettings.keyBindings)
            assertFalse(binding.getKeyCategory().equals("key.categories.stream"));
    }

    @Test
    public void optionsMenuKeepsNavigationWithoutRemovedButtonsOrOverlaps()
    {
        GuiOptions screen = new GuiOptions(null, mc.gameSettings);
        screen.mc = mc;
        screen.width = 854;
        screen.height = 480;
        screen.initGui();
        Set<Integer> ids = new HashSet<>();
        Set<String> positions = new HashSet<>();
        for (GuiButton button : screen.buttonList)
        {
            assertTrue(ids.add(button.id));
            assertTrue(positions.add(button.xPosition + ":" + button.yPosition));
        }
        assertEquals(Set.of(GameSettings.Options.FOV.returnEnumOrdinal(),
                110, 106, 101, 100, 102, 103, 105, 200), ids);
    }

    @Test
    public void removedImplementationsAndLibrariesAreAbsent() throws Exception
    {
        for (String name : new String[] {"net.minecraft.client.stream.TwitchStream",
                "net.minecraft.client.stream.NullStream", "tv.twitch.Core",
                "net.minecraft.profiler.PlayerUsageSnooper", "net.minecraft.profiler.IPlayerUsage",
                "net.minecraft.client.gui.GuiSnooper", "net.minecraft.realms.RealmsBridge",
                "net.minecraft.client.gui.GuiScreenRealmsProxy", "com.mojang.realmsclient.RealmsMainScreen"})
        {
            try
            {
                Class.forName(name, false, getClass().getClassLoader());
                fail("Removed class remains available: " + name);
            }
            catch (ClassNotFoundException expected) {}
        }
        assertNull(ClickEvent.Action.getValueByCanonicalName("twitch_user_info"));
        assertSame(ClickEvent.Action.RUN_COMMAND, ClickEvent.Action.getValueByCanonicalName("run_command"));
        assertEquals(Set.of("minecraft", "myau"), new DefaultResourcePack(new HashMap<>()).getResourceDomains());
        assertNull(resource("textures/gui/stream_indicator.png"));
        try (var input = resource("lang/en_US.lang"))
        {
            String translations = new String(input.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(java.util.Locale.ROOT);
            assertFalse(translations.contains("twitch"));
            assertFalse(translations.contains("snooper"));
            assertFalse(translations.contains("realms"));
        }
    }

    @Test
    public void spectatorAndOutlineShadersRetainAllDependencies() throws Exception
    {
        for (String name : new String[] {"notch", "fxaa", "art", "bumpy", "phosphor", "wobble"})
            assertNull(resource("shaders/post/" + name + ".json"));
        for (String name : new String[] {"creeper", "spider", "invert", "entity_outline"})
        {
            try (var input = resource("shaders/post/" + name + ".json"))
            {
                assertNotNull(name, input);
                var post = new JsonParser().parse(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
                for (var pass : post.getAsJsonArray("passes"))
                {
                    String programName = pass.getAsJsonObject().get("name").getAsString();
                    try (var programInput = resource("shaders/program/" + programName + ".json"))
                    {
                        assertNotNull(programName, programInput);
                        var program = new JsonParser().parse(new InputStreamReader(programInput, StandardCharsets.UTF_8)).getAsJsonObject();
                        for (var stage : Map.of("vertex", ".vsh", "fragment", ".fsh").entrySet())
                        {
                            String shader = "shaders/program/" + program.get(stage.getKey()).getAsString() + stage.getValue();
                            try (var shaderInput = resource(shader)) { assertNotNull(shader, shaderInput); }
                        }
                    }
                }
            }
        }
    }

    private static java.io.InputStream resource(String path)
    {
        return VanillaFeatureRemovalTest.class.getResourceAsStream("/assets/minecraft/" + path);
    }

    private static Field field(Class<?> owner, String name) throws Exception
    {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
