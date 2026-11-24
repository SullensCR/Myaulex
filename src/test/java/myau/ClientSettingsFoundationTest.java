package myau;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import myau.account.AuthApi;
import myau.account.AccountManager;
import myau.account.MemoryTokenStore;
import myau.config.ClientSettings;
import myau.config.Config;
import myau.module.Module;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClientSettingsFoundationTest {
    @org.junit.Rule public final org.junit.rules.TemporaryFolder files=new org.junit.rules.TemporaryFolder();
    private Path directory;
    private final AuthApi auth=new AuthApi() {
        public DeviceStart startDevice(String label) {throw new AssertionError("Unexpected login");}
        public PollResult poll(String token) {throw new AssertionError("Unexpected polling");}
        public AuthSession refresh(String token) {throw new AssertionError("Unexpected refresh");}
        public void health() {}
        public void verify(String token) {throw new AssertionError("Unexpected verification");}
        public void logout(String token) {}
    };

    @org.junit.BeforeClass public static void minecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    private void initialize() throws Exception {
        Myau.initializeServices(directory,Runnable::run,auth,new MemoryTokenStore(),AccountManager.inline(),url->false);
    }
    @Before public void setup() throws Exception {
        Myau.shutdown();directory=files.newFolder("client-settings").toPath();initialize();
    }
    @After public void cleanup() { Myau.shutdown(); }
    private Module module() {return Myau.modules().getModule("Sprint");}
    private void override(boolean enabled) {
        var values=module().sharedOverrides();values.set(ClientSettings.ALLOW_MODULES_ON_OVERLAYS,enabled);module().setSharedOverrides(values);
    }

    @Test public void profilesRoundTripOverridesWithoutReplacingClientOrBinds() throws Exception {
        module().setKey(42);override(false);Config.save("override-off");
        Myau.settings().allowModulesOnOverlays.setValue(true);override(true);Config.savePersistent();
        Config.load("override-off");
        assertFalse(ClientSettings.ALLOW_MODULES_ON_OVERLAYS.effective(Myau.settings(),module()));
        assertTrue(Myau.settings().allowModulesOnOverlays.getValue());assertEquals(42,module().getKey());
        Config.savePersistent();Myau.shutdown();initialize();
        assertFalse(ClientSettings.ALLOW_MODULES_ON_OVERLAYS.effective(Myau.settings(),module()));
        assertTrue(Myau.settings().allowModulesOnOverlays.getValue());assertEquals(42,module().getKey());
        var values=module().sharedOverrides();values.inherit(ClientSettings.ALLOW_MODULES_ON_OVERLAYS);module().setSharedOverrides(values);
        Config.save("inherited");override(false);Config.load("inherited");
        assertFalse(module().sharedOverrides().has(ClientSettings.ALLOW_MODULES_ON_OVERLAYS));
        assertTrue(ClientSettings.ALLOW_MODULES_ON_OVERLAYS.effective(Myau.settings(),module()));
        Myau.settings().allowModulesOnOverlays.setValue(false);
        assertFalse(ClientSettings.ALLOW_MODULES_ON_OVERLAYS.effective(Myau.settings(),module()));
    }

    @Test public void zeroAndEmptyOverridesAndInactiveChildrenRoundTripThroughProfiles() throws Exception {
        var parent=myau.config.SharedSetting.bool("parent","Parent",c->c.targetPlayers.getValue(),List.of());
        var number=new myau.config.SharedSetting<>("number","Number",c->7,json->{
            if(!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException();
            return json.getAsBigDecimal().intValueExact();
        },com.google.gson.JsonPrimitive::new,0,List.of(parent));
        var selection=new myau.config.SharedSetting<List<String>>("selection","Selection",c->List.of("zombie"),json->{
            if(!json.isJsonArray()) throw new IllegalArgumentException();
            var values=new java.util.ArrayList<String>();
            for(var value:json.getAsJsonArray()) {
                if(!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
                values.add(value.getAsString());
            }
            return List.copyOf(values);
        },values->{var json=new com.google.gson.JsonArray();values.forEach(json::add);return json;},List.of(),List.of(parent));
        class Consumer extends Module {
            Consumer() {super("TypedConsumer",false);useClientSettings(parent,number,selection);}
        }
        var consumer=new Consumer();Myau.modules().register(consumer);consumer.start();
        var values=consumer.sharedOverrides();values.set(number,0);values.set(selection,List.of());
        values.set(parent,false);consumer.setSharedOverrides(values);Config.save("typed");
        consumer.setSharedOverrides(new myau.config.SettingOverrides());Config.load("typed");
        assertFalse(number.available(Myau.settings(),consumer.sharedOverrides()));
        assertEquals(Integer.valueOf(0),consumer.sharedOverrides().value(number));
        assertTrue(consumer.sharedOverrides().value(selection).isEmpty());
        values=consumer.sharedOverrides();values.set(parent,true);consumer.setSharedOverrides(values);
        assertEquals(Integer.valueOf(0),number.effective(Myau.settings(),consumer));
        assertTrue(selection.effective(Myau.settings(),consumer).isEmpty());
        values.set(number,9);values.set(selection,List.of("skeleton"));consumer.setSharedOverrides(values);
        Config.savePersistent();
        consumer.setSharedOverrides(new myau.config.SettingOverrides());Config.initialize(directory);
        assertEquals(Integer.valueOf(9),number.effective(Myau.settings(),consumer));
        assertEquals(List.of("skeleton"),selection.effective(Myau.settings(),consumer));
        var saved=Config.readObject(directory.resolve("typed.json")).getAsJsonObject("modules")
                .getAsJsonObject("TypedConsumer").getAsJsonObject("shared-overrides");
        assertTrue(saved.has("number"));assertEquals(0,saved.get("number").getAsInt());
        assertTrue(saved.getAsJsonArray("selection").isEmpty());
    }

    @Test public void clientEffectsSliderUsesAndPersistsTheExistingClientVolume() throws Exception {
        var mc=net.minecraft.client.Minecraft.getMinecraft();
        assertNotNull(mc);
        class Sounds extends net.minecraft.client.gui.GuiScreenOptionsSounds {
            Sounds(net.minecraft.client.settings.GameSettings settings) {super(null,settings);}
            List<net.minecraft.client.gui.GuiButton> controls() {return buttonList;}
            void key(int code) throws IOException {keyTyped('\0',code);}
        }
        var locale=net.minecraft.client.resources.I18n.class.getDeclaredField("i18nLocale");locale.setAccessible(true);
        var previous=locale.get(null);locale.set(null,new net.minecraft.client.resources.Locale());
        try {
            var screen=new Sounds(mc.gameSettings);screen.width=640;screen.height=480;screen.initGui();
            var slider=(net.minecraft.client.gui.GuiSlider)screen.controls().stream().filter(button->button.id==201).findFirst().orElseThrow();
            assertEquals(20,slider.func_175220_c(),0);assertTrue(slider.displayString.startsWith("Client Effects:"));
            assertTrue(slider.mousePressed(mc,slider.xPosition+slider.getButtonWidth()/2,slider.yPosition+5));
            assertEquals(Integer.valueOf(50),Myau.settings().uiSoundVolume.getValue());slider.mouseReleased(0,0);
            for(int i=0;i<screen.controls().indexOf(slider)+1;i++) screen.key(myau.platform.Keyboard.KEY_TAB);
            screen.key(myau.platform.Keyboard.KEY_HOME);assertEquals(Integer.valueOf(0),Myau.settings().uiSoundVolume.getValue());
            screen.key(myau.platform.Keyboard.KEY_END);assertEquals(Integer.valueOf(100),Myau.settings().uiSoundVolume.getValue());
            screen.key(myau.platform.Keyboard.KEY_LEFT);assertEquals(Integer.valueOf(99),Myau.settings().uiSoundVolume.getValue());
            slider.func_175218_a(73,true);Config.savePersistent();
            Myau.shutdown();initialize();
            assertEquals(Integer.valueOf(73),Myau.settings().uiSoundVolume.getValue());
        } finally {locale.set(null,previous);}
    }

    @Test public void unknownProfileAndModuleFieldsSurviveEdits() throws Exception {
        Path file=directory.resolve("future.json");
        Files.writeString(file,"{\"future-root\":1,\"modules\":{\"Sprint\":{\"future-module\":2,\"shared-overrides\":{\"allow-modules-on-overlays\":false,\"future-policy\":[3]}}}}");
        Config.load("future");override(true);Config.save("future");
        JsonObject root=Config.readObject(file),saved=root.getAsJsonObject("modules").getAsJsonObject("Sprint");
        assertEquals(1,root.get("future-root").getAsInt());assertEquals(2,saved.get("future-module").getAsInt());
        assertEquals(3,saved.getAsJsonObject("shared-overrides").getAsJsonArray("future-policy").get(0).getAsInt());
        assertTrue(saved.getAsJsonObject("shared-overrides").get("allow-modules-on-overlays").getAsBoolean());
    }

    @Test public void missingOverrideSectionsClearThePreviousProfile() throws Exception {
        override(true);
        Files.writeString(directory.resolve("old.json"),"{\"modules\":{\"Sprint\":{\"enabled\":false}}}");
        Config.load("old");assertFalse(module().sharedOverrides().has(ClientSettings.ALLOW_MODULES_ON_OVERLAYS));
    }

    @Test public void malformedProfilesDoNotPartiallyApplyAndCannotBeOverwritten() throws Exception {
        module().setLocked(true);override(true);
        for(String invalid:List.of("null","[]","false","{\"allow-modules-on-overlays\":\"false\"}")) {
            Path file=directory.resolve("invalid.json");
            String original="{\"modules\":{\"Sprint\":{\"locked\":false,\"shared-overrides\":"+invalid+"}}}";
            Files.writeString(file,original);
            assertThrows(IOException.class,()->Config.load("invalid"));
            assertTrue(module().isLocked());assertTrue(ClientSettings.ALLOW_MODULES_ON_OVERLAYS.effective(Myau.settings(),module()));
            assertThrows(IOException.class,()->Config.save("invalid"));
            assertEquals(original,Files.readString(file));
        }
    }

    @Test public void malformedLatestDoesNotBlockIndependentClientAndBindFiles() throws Exception {
        Myau.shutdown();
        String original="{\"modules\":{\"Sprint\":{\"shared-overrides\":{\"allow-modules-on-overlays\":17}}}}";
        Files.writeString(directory.resolve("latest.json"),original);
        Files.writeString(directory.resolve("client.json"),"{\"client\":{\"allow-modules-on-overlays\":true}}");
        Files.writeString(directory.resolve("keybinds.json"),"{\"keybinds\":{\"Sprint\":42}}");
        initialize();assertTrue(Myau.settings().allowModulesOnOverlays.getValue());assertEquals(42,module().getKey());
        override(false);Config.savePersistent();
        assertEquals(original,Files.readString(directory.resolve("latest.json")));
    }
}
