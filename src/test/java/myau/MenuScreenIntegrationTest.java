package myau;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import myau.account.AccountManager;
import myau.account.MemoryTokenStore;
import myau.account.TestAccountServices;
import myau.config.Config;
import myau.render.menu.MenuScreen;
import myau.render.menu.MenuState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.Session;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

/** Exercises the real menu click adapter without constructing a window, world or network connection. */
public class MenuScreenIntegrationTest {
    public static final class Boundary extends Minecraft {
        boolean quit;
        private Boundary() { super(null); }
        @Override public void displayGuiScreen(GuiScreen screen) { currentScreen = screen; }
        @Override public void shutdown() { quit = true; }
    }
    @After public void cleanup() { Myau.shutdown(); }

    @Test public void loginRoutesAndLogoutPersistWithoutChangingTheMinecraftSession() throws Exception {
        Path directory = Files.createTempDirectory("myau-menu-actions-");
        Myau.initializeServices(directory,Runnable::run,new TestAccountServices.FakeApi(),
                new MemoryTokenStore(), AccountManager.inline(), url -> true);
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); unsafe.setAccessible(true);
        Boundary mc = (Boundary)((sun.misc.Unsafe)unsafe.get(null)).allocateInstance(Boundary.class);
        mc.displayWidth = 352; mc.displayHeight = 480; mc.gameSettings = new GameSettings();
        Session original = new Session("MinecraftPlayer","00000000-0000-0000-0000-000000000001","0","legacy");
        Field session = Minecraft.class.getDeclaredField("session"); session.setAccessible(true); session.set(mc,original);
        MenuScreen screen = new MenuScreen();
        Field client = GuiScreen.class.getDeclaredField("mc"); client.setAccessible(true); client.set(screen,mc);
        screen.width = 352; screen.height = 480;
        click(screen,186,305);
        assertTrue(Myau.account().isSignedIn());
        screen.updateScreen();
        assertTrue(Myau.settings().welcomeCompleted());
        assertSame(original,mc.getSession());
        assertTrue(Config.readObject(directory.resolve("client.json")).getAsJsonObject("client")
                .get("welcome-completed").getAsBoolean());
        settleAccount(screen);
        click(screen,186,286);
        assertNull("navigation waits for the 120ms exit", mc.currentScreen);
        finishNavigation(screen);
        assertTrue(mc.currentScreen instanceof myau.render.serverlist.ServerListScreen);
        Field parent = myau.render.serverlist.ServerListScreen.class.getDeclaredField("parent"); parent.setAccessible(true);
        assertSame(screen,parent.get(mc.currentScreen));
        click(screen,186,315);
        finishNavigation(screen);
        assertTrue(mc.currentScreen instanceof GuiOptions);
        click(screen,333,18);
        finishNavigation(screen);
        assertTrue(mc.quit);
        click(screen,176,416);
        assertFalse(Myau.settings().welcomeCompleted());
        assertFalse(Config.readObject(directory.resolve("client.json")).getAsJsonObject("client")
                .get("welcome-completed").getAsBoolean());
        assertSame(original,mc.getSession());
    }
    @Test public void guestAccountLabelReturnsToLoginWithoutChangingMinecraftIdentity() throws Exception {
        Myau.initializeServices(Files.createTempDirectory("myau-guest-label-"), Runnable::run,
                new TestAccountServices.FakeApi(), new MemoryTokenStore(), AccountManager.inline(), url -> true);
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); unsafe.setAccessible(true);
        Boundary mc = (Boundary)((sun.misc.Unsafe)unsafe.get(null)).allocateInstance(Boundary.class);
        mc.displayWidth = 352; mc.displayHeight = 480; mc.gameSettings = new GameSettings();
        Session original = new Session("MinecraftPlayer","00000000-0000-0000-0000-000000000001","0","legacy");
        Field session = Minecraft.class.getDeclaredField("session"); session.setAccessible(true); session.set(mc,original);
        Myau.account().useGuest();
        MenuScreen screen = new MenuScreen();
        Field client = GuiScreen.class.getDeclaredField("mc"); client.setAccessible(true); client.set(screen,mc);
        screen.width = 352; screen.height = 480;
        click(screen,176,416);
        assertTrue(Myau.account().isSignedOut()); assertFalse(Myau.settings().welcomeCompleted());
        assertTrue(Myau.settings().guestMode());
        assertSame(original,mc.getSession());
    }

    private static void click(MenuScreen screen,int x,int y) throws Exception {
        Field sf=MenuScreen.class.getDeclaredField("state");sf.setAccessible(true);
        MenuState state=(MenuState)sf.get(screen);
        Field layout=MenuScreen.class.getDeclaredField("presented");layout.setAccessible(true);layout.set(screen,state.layout(352,480));
        Field at=MenuScreen.class.getDeclaredField("presentedAt");at.setAccessible(true);at.setLong(screen,System.nanoTime());
        Method method=MenuScreen.class.getDeclaredMethod("mouseClicked",int.class,int.class,int.class);
        method.setAccessible(true);method.invoke(screen,x,y,0);
    }
    private static void settleAccount(MenuScreen screen) throws Exception {
        Field f=MenuScreen.class.getDeclaredField("state");f.setAccessible(true);MenuState s=(MenuState)f.get(screen);
        long now=System.nanoTime();s.update(now+100_000_000L);s.update(now+210_000_000L);
    }
    private static void finishNavigation(MenuScreen screen) throws Exception {
        Field stateField=MenuScreen.class.getDeclaredField("state");stateField.setAccessible(true);
        MenuState state=(MenuState)stateField.get(screen);
        MenuState.Action action=state.update(System.nanoTime()+200_000_000L);
        Method finish=MenuScreen.class.getDeclaredMethod("finishNavigation",MenuState.Action.class);
        finish.setAccessible(true);finish.invoke(screen,action);
    }
}
