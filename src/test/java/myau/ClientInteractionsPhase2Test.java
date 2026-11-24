package myau;

import static org.junit.Assert.*;

import java.nio.file.Path;
import myau.account.AccountManager;
import myau.account.AuthApi;
import myau.account.MemoryTokenStore;
import myau.config.ClientSettings;
import myau.config.Config;
import myau.config.SettingOverrides;
import myau.module.Module;
import myau.property.Property;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Phase 2: Interactions policy, shared delay controls and per-module overrides. */
public class ClientInteractionsPhase2Test {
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

    @Before public void setup() throws Exception {
        Myau.shutdown();
        directory=files.newFolder("interactions").toPath();
        initialize();
    }
    @After public void cleanup() { Myau.shutdown(); }

    private void initialize() throws Exception {
        Myau.initializeServices(directory,Runnable::run,auth,new MemoryTokenStore(),AccountManager.inline(),url->false);
    }

    private static final class Consumer extends Module {
        Consumer() {
            super("InteractionConsumer", false);
            useClientSettings(ClientSettings.UNLOCK_INTERACTIONS, ClientSettings.INTERACTION_ROTATION,
                    ClientSettings.MULTI_MODULE_ACTIONS, ClientSettings.RAYCAST,
                    ClientSettings.NO_CLICK_DELAY, ClientSettings.NO_USE_DELAY);
        }
    }

    private Consumer consumer() {
        Consumer consumer = new Consumer();
        Myau.modules().register(consumer);
        consumer.start();
        return consumer;
    }

    @Test public void interactionsPageOwnsThePhaseTwoControls() {
        for (Property<?> property : Myau.settings().properties()) {
            String name = property.getName();
            if (name.equals("unlock-interactions") || name.equals("interaction-rotation")
                    || name.equals("interaction-snap-step")
                    || name.equals("item-use-animations") || name.equals("allow-outside-block-faces")
                    || name.equals("optimized-block-hits")
                    || name.equals("send-animations")
                    || name.equals("allow-multi-actions") || name.equals("multi-module-actions")
                    || name.equals("raycast") || name.equals("movement-correction"))
                assertEquals(name, ClientSettings.Page.INTERACTIONS, ClientSettings.page(property));
            if (name.startsWith("no-") && name.endsWith("-delay"))
                assertEquals(name, ClientSettings.Page.MISCELLANEOUS, ClientSettings.page(property));
        }
        assertEquals("", ClientSettings.Page.INTERACTIONS.pending());
        assertEquals("", ClientSettings.Page.ITEM_MODEL.pending());
        var itemModel = java.util.Set.of("item-use-animation", "swing-animation", "swing-speed",
                "swing-speed-third-person", "swing-speed-other-players", "eat-animation", "model-scale",
                "model-rotation-x", "model-rotation-y", "model-rotation-z");
        for (Property<?> property : Myau.settings().properties())
            if (itemModel.contains(property.getName()))
                assertEquals(property.getName(), ClientSettings.Page.ITEM_MODEL, ClientSettings.page(property));
    }

    @Test public void dependentAnimationTogglesKeepSavedChoicesWhileInactive() {
        ClientSettings client = Myau.settings();
        assertTrue("Existing unrestricted behavior is preserved by default", client.allowOutsideBlockFaces.getValue());
        assertEquals("Allow outside of block faces", client.allowOutsideBlockFaces.getDisplayName());
        assertSame(client.itemUseAnimations, client.allowOutsideBlockFaces.getParent());
        assertTrue(client.allowOutsideBlockFaces.isVisible());
        client.itemUseAnimations.setValue(false);
        assertFalse(client.allowOutsideBlockFaces.isVisible());
        assertFalse(ClientSettings.ALLOW_OUTSIDE_BLOCK_FACES.available(client, (SettingOverrides) null));
        assertTrue("The child retains its saved choice", client.allowOutsideBlockFaces.getValue());
        client.sendAnimations.setValue(true);
        client.allowMultiActions.setValue(true);
        assertFalse(ClientSettings.SEND_ANIMATIONS.available(client, (SettingOverrides) null));
        assertFalse(ClientSettings.SEND_ANIMATIONS.effective(client, (Module) null));
        assertFalse(ClientSettings.ALLOW_MULTI_ACTIONS.effective(client, (Module) null));
        client.itemUseAnimations.setValue(true);
        assertTrue(ClientSettings.SEND_ANIMATIONS.effective(client, (Module) null));
        assertTrue(ClientSettings.ALLOW_MULTI_ACTIONS.effective(client, (Module) null));
        client.itemUseAnimations.setValue(false);
        assertTrue("A saved child choice survives its parent", client.sendAnimations.getValue());
        assertTrue(client.allowMultiActions.getValue());
        assertTrue("Multi Module Actions defaults on", client.multiModuleActions.getValue());
        assertFalse("Raycast is off on a fresh install", client.raycast.getValue());
    }

    @Test public void optimizedBlockHitsAreDisabledByItemUseAnimations() {
        ClientSettings client = Myau.settings();
        assertTrue(client.optimizedBlockHits.getValue());
        assertTrue(client.optimizedBlockHits.isVisible());
        assertFalse(client.optimizedBlockHits.isEnabled());
        assertFalse(Myau.optimizedBlockHits());

        client.itemUseAnimations.setValue(false);
        assertTrue(client.optimizedBlockHits.isVisible());
        assertTrue(client.optimizedBlockHits.isEnabled());
        assertTrue(Myau.optimizedBlockHits());

        client.itemUseAnimations.setValue(true);
        assertFalse(Myau.optimizedBlockHits());
        assertTrue("The saved choice is retained while unavailable", client.optimizedBlockHits.getValue());
        client.itemUseAnimations.setValue(false);
        assertTrue(Myau.optimizedBlockHits());
        client.optimizedBlockHits.setValue(false);
        assertFalse(Myau.optimizedBlockHits());
    }

    @Test public void interactionRotationIsATypedOverride() {
        ClientSettings client = Myau.settings();
        assertEquals("ROTATIONLESS", ClientSettings.INTERACTION_ROTATION.effective(client, (Module) null));
        SettingOverrides values = new SettingOverrides();
        values.set(ClientSettings.INTERACTION_ROTATION, "TICK");
        assertEquals("TICK", ClientSettings.INTERACTION_ROTATION.effective(client, values));
        assertThrows(IllegalArgumentException.class, () -> values.setJson(
                ClientSettings.INTERACTION_ROTATION, new com.google.gson.JsonPrimitive("wiggle")));
        client.unlockInteractions.setValue(false);
        assertFalse(ClientSettings.INTERACTION_ROTATION.available(client, values));
        assertEquals("ROTATIONLESS", ClientSettings.INTERACTION_ROTATION.effective(client, values));
        assertEquals("The inactive override keeps its value", "TICK",
                values.value(ClientSettings.INTERACTION_ROTATION));
        client.unlockInteractions.setValue(true);
        assertEquals("TICK", ClientSettings.INTERACTION_ROTATION.effective(client, values));

        assertEquals(Integer.valueOf(45), ClientSettings.INTERACTION_SNAP_STEP.effective(client, (Module) null));
        assertFalse("The step only matters for Snap",
                ClientSettings.INTERACTION_SNAP_STEP.available(client, (SettingOverrides) null));
        SettingOverrides snap = new SettingOverrides();
        snap.set(ClientSettings.INTERACTION_ROTATION, "SNAP");
        assertTrue(ClientSettings.INTERACTION_SNAP_STEP.available(client, snap));
        snap.set(ClientSettings.INTERACTION_SNAP_STEP, 12);
        assertEquals(Integer.valueOf(12), ClientSettings.INTERACTION_SNAP_STEP.effective(client, snap));
        assertThrows(IllegalArgumentException.class,
                () -> snap.set(ClientSettings.INTERACTION_SNAP_STEP, 91));
        assertThrows(IllegalArgumentException.class, () -> snap.setJson(
                ClientSettings.INTERACTION_SNAP_STEP, new com.google.gson.JsonPrimitive(4.5)));
        assertTrue("The slider renders from the property's own range",
                client.interactionSnapStep instanceof myau.property.RecommendedRange);
    }

    @Test public void delayHooksFollowTheExecutingActionAndIgnoreBlockPlacement() {
        ClientSettings client = Myau.settings();
        ItemStack snowball = new ItemStack(Items.snowball);
        ItemStack stone = new ItemStack(Blocks.stone);
        assertEquals(4, Myau.hitCooldown(4));
        assertEquals(4, Myau.useDelay(4, snowball));
        assertEquals(10, Myau.jumpDelay(null, 10));
        client.noClickDelay.setValue(true);
        client.noUseDelay.setValue(true);
        assertEquals(0, Myau.hitCooldown(4));
        assertEquals(0, Myau.useDelay(4, snowball));
        assertEquals("Block placement keeps its own timing", 4, Myau.useDelay(4, stone));

        Consumer consumer = consumer();
        SettingOverrides values = consumer.sharedOverrides();
        values.set(ClientSettings.NO_CLICK_DELAY, false);
        values.set(ClientSettings.NO_USE_DELAY, false);
        consumer.setSharedOverrides(values);
        Myau.combatActions().runInput(consumer, true, () -> true,
                () -> assertEquals("The module override wins over Client", 4, Myau.hitCooldown(4)));
        Myau.combatActions().runInput(consumer, false, () -> true,
                () -> assertEquals(4, Myau.useDelay(4, snowball)));
        assertEquals("Direct input keeps the Client value", 0, Myau.hitCooldown(4));
    }

    @Test public void moduleOverridesRoundTripThroughProfilesWithoutReplacingClientValues() throws Exception {
        Consumer consumer = consumer();
        SettingOverrides values = consumer.sharedOverrides();
        values.set(ClientSettings.RAYCAST, true);
        values.set(ClientSettings.INTERACTION_ROTATION, "SNAP");
        consumer.setSharedOverrides(values);
        assertTrue(Myau.raycast(consumer));
        assertFalse(Myau.raycast(null));
        Config.save("interactions");

        Myau.settings().raycast.setValue(false);
        values.inherit(ClientSettings.RAYCAST);
        consumer.setSharedOverrides(values);
        Config.load("interactions");
        assertTrue(Myau.raycast(consumer));
        assertEquals("SNAP", ClientSettings.INTERACTION_ROTATION.effective(Myau.settings(), consumer));
        assertFalse("Loading a profile does not replace Client values", Myau.settings().raycast.getValue());

        Myau.shutdown();
        initialize();
        assertFalse("Client values reload from client.json independently",
                Myau.settings().raycast.getValue());
    }

    @Test public void auraRegistersTheInteractionPoliciesItConsumes() {
        var aura = Myau.modules().getModule(myau.module.modules.combat.Aura.class);
        var names = aura.sharedSettings().stream().map(myau.config.SharedSetting::name).toList();
        assertTrue(names.contains("unlock-interactions"));
        assertTrue(names.indexOf("unlock-interactions") < names.indexOf("interaction-rotation"));
        assertTrue(names.indexOf("interaction-rotation") < names.indexOf("interaction-snap-step"));
        assertTrue(names.contains("multi-module-actions"));
        assertTrue(names.contains("raycast"));
    }

    @Test public void retiredDelayModulesStayOutOfTheRegistry() {
        assertNull(Myau.modules().getModule("NoHitDelay"));
        assertNull(Myau.modules().getModule("NoJumpDelay"));
    }
}
