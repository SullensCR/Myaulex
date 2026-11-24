package myau.accounts;

import static org.junit.Assert.*;
import com.mojang.authlib.properties.PropertyMap;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.UUID;
import myau.render.accounts.AccountPanelState;
import myau.render.serverlist.ServerListScreen;
import myau.render.ui.UiMotion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.util.Session;
import org.junit.Test;

public class AccountLoginUiTest {
    private static Field field(Class<?> type,String name) throws Exception {
        Field field=type.getDeclaredField(name);field.setAccessible(true);return field;
    }
    @Test public void realObserverCallbacksOpenProgressAndCancelFencesStaleCompletions() throws Exception {
        Minecraft previous=Minecraft.getMinecraft();
        var singleton=field(Minecraft.class,"theMinecraft");
        var path=Files.createTempDirectory("login-ui-test");
        var mc=new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(new Session("Original",UUID.randomUUID().toString(),"0","legacy"),new PropertyMap(),new PropertyMap(),java.net.Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(854,480,false,false),
                new GameConfiguration.FolderInformation(path.toFile(),path.toFile(),path.toFile(),null),
                new GameConfiguration.GameInformation(false,"test"),new GameConfiguration.ServerInformation(null,0)));
        var provider=new AccountQueueTest.Provider();
        try(var service=new AccountService(path.resolve("accounts.json"),provider,new MemoryMinecraftTokenStore(),Runnable::run,
                AccountService.inline(),new AccountQueueTest.Sessions())) {
            var screen=new ServerListScreen(null);
            field(GuiScreen.class,"mc").set(screen,mc);field(ServerListScreen.class,"closed").set(screen,false);
            var fields=(GuiTextField[])field(ServerListScreen.class,"accountFields").get(screen);
            for(int i=0;i<fields.length;i++)fields[i]=new GuiTextField(i,null,0,0,205,25);
            var state=(AccountPanelState)field(ServerListScreen.class,"accountState").get(screen);state.openPanel();
            Method login=ServerListScreen.class.getDeclaredMethod("loginWithToken",AccountService.class,String.class,boolean.class);login.setAccessible(true);
            Method cancel=ServerListScreen.class.getDeclaredMethod("cancelAccountLogin");cancel.setAccessible(true);
            login.invoke(screen,service,"token",false);
            assertEquals(AccountPanelState.Modal.PROGRESS,state.modal);
            provider.observers.getLast().stage(MicrosoftAccounts.Stage.PROFILE);
            assertEquals(1,state.progress.count());
            var cancelled=provider.requests.getLast();cancel.invoke(screen);state.setModal(AccountPanelState.Modal.NONE);
            assertTrue(cancelled.result().isCancelled());
            provider.observers.getLast().stage(MicrosoftAccounts.Stage.FINISHED);
            assertEquals(AccountPanelState.Modal.NONE,state.modal);assertFalse(state.progress.finished(System.nanoTime(),UiMotion.Mode.OFF));
            login.invoke(screen,service,"other-token",false);
            provider.observers.getLast().stage(MicrosoftAccounts.Stage.PROFILE);
            provider.succeed("PlayerOne",UUID.randomUUID(),System.currentTimeMillis()+600_000);
            assertEquals(AccountPanelState.Modal.PROGRESS,state.modal);
            assertTrue(state.progress.finished(System.nanoTime(),UiMotion.Mode.OFF));assertEquals(1,service.accounts().size());
        } finally { singleton.set(null,previous); }
    }
}
