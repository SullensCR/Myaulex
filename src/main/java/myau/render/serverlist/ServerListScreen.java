package myau.render.serverlist;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import myau.Myau;
import myau.accounts.Account;
import myau.accounts.AccountException;
import myau.accounts.AccountType;
import myau.config.Config;
import myau.network.ViaMCP;
import myau.network.server.ConnectionOptions;
import myau.network.server.ServerGeolocation;
import myau.network.server.ServerPreferences;
import myau.platform.Keyboard;
import myau.platform.Mouse;
import myau.render.accounts.AccountPanelScene;
import myau.render.accounts.AccountPanelState;
import myau.render.accounts.SkinLibrary;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRenderer;
import myau.render.ui.UiSounds;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiSelectWorld;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.network.LanServerDetector;
import net.minecraft.client.network.OldServerPinger;
import static myau.render.serverlist.ServerListState.Action;
import static myau.render.serverlist.ServerListState.Modal;

/** Server browser with native dialogs; saved entries, status pings and LAN discovery reuse Minecraft's services. */
public final class ServerListScreen extends GuiScreen {
    private final GuiScreen parent;
    private final ServerListState state=new ServerListState();
    private final ServerListScene scene=new ServerListScene();
    private final GuiTextField[] fields=new GuiTextField[3];
    private final AccountPanelState accountState=new AccountPanelState();
    private myau.accounts.AccountOperation<Account> accountLogin;
    private long accountLoginGeneration;
    private final AccountPanelScene accountScene=new AccountPanelScene();
    private final GuiTextField[] accountFields=new GuiTextField[5];
    private final List<ServerData> entries=new ArrayList<>();
    private ServerList saved;
    private OldServerPinger pinger;
    private ThreadPoolExecutor workers;
    private ServerGeolocation geo;
    private LanServerDetector.LanServerList lan;
    private LanServerDetector.ThreadLanServerFind lanThread;
    private ServerListState.Layout presented;
    private ServerData editing;
    private float mouseX,mouseY;
    private int lastClicked=-1;
    private long lastClick;
    private volatile int networkGeneration;
    private boolean closed=true;
    public ServerListScreen(GuiScreen parent) { this.parent=parent; }
    @Override public void initGui() {
        state.releaseInput();presented=null;
        if(fields[0]==null)for(int i=0;i<fields.length;i++) {
            fields[i]=new GuiTextField(i,fontRendererObj,0,0,200,25);
            fields[i].setMaxStringLength(i==0?253:i==1?5:64);
        }
        if(accountFields[0]==null)for(int i=0;i<accountFields.length;i++) {
            accountFields[i]=new GuiTextField(200+i,fontRendererObj,0,0,205,25);
            accountFields[i].setMaxStringLength(i<=1?4096:16);
        }
        if(saved==null)saved=new ServerList(mc);
        if(closed) {
            closed=false;networkGeneration++;pinger=new OldServerPinger();geo=new ServerGeolocation();
            workers=new ThreadPoolExecutor(3,3,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(64),r->{Thread t=new Thread(r,"Myaulex-ServerStatus");t.setDaemon(true);return t;});
            for(int i=0;i<saved.countServers();i++)saved.getServerData(i).field_78841_f=false;
            lan=new LanServerDetector.LanServerList();
            try {lanThread=new LanServerDetector.ThreadLanServerFind(lan);lanThread.start();}
            catch(IOException unavailable){org.apache.logging.log4j.LogManager.getLogger("Myaulex-ServerList").warn("LAN discovery unavailable",unavailable);}
        }
        rebuildEntries();Keyboard.enableRepeatEvents(true);
    }
    private void rebuildEntries() {
        entries.clear();for(int i=0;i<saved.countServers();i++)entries.add(saved.getServerData(i));
        if(lan!=null)for(var found:lan.getLanServers())entries.add(new ServerData(found.getServerMotd(),found.getServerIpPort(),true));
        state.selected=Math.min(state.selected,entries.size()-1);
    }
    @Override public void updateScreen() {
        if(closed)return;
        if(lan.getWasUpdated()){lan.setWasNotUpdated();rebuildEntries();}
        pinger.pingPendingNetworks();
        for(var field:fields)field.updateCursorCounter();
        for(var field:accountFields)field.updateCursorCounter();
        if(presented!=null)for(int i=0;i<entries.size();i++) {
            ServerData server=entries.get(i);var r=state.row(presented,i);
            if(r.y()+54<presented.viewport().y()||r.y()>presented.viewport().y()+presented.viewport().height()||server.field_78841_f)continue;
            server.field_78841_f=true;server.pingToServer=-1;server.serverMOTD="Pinging…";
            int generation=networkGeneration;OldServerPinger owned=pinger;
            try {workers.execute(()->{
                try {if(generation==networkGeneration)owned.ping(server);}
                catch(Exception failed){server.pingToServer=-2;server.serverMOTD="Can't connect to server";}
                finally {if(generation!=networkGeneration)owned.clearPendingNetworks();}
            });}catch(java.util.concurrent.RejectedExecutionException busy){server.field_78841_f=false;}
        }
    }
    @Override public void drawScreen(int x,int y,float ticks) {
        if(closed)return;
        UiRenderer ui=Myau.renderer();boolean begun=false;
        ui.enterSurface(UiRenderer.Surface.SCREEN,this);
        try {
            var layout=state.layout(mc.displayWidth,mc.displayHeight);
            mouseX=logicalX(x,layout);mouseY=logicalY(y,layout);
            state.motion.setMode(UiMotion.policy(Myau.settings().reduceMotion.getValue()));
            ui.beginFrame(mc.displayWidth,mc.displayHeight,layout.width(),layout.height());begun=true;
            long now=System.nanoTime();
            accountState.motion.setMode(state.motion.mode());
            state.scroll=state.smoothScroll.value(state.maxScroll(layout,entries.size()),state.motion.mode(),now);
            boolean accountOverlay=accountState.open||accountState.modal!=AccountPanelState.Modal.NONE||accountState.fading!=AccountPanelState.Modal.NONE;
            scene.render(ui,state,layout,entries,Myau.settings().connectionDefaults(),geo,fields,accountOverlay?Float.NEGATIVE_INFINITY:mouseX,accountOverlay?Float.NEGATIVE_INFINITY:mouseY,now);
            if(state.modal==Modal.NONE&&state.fading==Modal.NONE)accountScene.render(ui,accountState,layout.width(),layout.height(),Myau.accounts(),accountFields,mouseX,mouseY,now);
            presented=layout;
        } catch(RuntimeException|LinkageError failure) {
            org.apache.logging.log4j.LogManager.getLogger("Myaulex-ServerList").error("Server-list renderer failed; opening vanilla browser",failure);
            mc.addScheduledTask(()->mc.displayGuiScreen(new GuiMultiplayer(parent)));
        } finally {try{if(begun)ui.endFrame();}finally{ui.leaveSurface();}}
    }
    @Override protected void mouseClicked(int x,int y,int button) throws IOException {
        if(presented==null)return;
        float lx=logicalX(x,presented),ly=logicalY(y,presented);mouseX=lx;mouseY=ly;
        if(accountState.fading!=AccountPanelState.Modal.NONE&&accountState.modal==AccountPanelState.Modal.NONE)return;
        if(state.fading!=Modal.NONE&&state.modal==Modal.NONE)return;
        if(accountState.open) {
            AccountPanelState.Control panel=accountState.hit(lx,ly);
            if(button==0&&panel!=null){accountAct(panel);return;}
            if(accountState.modal!=AccountPanelState.Modal.NONE)return;
            if(!accountState.panel.contains(lx,ly))accountState.close();
            return;
        }
        ServerListState.Control control=state.hit(lx,ly);
        if(state.anticheatPopup&&(control==null||control.action()!=Action.ANTICHEAT)){state.anticheatPopup=false;return;}
        if(button==0&&control!=null&&control.action()!=Action.PING){act(control);return;}
        if(state.modal!=Modal.NONE)return;
        int row=state.rowAt(presented,lx,ly,entries.size());
        if(row<0)return;
        state.selected=row;state.focus=-1;
        if(button==1){openDetails(false,false);return;}
        if(button==0) {
            long now=System.nanoTime();if(lastClicked==row&&now-lastClick<250_000_000L)join();
            lastClicked=row;lastClick=now;
        }
    }
    private void act(ServerListState.Control c) throws IOException {
        UiSounds.play(UiSounds.Cue.TAP);
        if(c.action()!=Action.INPUT)focusField(-1);
        switch(c.action()) {
            case BACK,EXIT->mc.displayGuiScreen(parent);
            case ADD->openDetails(true,false);
            case DIRECT->openDetails(true,true);
            case EDIT->openDetails(false,false);
            case JOIN->join();
            case REFRESH->refresh();
            case DELETE->{if(state.selected>=0)state.open(Modal.DELETE);}
            case CONFIRM->remove();
            case SETTINGS->mc.displayGuiScreen(new GuiOptions(this,mc.gameSettings));
            case SINGLEPLAYER->mc.displayGuiScreen(new GuiSelectWorld(this));
            case ACCOUNTS->{accountState.openPanel();accountState.filter=0;var service=Myau.accounts();if(service!=null)service.selectFirst(AccountType.MICROSOFT);}
            case VERSION,BRAND->openSelector(c.action());
            case ANTIBOT->{if(state.modal==Modal.DETAILS)state.draft=state.draft.withAntibot(!state.draft.autoAntibot());else{var o=Myau.settings().connectionDefaults();Myau.settings().setConnectionDefaults(o.withAntibot(!o.autoAntibot()));Config.savePersistent();}}
            case DEFAULTS->state.useDefaults=!state.useDefaults;
            case ANTICHEATS->state.anticheatPopup=!state.anticheatPopup;
            case ANTICHEAT->{String name=ServerPreferences.ANTICHEATS.get(c.index());if(!state.anticheats.remove(name))state.anticheats.add(name);}
            case INPUT->{if(state.modal==Modal.BRAND)state.selectorIndex=1;focusField(c.index());state.inputClick=c.index();state.inputClickX=mouseX;}
            case SAVE->saveDetails();
            case CANCEL->state.open(Modal.NONE);
            case CLOSE->closeSelector();
            case CHOICE->state.selectorIndex=c.index();
            case SLIDER->{state.draggingSlider=true;dragSelector(mouseY);}
            case SCROLL->state.draggingScroll=true;
            default->{}
        }
    }
    private void accountAct(AccountPanelState.Control control) {
        AccountPanelState.Action action=control.action();
        var service=Myau.accounts();
        if(service==null)return;
        switch(action) {
            case CLOSE->{cancelAccountLogin();accountState.close();focusAccountField(-1);}
            case CANCEL->{cancelAccountLogin();accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);}
            case TAB->{accountState.filter=control.index();accountState.scroll=0;accountState.smoothScroll.snap(0,0);selectFirstAccount();}
            case CARD->{Account account=accountAt(control.index());if(account!=null)service.select(account);}
            case LOGIN->{Account account=accountAt(control.index());if(account!=null)service.login(account);}
            case ADD->accountState.setModal(AccountPanelState.Modal.METHOD);
            case DELETE->accountState.setModal(AccountPanelState.Modal.DELETE);
            case REFRESH->refreshAccounts();
            case RENAME->openAccountRename();
            case SKIN->openAccountSkins();
            case EXPORT->accountState.setModal(AccountPanelState.Modal.EXPORT);
            case METHOD_ACCESS->{accountFields[0].setText("");accountState.setModal(AccountPanelState.Modal.TOKEN);focusAccountField(0);}
            case METHOD_REFRESH->{accountFields[1].setText("");accountState.setModal(AccountPanelState.Modal.REFRESH);focusAccountField(1);}
            case METHOD_OAUTH->{accountState.setModal(AccountPanelState.Modal.OAUTH);accountState.oauthUrl="";openDeviceCode(service);}
            case OFFLINE_NAME->{accountFields[3].setText("");accountState.setModal(AccountPanelState.Modal.OFFLINE_CUSTOM);focusAccountField(3);}
            case OFFLINE_RANDOM->{accountFields[3].setText(myau.accounts.OfflineNames.random());accountState.setModal(AccountPanelState.Modal.OFFLINE_RANDOM);focusAccountField(-1);}
            case OFFLINE_GENERATE->accountFields[3].setText(myau.accounts.OfflineNames.random());
            case TOKEN_LOGIN->loginWithToken(service,accountFields[0].getText(),false);
            case REFRESH_LOGIN->loginWithToken(service,accountFields[1].getText(),true);
            case OAUTH_LINK->{openLink(accountState.oauthUrl);accountState.setModal(AccountPanelState.Modal.PROGRESS);}
            case PROGRESS_CANCEL,PROGRESS_FINISH->{cancelAccountLogin();accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);}
            case DELETE_CLOSE->{accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);}
            case DELETE_CONFIRM->deleteAccount(service);
            case RENAME_CANCEL->{accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);}
            case RENAME_CHANGE->renameAccount(service,accountFields[2].getText());
            case EXPORT_CANCEL->accountState.setModal(AccountPanelState.Modal.NONE);
            case EXPORT_CONTINUE->exportAccounts(service);
            case OFFLINE_CANCEL->{accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);}
            case OFFLINE_ADD->addOfflineAccount(service,accountFields[3].getText());
            case SKIN_CANCEL->{accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);}
            case SKIN_APPLY->applySkin(service);
            case SKIN_SOURCE->{accountState.skinSource=control.index();accountState.skinSelected=-1;accountState.skinUsernameError="";accountScene.skins().scan(skinRoot(service,control.index()));}
            case SKIN_TILE->accountState.skinSelected=control.index();
            case SKIN_SEARCH->lookupSkin(service,accountFields[4].getText());
            case INPUT->{if(accountState.modal!=AccountPanelState.Modal.NONE){focusAccountField(control.index());accountState.inputClick=control.index();accountState.inputClickX=mouseX;}}
            default->{ }
        }
    }
    private List<Account> accountEntries() {
        var service=Myau.accounts();if(service==null)return List.of();
        return accountState.filter==1?service.accounts(AccountType.OFFLINE):service.accounts(AccountType.MICROSOFT);
    }
    private Account accountAt(int index) {var list=accountEntries();return index>=0&&index<list.size()?list.get(index):null;}
    private Account selectedAccount() {var service=Myau.accounts();return service==null?null:service.selected().orElse(null);}
    private void selectFirstAccount() {var service=Myau.accounts();if(service!=null)service.selectFirst(accountState.filter==1?AccountType.OFFLINE:AccountType.MICROSOFT);}
    private void focusAccountField(int index){for(int i=0;i<accountFields.length;i++)accountFields[i].setFocused(i==index);}
    private void accountToast(String message){accountState.toast=message==null?"":message;accountState.toastUntil=System.nanoTime()+4_000_000_000L;}
    private static String accountMessage(Throwable failure) {
        Throwable cause=failure instanceof java.util.concurrent.CompletionException&&failure.getCause()!=null?failure.getCause():failure;
        String text=cause.getMessage();return text==null||text.isBlank()?"The operation failed.":text;
    }
    private java.nio.file.Path skinRoot(myau.accounts.AccountService service,int source) {
        if(source==3) {var parent=service.file().getParent();return (parent==null?java.nio.file.Path.of("."):parent).resolve("skins");}
        return SkinLibrary.root(source);
    }
    private void cancelAccountLogin() {
        accountLoginGeneration++;
        if(accountLogin!=null){accountLogin.cancel();accountLogin=null;}
    }
    private long beginAccountLogin(myau.render.accounts.AccountLoginProgress.Method method) {
        cancelAccountLogin();
        accountState.progress.begin(method,System.nanoTime());
        accountState.setModal(method==myau.render.accounts.AccountLoginProgress.Method.OAUTH
                ?AccountPanelState.Modal.OAUTH:AccountPanelState.Modal.PROGRESS);
        focusAccountField(-1);
        return accountLoginGeneration;
    }
    private myau.accounts.MicrosoftAccounts.Observer loginObserver(long generation) {
        return new myau.accounts.MicrosoftAccounts.Observer() {
            @Override public void stage(myau.accounts.MicrosoftAccounts.Stage stage) {
                if(closed||generation!=accountLoginGeneration)return;
                accountState.progress.advance(stage,System.nanoTime());
                if(stage!=myau.accounts.MicrosoftAccounts.Stage.WAITING&&accountState.modal!=AccountPanelState.Modal.PROGRESS)
                    accountState.setModal(AccountPanelState.Modal.PROGRESS);
            }
            @Override public void deviceCode(myau.accounts.MicrosoftAccounts.DeviceCode code) {
                if(!closed&&generation==accountLoginGeneration&&code!=null)accountState.oauthUrl=code.verificationUri();
            }
        };
    }
    private void trackAccountLogin(myau.accounts.AccountOperation<Account> request,long generation) {
        accountLogin=request;
        request.result().whenComplete((account,failure)->mc.addScheduledTask(()->{
            if(closed||generation!=accountLoginGeneration)return;
            if(accountState.modal!=AccountPanelState.Modal.PROGRESS)accountState.setModal(AccountPanelState.Modal.PROGRESS);
            if(failure!=null)accountState.progress.fail(accountMessage(failure));
            else {accountState.progress.advance(myau.accounts.MicrosoftAccounts.Stage.FINISHED,System.nanoTime());accountState.filter=0;}
        }));
    }
    private void openDeviceCode(myau.accounts.AccountService service) {
        long generation=beginAccountLogin(myau.render.accounts.AccountLoginProgress.Method.OAUTH);
        accountState.oauthUrl="";
        trackAccountLogin(service.signIn(loginObserver(generation)),generation);
    }
    private void loginWithToken(myau.accounts.AccountService service,String token,boolean refresh) {
        long generation=beginAccountLogin(refresh?myau.render.accounts.AccountLoginProgress.Method.REFRESH
                :myau.render.accounts.AccountLoginProgress.Method.ACCESS);
        var observer=loginObserver(generation);
        trackAccountLogin(refresh?service.addWithRefreshToken(token,myau.accounts.MicrosoftRegistration.V1_BROWSER,observer)
                :service.addWithAccessToken(token,observer),generation);
    }
    private void refreshAccounts() {
        accountToast("Refreshing Microsoft accounts…");
        Myau.accounts().refreshMicrosoft().result().whenComplete((ignored,failure)->mc.addScheduledTask(()->
                accountToast(failure==null?"Accounts refreshed":accountMessage(failure))));
    }
    private void openAccountRename() {
        Account account=selectedAccount();if(account==null)return;
        accountState.nameChangeChecked=false;accountState.nameChangeLoading=false;accountState.nameChangeAt=0;accountState.error="";
        accountFields[2].setText("");
        accountState.setModal(AccountPanelState.Modal.RENAME);focusAccountField(2);
        if(account.type()!=AccountType.OFFLINE) {
            accountState.nameChangeLoading=true;
            Myau.accounts().nameChangeAvailableAt(account).result().whenComplete((availableAt,failure)->mc.addScheduledTask(()->{
                accountState.nameChangeLoading=false;accountState.nameChangeChecked=true;
                if(failure!=null)accountState.error=accountMessage(failure);
                else accountState.nameChangeAt=availableAt==null?0:availableAt;
            }));
        }
    }
    private void renameAccount(myau.accounts.AccountService service,String name) {
        Account account=selectedAccount();if(account==null)return;
        service.rename(account,name).result().whenComplete((ignored,failure)->mc.addScheduledTask(()->{
            if(failure!=null){accountState.error=accountMessage(failure);return;}
            accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);
        }));
    }
    private void deleteAccount(myau.accounts.AccountService service) {
        Account account=selectedAccount();if(account==null)return;
        try {service.delete(account);accountState.setModal(AccountPanelState.Modal.NONE);selectFirstAccount();}
        catch(AccountException failure){accountState.error=failure.getMessage();}
    }
    private void exportAccounts(myau.accounts.AccountService service) {
        try {
            var file=service.export();accountState.setModal(AccountPanelState.Modal.NONE);accountToast("Saved "+file.getFileName());
        } catch(AccountException failure){accountToast(failure.getMessage());}
    }
    private void addOfflineAccount(myau.accounts.AccountService service,String name) {
        try {
            service.addOffline(name);accountState.filter=1;accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);
            accountState.smoothScroll.snap(Float.MAX_VALUE,Math.max(0,accountContentHeight()-230));
        } catch(AccountException failure){accountState.error=failure.getMessage();}
    }
    private void openAccountSkins() {
        Account account=selectedAccount();if(account==null)return;
        accountState.skinSelected=-1;accountState.skinUsernameError="";accountFields[4].setText("");
        accountState.setModal(AccountPanelState.Modal.SKINS);focusAccountField(-1);
        var service=Myau.accounts();
        accountScene.skins().scan(skinRoot(service,accountState.skinSource));
    }
    private void applySkin(myau.accounts.AccountService service) {
        Account account=selectedAccount();var entries=accountScene.skins().entries();
        int index=accountState.skinSelected;
        if(account==null||index<0||index>=entries.size())return;
        try {
            service.setSkin(account,entries.get(index).path().toString());
            accountState.setModal(AccountPanelState.Modal.NONE);accountToast("Skin updated");
        } catch(AccountException failure){accountState.skinUsernameError=failure.getMessage();}
    }
    private void lookupSkin(myau.accounts.AccountService service,String username) {
        accountState.skinUsernameError="";
        accountScene.skins().importUsername(username,skinRoot(service,3),
                entry->mc.addScheduledTask(()->{
                    accountScene.skins().add(entry.path());accountState.skinSelected=0;accountState.skinSource=3;
                }),
                error->mc.addScheduledTask(()->accountState.skinUsernameError=error));
    }
    private void openLink(String url) {
        if(url==null||url.isBlank())return;
        try {java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));}
        catch(Exception failure){accountToast("Could not open the link");}
    }
    private void accountPrimary() {
        AccountPanelState.Action target=switch(accountState.modal) {
            case PROGRESS->accountState.progress.finished(System.nanoTime(),accountState.motion.mode())?AccountPanelState.Action.PROGRESS_FINISH:null;
            case TOKEN->AccountPanelState.Action.TOKEN_LOGIN;
            case REFRESH->AccountPanelState.Action.REFRESH_LOGIN;
            case OFFLINE_CUSTOM,OFFLINE_RANDOM->AccountPanelState.Action.OFFLINE_ADD;
            case RENAME->AccountPanelState.Action.RENAME_CHANGE;
            case DELETE->AccountPanelState.Action.DELETE_CONFIRM;
            case EXPORT->AccountPanelState.Action.EXPORT_CONTINUE;
            case SKINS->AccountPanelState.Action.SKIN_APPLY;
            default->null;
        };
        if(target==null)return;
        for(var candidate:accountState.controls)if(candidate.action()==target&&candidate.enabled()){accountAct(candidate);return;}
    }
    private void openDetails(boolean adding,boolean direct) {
        editing=!adding&&state.selected>=0?entries.get(state.selected):null;
        state.adding=adding;state.direct=direct;state.open(Modal.DETAILS);
        ServerPreferences prefs=editing==null?ServerPreferences.DEFAULT:editing.myauPreferences;
        state.useDefaults=prefs.useDefaults();state.draft=prefs.options();state.anticheats.clear();state.anticheats.addAll(prefs.anticheats());
        String address=editing==null?"":editing.serverIP;String host=address,port="25565";
        if(address.startsWith("[")) {int end=address.indexOf(']');if(end>=0){host=address.substring(1,end);if(address.length()>end+2)port=address.substring(end+2);}}
        else if(address.indexOf(':')==address.lastIndexOf(':')&&address.contains(":")){int at=address.lastIndexOf(':');host=address.substring(0,at);port=address.substring(at+1);}
        fields[0].setText(host);fields[1].setText(port);focusField(0);
    }
    private void saveDetails() {
        try {
            String address=address(fields[0].getText(),fields[1].getText());
            ServerData next=new ServerData(editing==null?fields[0].getText():editing.serverName,address,false);
            if(editing!=null){next.copyFrom(editing);next.serverIP=address;}
            next.myauPreferences=new ServerPreferences(state.useDefaults,state.draft,state.anticheats);
            if(state.direct){mc.displayGuiScreen(new GuiConnecting(this,mc,next));return;}
            if(!saved.canSaveServerList())throw new IllegalArgumentException("Existing server list could not be read.");
            int index=editing==null?saved.countServers():state.selected;
            if(editing==null)saved.addServerData(next);else saved.func_147413_a(index,next);
            if(!saved.saveServerList()) {
                if(editing==null)saved.removeServerData(index);else saved.func_147413_a(index,editing);
                throw new IllegalArgumentException("Could not save server list; original retained.");
            }
            state.selected=index;state.open(Modal.NONE);rebuildEntries();
        }catch(IllegalArgumentException invalid){state.error=invalid.getMessage();}
    }
    public static String address(String host,String port) {
        host=host.trim();if(host.isEmpty()||host.length()>253||host.codePoints().anyMatch(c->Character.isWhitespace(c)||Character.isISOControl(c))||host.contains("/")||host.contains("\\")||host.contains("@")||host.contains("[")||host.contains("]"))throw new IllegalArgumentException("Enter a valid server address.");
        if(host.contains(":")) {
            if(!host.matches("[0-9a-fA-F:]+"))throw new IllegalArgumentException("Use the Port field for the server port.");
            try { java.net.InetAddress.getByName(host); }
            catch(java.net.UnknownHostException invalid){throw new IllegalArgumentException("Enter a valid IPv6 address.");}
        }
        int number;try{number=Integer.parseInt(port);}catch(NumberFormatException invalid){throw new IllegalArgumentException("Port must be 1–65535.");}
        if(number<1||number>65535)throw new IllegalArgumentException("Port must be 1–65535.");
        return (host.contains(":")?"["+host+"]":host)+(number==25565?"":":"+number);
    }
    private void remove() {
        if(state.selected<0||state.selected>=saved.countServers())return;
        ServerData server=saved.getServerData(state.selected);saved.removeServerData(state.selected);
        if(!saved.saveServerList()){saved.addServerData(state.selected,server);state.error="Could not save server list; original retained.";return;}
        state.open(Modal.NONE);rebuildEntries();
    }
    private void refresh() { networkGeneration++;pinger.clearPendingNetworks();pinger=new OldServerPinger();for(ServerData server:entries)server.field_78841_f=false; }
    private void join() {
        if(state.selected>=0&&state.selected<entries.size())mc.displayGuiScreen(new GuiConnecting(this,mc,entries.get(state.selected)));
    }
    private void openSelector(Action action) {
        state.selectorParent=state.modal;
        if(state.modal!=Modal.DETAILS)state.draft=Myau.settings().connectionDefaults();
        if(action==Action.VERSION) {
            var versions=ViaMCP.availableVersions();state.selectorIndex=0;
            for(int i=0;i<versions.size();i++)if(versions.get(i).getVersion()==state.draft.protocol())state.selectorIndex=i;
            state.open(Modal.VERSION);
        } else {
            state.selectorIndex=state.draft.brand().equals("vanilla")?0:state.draft.brand().equals("fml,forge")?2:1;
            fields[2].setText(state.selectorIndex==1?state.draft.brand():"Myau");state.open(Modal.BRAND);
        }
    }
    private void closeSelector() {
        try {
            if(state.modal==Modal.VERSION)state.draft=state.draft.withProtocol(ViaMCP.availableVersions().get(state.selectorIndex).getVersion());
            else state.draft=state.draft.withBrand(state.selectorIndex==0?"vanilla":state.selectorIndex==2?"fml,forge":fields[2].getText());
            Modal parent=state.selectorParent;
            if(parent!=Modal.DETAILS){Myau.settings().setConnectionDefaults(state.draft);Config.savePersistent();parent=Modal.NONE;}
            state.open(parent);
        } catch(IllegalArgumentException invalid){state.error=invalid.getMessage();}
    }
    @Override protected void keyTyped(char c,int code) throws IOException {
        if(accountState.open) {
            if(code==Keyboard.KEY_ESCAPE) {
                if(accountState.modal!=AccountPanelState.Modal.NONE){cancelAccountLogin();accountState.setModal(AccountPanelState.Modal.NONE);focusAccountField(-1);}
                else accountState.close();
                return;
            }
            if(accountState.modal!=AccountPanelState.Modal.NONE) {
                boolean typed=false;
                for(var field:accountFields)if(field.isFocused()&&field.textboxKeyTyped(c,code))typed=true;
                if(typed)return;
                if(code==Keyboard.KEY_RETURN)accountPrimary();
            }
            return;
        }
        if(code==Keyboard.KEY_ESCAPE) {
            if(state.anticheatPopup){state.anticheatPopup=false;return;}
            if(state.modal==Modal.VERSION||state.modal==Modal.BRAND){closeSelector();return;}
            if(state.modal!=Modal.NONE){state.open(Modal.NONE);return;}
            mc.displayGuiScreen(parent);return;
        }
        if(code==Keyboard.KEY_TAB) {
            focusField(-1);int direction=isShiftKeyDown()?-1:1;
            for(int i=0;i<state.controls.size();i++){state.focus=Math.floorMod(state.focus+direction,state.controls.size());if(state.controls.get(state.focus).enabled()&&state.controls.get(state.focus).action()!=Action.PING&&state.controls.get(state.focus).action()!=Action.SCROLL)break;}
            if(state.focus>=0&&state.controls.get(state.focus).action()==Action.INPUT)focusField(state.controls.get(state.focus).index());
            return;
        }
        for(var f:fields)if(f.isFocused()&&f.textboxKeyTyped(c,code))return;
        if(state.modal==Modal.VERSION||state.modal==Modal.BRAND) {
            int count=state.modal==Modal.BRAND?3:ViaMCP.availableVersions().size();
            if(code==Keyboard.KEY_UP)state.selectorIndex=Math.max(0,state.selectorIndex-1);
            if(code==Keyboard.KEY_DOWN)state.selectorIndex=Math.min(count-1,state.selectorIndex+1);
            if(code==Keyboard.KEY_HOME)state.selectorIndex=0;if(code==Keyboard.KEY_END)state.selectorIndex=count-1;
            if(code==Keyboard.KEY_RETURN)closeSelector();return;
        }
        if(code==Keyboard.KEY_RETURN&&state.modal==Modal.DETAILS&&java.util.Arrays.stream(fields).anyMatch(GuiTextField::isFocused)){saveDetails();return;}
        if((code==Keyboard.KEY_RETURN||code==Keyboard.KEY_SPACE)&&state.focus>=0&&state.focus<state.controls.size()){act(state.controls.get(state.focus));return;}
        if(state.modal==Modal.DETAILS&&code==Keyboard.KEY_RETURN){saveDetails();return;}
        if(state.modal==Modal.NONE&&presented!=null) {
            if(code==Keyboard.KEY_UP||code==Keyboard.KEY_DOWN) {
                int next=Math.max(0,Math.min(entries.size()-1,state.selected+(code==Keyboard.KEY_UP?-1:1)));
                if(isShiftKeyDown()&&state.selected>=0&&state.selected<saved.countServers()&&next<saved.countServers()){saved.swapServers(state.selected,next);rebuildEntries();}
                state.selected=entries.isEmpty()?-1:next;if(state.selected>=0)state.reveal(presented,state.selected,entries.size());
            } else if(code==Keyboard.KEY_RETURN)join();
            else if(code==Keyboard.KEY_DELETE&&state.selected>=0&&state.selected<saved.countServers())state.open(Modal.DELETE);
            else if(code==Keyboard.KEY_F5)refresh();
        }
    }
    private void focusField(int index){for(int i=0;i<fields.length;i++)fields[i].setFocused(i==index);}
    private void dragSelector(float y){if(state.slider!=null)state.selectorIndex=ServerListState.sliderIndex(y,state.slider,state.modal==Modal.BRAND?3:ViaMCP.availableVersions().size());}
    @Override protected void mouseClickMove(int x,int y,int button,long elapsed) {
        if(presented==null||button!=0)return;float y0=logicalY(y,presented);
        if(state.draggingSlider)dragSelector(y0);
        if(state.draggingScroll){state.scroll=Math.max(0,Math.min(1,(y0-presented.viewport().y())/presented.viewport().height()))*state.maxScroll(presented,entries.size());state.smoothScroll.snap(state.scroll,state.maxScroll(presented,entries.size()));}
    }
    @Override protected void mouseReleased(int x,int y,int button){state.releaseInput();}
    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();int wheel=Mouse.getEventDWheel();if(wheel==0||presented==null)return;
        if(accountState.open) {
            if(accountState.modal==AccountPanelState.Modal.NONE&&accountState.list.contains(mouseX,mouseY)) {
                float content=accountContentHeight();
                accountState.smoothScroll.move(wheel>0?-30:30,content-230,accountState.motion.mode(),System.nanoTime());
            }
            return;
        }
        if(state.modal==Modal.VERSION||state.modal==Modal.BRAND)state.selectorIndex=Math.max(0,Math.min((state.modal==Modal.BRAND?3:ViaMCP.availableVersions().size())-1,state.selectorIndex-(wheel>0?1:-1)));
        else if(state.modal==Modal.NONE&&presented.viewport().contains(mouseX,mouseY))state.smoothScroll.move(wheel>0?-40:40,state.maxScroll(presented,entries.size()),state.motion.mode(),System.nanoTime());
    }
    private float accountContentHeight() {
        float total=0;for(Account account:accountEntries())total+=(account.type()==AccountType.OFFLINE?30:38)+2;
        return Math.max(0,total-2);
    }
    private float logicalX(int x,ServerListState.Layout l){return x*mc.displayWidth/(float)Math.max(1,width)/l.scale();}
    private float logicalY(int y,ServerListState.Layout l){return y*mc.displayHeight/(float)Math.max(1,height)/l.scale();}
    @Override public void cancelInput(){super.cancelInput();state.releaseInput();accountState.releaseInput();presented=null;for(var f:fields)if(f!=null)f.setFocused(false);for(var f:accountFields)if(f!=null)f.setFocused(false);}
    @Override public void onGuiClosed(){closed=true;cancelAccountLogin();networkGeneration++;state.releaseInput();accountScene.close();accountState.close();accountState.releaseInput();presented=null;Keyboard.enableRepeatEvents(false);if(workers!=null)workers.shutdownNow();if(geo!=null)geo.close();if(lanThread!=null){lanThread.interrupt();lanThread=null;}if(pinger!=null)pinger.clearPendingNetworks();}
    @Override public boolean doesGuiPauseGame(){return false;}
}
