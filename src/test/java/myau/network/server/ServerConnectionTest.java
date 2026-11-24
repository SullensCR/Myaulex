package myau.network.server;

import com.google.gson.JsonObject;
import java.util.List;
import myau.module.Module;
import myau.module.ModuleManager;
import myau.property.PropertyManager;
import myau.render.serverlist.ServerListScreen;
import myau.render.serverlist.ServerListState;
import myau.render.serverlist.ServerListScene;
import myau.render.serverlist.ServerListAssets;
import myau.render.ui.UiRect;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;
import static org.junit.Assert.*;

public class ServerConnectionTest {
    static class First extends Module {int starts,stops;First(){super("First",true);}public void onEnabled(){starts++;}public void onDisabled(){stops++;}}
    static class Second extends Module {Second(){super("Second",false);}}
    @Test public void suspensionPreservesPreferencesAndRespectsEditsUntilTheNextWorld() {
        ModuleManager modules=new ModuleManager(new PropertyManager());First first=new First();Second second=new Second();modules.register(first);modules.register(second);first.start();second.start();
        ConnectionGuard guard=new ConnectionGuard(modules);long token=guard.prepare(new ConnectionOptions(47,"custom",true));
        assertTrue(first.isEnabled());assertFalse(first.isOperational());assertEquals(1,first.stops);
        second.setEnabled(true);assertFalse(second.isOperational());
        guard.joined();assertTrue(guard.waiting());assertFalse(first.isOperational());
        first.setEnabled(false);guard.worldChanged();
        assertFalse(first.isOperational());assertTrue(second.isOperational());assertFalse(guard.waiting());assertEquals("custom",guard.brand());
        guard.prepare(ConnectionOptions.DEFAULT.withAntibot(true));guard.abort(token);assertTrue(guard.waiting());
        Object channel=new Object();guard.attached(channel);guard.disconnected(new Object());assertTrue(guard.waiting());guard.disconnected(channel);assertFalse(guard.waiting());assertEquals("vanilla",guard.brand());
    }
    static class Faulty extends Module {Faulty(){super("Faulty",true);}public void onDisabled(){throw new IllegalStateException("fixture failure");}}
    @Test public void oneBadLifecycleCallbackCannotLeaveOtherModulesRunningOrCrashTheConnection() {
        ModuleManager modules=new ModuleManager(new PropertyManager());First good=new First();Faulty bad=new Faulty();modules.register(bad);modules.register(good);bad.start();good.start();
        ConnectionGuard guard=new ConnectionGuard(modules);guard.prepare(ConnectionOptions.DEFAULT.withAntibot(true));
        assertFalse(bad.isOperational());assertFalse(good.isOperational());assertTrue(guard.waiting());assertTrue(good.isEnabled());
        guard.joined();guard.worldChanged();assertTrue(good.isOperational());
    }
    @Test public void serverPreferencesRoundTripWithoutDroppingUnknownNbtOrPackPreference() {
        NBTTagCompound nbt=new NBTTagCompound();nbt.setString("name","Server");nbt.setString("ip","example.net");nbt.setString("foreign-setting","retain");nbt.setBoolean("acceptTextures",true);
        NBTTagCompound custom=new NBTTagCompound();custom.setString("future","retain");nbt.setTag("myaulex",custom);
        ServerData entry=ServerData.getServerDataFromNBTCompound(nbt);
        entry.myauPreferences=new ServerPreferences(false,new ConnectionOptions(110,"fml,forge",true),List.of("Watchdog","NCP"));
        ServerData restored=ServerData.getServerDataFromNBTCompound(entry.getNBTCompound());
        assertEquals(entry.myauPreferences,restored.myauPreferences);assertEquals(ServerData.ServerResourceMode.ENABLED,restored.getResourceMode());
        assertEquals("retain",restored.getNBTCompound().getString("foreign-setting"));assertEquals("retain",restored.getNBTCompound().getCompoundTag("myaulex").getString("future"));
        restored.setResourceMode(ServerData.ServerResourceMode.PROMPT);assertFalse(restored.getNBTCompound().hasKey("acceptTextures"));
    }
    @Test public void globalOptionsPreserveOtherJsonAndRejectMalformedBrands() {
        JsonObject json=new JsonObject();json.addProperty("unrelated",true);
        ConnectionOptions options=new ConnectionOptions(110,"Lunar Client",true);options.write(json);assertEquals(options,ConnectionOptions.read(json));assertTrue(json.get("unrelated").getAsBoolean());
        for(String brand:List.of("", "bad\nbrand","x".repeat(65)))try{new ConnectionOptions(47,brand,false);fail();}catch(IllegalArgumentException expected){}
        json.addProperty("connection-protocol",47.5);try{ConnectionOptions.read(json);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void ipinfoParsingHandlesCountryCityMissingDataAndUntrustedText() {
        var location=ServerGeolocation.parse("{\"ip\":\"1.1.1.1\",\"country\":\"AU\",\"city\":\"Brisbane\"}");
        assertEquals("AU",location.countryCode());assertEquals("Australia",location.country());assertEquals("Brisbane",location.label());
        assertEquals(ServerGeolocation.Location.UNKNOWN,ServerGeolocation.parse("{\"bogon\":true}"));
        assertEquals(ServerGeolocation.Location.UNKNOWN,ServerGeolocation.parse("{\"ip\":\"host/path\",\"country\":\"AU\"}"));
        assertEquals("Australia",ServerGeolocation.parse("{\"ip\":\"1.1.1.1\",\"country\":\"AU\",\"city\":\"bad\\nlabel\"}").label());
    }
    @Test public void geometryKeepsRowsAndSelectionBoundedAcrossResizeAndSliderEnds() {
        ServerListState state=new ServerListState();
        for(int[] size:new int[][]{{854,480},{1920,1080},{352,480},{480,320}}) {
            var l=state.layout(size[0],size[1]);state.scroll(l,100000,30);assertEquals(state.maxScroll(l,30),state.scroll,.01);
            state.reveal(l,0,30);assertEquals(0,state.scroll,.01);assertEquals(0,state.rowAt(l,l.width()/2,80,30));
            assertEquals(-1,state.rowAt(l,l.width()/2,125,30));
        }
        UiRect track=new UiRect(0,10,16,58);assertEquals(0,ServerListState.sliderIndex(-10,track,40));assertEquals(39,ServerListState.sliderIndex(100,track,40));assertEquals(20,ServerListState.sliderIndex(39,track,40));
        assertEquals("[2001:db8::1]:25566",ServerListScreen.address("2001:db8::1","25566"));
        for(String bad:List.of("","host/path","bad host","https://host","example.org:25565","1:2"))try{ServerListScreen.address(bad,"25565");fail(bad);}catch(IllegalArgumentException expected){}
        try{ServerListScreen.address("host","70000");fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void latencyWidthHugsItsWidestColumnAndStaysInsideTheViewport() {
        assertEquals(62,ServerListState.latencyWidth(854,50),0);
        assertEquals(112,ServerListState.latencyWidth(854,100),0);
        assertEquals(842,ServerListState.latencyWidth(854,1000),0);
        assertEquals(60,ServerListState.latencyWidth(854,0),0);
        assertTrue(ServerListState.latencyWidth(854,161.142f)>161.142f);
    }
    @Test public void selectorsSnapSmoothlyWithoutChangingTheChosenEntry() {
        for(int fps:new int[]{30,60,144}) {
            ServerListState state=new ServerListState();state.selectorIndex=0;state.open(ServerListState.Modal.BRAND);state.selectorIndex=2;
            assertEquals(0,state.selectorPosition(0),0);
            for(long now=0;now<70_000_000;now+=1_000_000_000/fps)state.selectorPosition(now);
            assertEquals(1,state.selectorPosition(70_000_000),.001f);assertEquals(2,state.selectorIndex);
            assertEquals(2,state.selectorPosition(140_000_000),0);
            state.selectorIndex=0;state.selectorPosition(150_000_000);float reversing=state.selectorPosition(180_000_000);
            state.selectorIndex=1;assertEquals(reversing,state.selectorPosition(180_000_000),0);
            state.motion.setMode(myau.render.ui.UiMotion.Mode.REDUCED);assertEquals(1,state.selectorPosition(190_000_000),0);
            state.motion.setMode(myau.render.ui.UiMotion.Mode.OFF);state.selectorIndex=2;assertEquals(2,state.selectorPosition(200_000_000),0);
        }
    }
    @Test public void versionPickerUsesTheScreenHeightAndKeepsAllControlsInside() {
        ServerListState state=new ServerListState();
        for(int[] size:new int[][]{{854,480},{1920,1080},{480,320},{352,480}}) {
            var layout=state.layout(size[0],size[1]);var picker=state.versionLayout(layout,60);var d=picker.dialog();
            assertTrue(picker.visibleRows()>=16);assertTrue(d.height()>=layout.height()*.85f);
            assertTrue(d.y()>=24);assertTrue(d.y()+d.height()<=layout.height()-24);
            assertTrue(picker.list().x()>d.x());assertTrue(picker.list().y()+picker.list().height()<d.y()+d.height()-32);
            assertEquals(0,ServerListState.sliderIndex(picker.slider().y(),picker.slider(),60));
            assertEquals(59,ServerListState.sliderIndex(picker.slider().y()+picker.slider().height(),picker.slider(),60));
        }
        assertEquals(1,state.versionLayout(state.layout(854,480),1).visibleRows());
        assertThrows(IllegalArgumentException.class,()->state.versionLayout(state.layout(854,480),0));
    }
    @Test public void expandedCardsKeepTheirHitBoundsAndStayClearOfTheOptionsPanel() {
        ServerListState state=new ServerListState();var layout=state.layout(854,480);
        var row=state.row(layout,0,400);assertEquals(400,row.width(),0);assertEquals(layout.width()/2,row.x()+row.width()/2,0);
        assertEquals(0,state.rowAt(layout,row.x()+3,80,2));assertEquals(-1,state.rowAt(layout,row.x()-1,80,2));
        row=state.row(layout,0,2000);assertTrue(row.x()>=24);assertTrue(row.x()+row.width()<=layout.width()-184);
        state.trimRows(0);assertEquals(250,state.row(layout,0).width(),0);
    }
    @Test public void pendingCardsShowTheAddressOnTheirSecondLine() {
        ServerData server=new ServerData("Name","pending.example:25566",false);server.serverMOTD="Old MOTD";server.pingToServer=-1;
        assertArrayEquals(new String[]{"Pinging…","pending.example:25566"},ServerListScene.motdLines(server));
        server.pingToServer=20;server.serverMOTD="First\nSecond";assertArrayEquals(new String[]{"First","Second"},ServerListScene.motdLines(server));
    }
    @Test public void statusAssetsCacheOriginalFaviconPixelsForSaturationWithoutChangingStoredColors()throws Exception {
        var image=new java.awt.image.BufferedImage(64,64,java.awt.image.BufferedImage.TYPE_INT_ARGB);image.setRGB(10,10,0x80ff3300);
        var bytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",bytes);
        ServerData server=new ServerData("Name","server.example",false);String encoded=java.util.Base64.getEncoder().encodeToString(bytes.toByteArray());server.setBase64EncodedIconData(encoded);
        ServerListAssets assets=new ServerListAssets();server.pingToServer=42;var original=assets.favicon(server);assertEquals(0x80ff3300,original.getRGB(10,10));
        server.pingToServer=-1;assertSame(original,assets.favicon(server));assertEquals(0x80,original.getRGB(10,10)>>>24);
        server.pingToServer=-2;assertSame(original,assets.favicon(server));server.pingToServer=100;assertSame(original,assets.favicon(server));assertEquals(encoded,server.getBase64EncodedIconData());
        var icon=assets.icon("error");for(int y=0;y<icon.getHeight();y++)for(int x=0;x<icon.getWidth();x++)if((icon.getRGB(x,y)>>>24)>0)assertEquals(0xff4242,icon.getRGB(x,y)&0xffffff);
    }
}
