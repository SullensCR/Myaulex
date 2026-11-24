package myau;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import myau.config.Config;
import myau.network.server.ConnectionOptions;
import myau.network.server.ServerPreferences;
import myau.render.serverlist.ServerListScreen;
import myau.render.serverlist.ServerListState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class ServerListPersistenceTest {
    @After public void cleanup(){Myau.shutdown();}
    private static Minecraft client(Path dir)throws Exception {
        Field field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        Minecraft mc=(Minecraft)((sun.misc.Unsafe)field.get(null)).allocateInstance(Minecraft.class);
        Field data=Minecraft.class.getDeclaredField("mcDataDir");data.setAccessible(true);data.set(mc,dir.toFile());return mc;
    }
    @Test public void unreadableServerFileIsRetainedInsteadOfReplacingItWithAnEmptyList()throws Exception {
        Path dir=Files.createTempDirectory("myau-bad-servers-");Path file=dir.resolve("servers.dat");byte[] bytes={1,2,3,4,5};Files.write(file,bytes);
        ServerList store=new ServerList(client(dir));assertFalse(store.canSaveServerList());store.addServerData(new ServerData("Added","example.org",false));assertFalse(store.saveServerList());assertArrayEquals(bytes,Files.readAllBytes(file));
    }
    @Test public void foreignRootFieldsAndPerServerOverridesSurviveSaveAndReload()throws Exception {
        Path dir=Files.createTempDirectory("myau-server-roundtrip-");Minecraft mc=client(dir);
        NBTTagCompound root=new NBTTagCompound();root.setString("foreign-root","keep");root.setTag("servers",new NBTTagList());CompressedStreamTools.safeWrite(root,dir.resolve("servers.dat").toFile());
        ServerList store=new ServerList(mc);ServerData server=new ServerData("Example","example.org",false);
        server.myauPreferences=new ServerPreferences(false,new ConnectionOptions(110,"test-brand",true),java.util.List.of("Grim","NCP"));store.addServerData(server);assertTrue(store.saveServerList());
        ServerList reload=new ServerList(mc);assertEquals(server.myauPreferences,reload.getServerData(0).myauPreferences);assertEquals("keep",CompressedStreamTools.read(dir.resolve("servers.dat").toFile()).getString("foreign-root"));
    }
    @Test public void detailDraftOnlyChangesTheSavedServerOnSave()throws Exception {
        Path dir=Files.createTempDirectory("myau-server-draft-");Myau.initializeServices(dir.resolve("config"),Runnable::run);
        Minecraft mc=client(dir);ServerList store=new ServerList(mc);ServerData original=new ServerData("Existing","example.org",false);original.setResourceMode(ServerData.ServerResourceMode.ENABLED);store.addServerData(original);assertTrue(store.saveServerList());
        ServerListScreen screen=new ServerListScreen(null);Field client=GuiScreen.class.getDeclaredField("mc");client.setAccessible(true);client.set(screen,mc);
        Field saved=ServerListScreen.class.getDeclaredField("saved");saved.setAccessible(true);saved.set(screen,store);
        Field entries=ServerListScreen.class.getDeclaredField("entries");entries.setAccessible(true);((java.util.List<ServerData>)entries.get(screen)).add(original);
        Field fields=ServerListScreen.class.getDeclaredField("fields");fields.setAccessible(true);GuiTextField[] inputs=(GuiTextField[])fields.get(screen);for(int i=0;i<3;i++){inputs[i]=new GuiTextField(i,null,0,0,200,25);inputs[i].setMaxStringLength(253);}
        Field stateField=ServerListScreen.class.getDeclaredField("state");stateField.setAccessible(true);ServerListState state=(ServerListState)stateField.get(screen);state.selected=0;
        invoke(screen,"openDetails",new Class[]{boolean.class,boolean.class},false,false);
        state.useDefaults=false;state.draft=new ConnectionOptions(110,"Lunar Client",true);state.anticheats.add("Watchdog");inputs[0].setText("changed.example.org");
        assertEquals("example.org",store.getServerData(0).serverIP);assertEquals(ServerPreferences.DEFAULT,store.getServerData(0).myauPreferences);
        invoke(screen,"saveDetails",new Class[0]);ServerData savedEntry=new ServerList(mc).getServerData(0);
        assertEquals("changed.example.org",savedEntry.serverIP);assertEquals("Lunar Client",savedEntry.myauPreferences.options().brand());assertFalse(savedEntry.myauPreferences.useDefaults());assertEquals(ServerData.ServerResourceMode.ENABLED,savedEntry.getResourceMode());
    }
    @Test public void connectionDefaultsSurviveRestartAndDoNotEnterModuleProfiles()throws Exception {
        Path dir=Files.createTempDirectory("myau-default-connection-");Myau.initializeServices(dir,Runnable::run);
        var options=new ConnectionOptions(110,"test-brand",true);Myau.settings().setConnectionDefaults(options);Config.savePersistent();Config.save("profile");
        assertFalse(Config.readObject(dir.resolve("profile.json")).toString().contains("connection-brand"));Myau.shutdown();Myau.initializeServices(dir,Runnable::run);assertEquals(options,Myau.settings().connectionDefaults());
    }
    private static void invoke(Object target,String name,Class<?>[] types,Object...args)throws Exception {Method m=target.getClass().getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(target,args);}
}
