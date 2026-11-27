package myau.render.serverlist;

import myau.render.ui.UiTooltip;
import myau.render.ui.UiTooltipGroup;

import java.util.List;
import java.util.Map;
import myau.network.ViaMCP;
import myau.network.server.ConnectionOptions;
import myau.network.server.ServerGeolocation;
import myau.network.server.ServerPreferences;
import myau.render.font.TextEngine;
import myau.render.ui.UiDialog;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRect;
import myau.render.ui.UiRenderer;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.EnumChatFormatting;
import static myau.render.serverlist.ServerListState.Action.*;
import static myau.render.serverlist.ServerListState.Modal;

/** Native renderer implementation of Page 1 main screen 134:296 and its supplied dialogs. */
public final class ServerListScene {
    public static void warmupFonts(UiRenderer ui) {
        for (TextEngine.Style style : List.of(TITLE, BODY, LABEL, SMALL, PING_TEXT, MOTD, BUTTON, DIALOG_TITLE))
            myau.render.ui.UiWarmup.font(ui, style);
    }
    private static final TextEngine.Style TITLE=font(24,800),BODY=font(11,400),LABEL=font(10,400),SMALL=font(8,400),PING_TEXT=font(8,700),MOTD=font(10,400),BUTTON=font(20,400),DIALOG_TITLE=font(14,700);
    private static final float CARD_RADIUS=4.424779f,PANEL_RADIUS=5;
    /** Figma Frame 17 navigation entries: 3 px blur, 2 px down at 50% black for icon and label. */
    private static final float ENTRY_SHADOW_SIGMA=3,ENTRY_SHADOW_OFFSET=2;
    private static final int ENTRY_SHADOW=0x80000000;
    /** Frame 17's inside stroke, shared by the bar and its entries: #b9b9ff over #131326, both at 40%. */
    private static final int NAV_STROKE_TOP=0x66b9b9ff,NAV_STROKE_BOTTOM=0x66131326;
    /** Popup overlay outline (Figma Rectangle 123): #c7c7ff over #000000, both at 40%, 1 px inside. */
    private static final int PANEL_OUTLINE_TOP=0x66c7c7ff,PANEL_OUTLINE_BOTTOM=0x66000000;
    private static final int WHITE=0xffeeeeff,MUTED=0xffb6b3ca,PURPLE=0xff2a2a4a,MOTD_SECONDARY=0xff999999;
    private final ServerListAssets assets=new ServerListAssets();
    private final UiTooltip tooltip=new UiTooltip();
    private final UiTooltipGroup toolbarTooltip=new UiTooltipGroup();
    private int tipIndex=-1;
    public UiTooltip tooltip() {return tooltip;}
    public UiTooltipGroup toolbarTooltip() {return toolbarTooltip;}
    private final java.util.LinkedHashMap<ServerData,ServerCardMotion> cardMotion=new java.util.LinkedHashMap<>(16,.75f,true);
    private UiRenderer ui; private ServerListState state; private ServerListState.Layout layout;
    private float mx,my;private long now;
    private static TextEngine.Style font(float size,int weight){return new TextEngine.Style("sn-pro",size,Map.of("wght",(float)weight));}
    public void render(UiRenderer renderer,ServerListState s,ServerListState.Layout l,List<ServerData> entries,
                       ConnectionOptions defaults,ServerGeolocation geo,GuiTextField[] fields,float mouseX,float mouseY,long time) {
        ui=renderer;state=s;layout=l;mx=mouseX;my=mouseY;now=time;s.controls.clear();s.trimRows(entries.size());
        boolean showing=s.modal!=Modal.NONE,fadingOut=!showing&&s.fading!=Modal.NONE;
        if(showing||fadingOut){mx=Float.NEGATIVE_INFINITY;my=Float.NEGATIVE_INFINITY;}
        ui.beginLayer(0);
        ui.gradient(0,0,l.width(),l.height(),0,0xff1c1c33,0xff0f0f1b);
        // Cards continue behind the header and toolbar, which draw their shadows over them.
        ui.pushClip(l.viewport().x(),0,l.viewport().width(),l.height());
        for(int i=0;i<entries.size();i++) {
            UiRect r=s.row(l,i);if(r.y()+60<0||r.y()-8>l.height())continue;
            card(entries.get(i),i,r);
        }
        ui.popClip();
        if(entries.isEmpty())centered("No saved servers",l.width()/2,100,BODY,MUTED);
        if(s.maxScroll(l,entries.size())>0) {
            UiRect v=l.viewport();float h=Math.max(20,v.height()*v.height()/(entries.size()*ServerListState.ROW_STRIDE));
            ui.rect(v.x()+v.width()-3,v.y()+8,3,v.height()-16,1.5f,0xff24243b);
            ui.rect(v.x()+v.width()-3,v.y()+8+(v.height()-16-h)*s.scroll/s.maxScroll(l,entries.size()),3,h,1.5f,0xff6a68a5);
            s.add(SCROLL,0,new UiRect(v.x()+v.width()-8,v.y(),10,v.height()),true);
        }
        ui.shadow(0,0,l.width(),46,0,3,10,0,2,0xb3000000);
        ui.rect(0,0,l.width(),46,0,0xff29254c);
        float titleX=l.width()/2-ui.textWidth("Server list",TITLE)/2;
        ui.textShadow("Server list",titleX,33,TITLE,3,0x80000000);
        ui.textGradient("Server list",titleX,31,TITLE,0xfff5f6ff,0xffb3b7ff);
        icon("back",new UiRect(12,13.5f,19,19),1);s.add(BACK,0,new UiRect(7,7,31,32),true);
        connectionPanel(defaults);
        toolbar(entries);
        ServerListState.Control hovered=s.hit(mx,my);
        boolean overPing=s.modal==Modal.NONE&&hovered!=null&&hovered.action()==PING;
        float tooltipAlpha=tooltip.advance(overPing?hovered.index():null,now,s.motion.mode());
        if(overPing)tipIndex=hovered.index();
        if(tooltipAlpha>.001f&&tipIndex>=0&&tipIndex<entries.size())
            latency(entries.get(tipIndex),s.row(l,tipIndex),geo,tooltipAlpha);
        if(!overPing&&tooltip.settled(now))tipIndex=-1;
        if(showing||fadingOut) {
            s.controls.clear();
            mx=mouseX;my=mouseY;
            var appearance = UiDialog.animate(s.motion, "modal", showing, now);
            float alpha = appearance.alpha();
            s.dialogScale = appearance.scale();
            ui.beginLayer(1);UiDialog.backdrop(ui,l.width(),l.height(),alpha);
            ui.beginComposite(alpha,s.dialogScale);
            mx=UiDialog.unscale(mx,l.width(),s.dialogScale);
            my=UiDialog.unscale(my,l.height(),s.dialogScale);
            try {switch(showing?s.modal:s.fading) {case DETAILS->details(fields,defaults);case DELETE->deletion(entries);case VERSION->versions();case BRAND->brands(fields);default->{}}}
            finally {ui.endComposite();}
            if(fadingOut&&UiDialog.settled(s.motion,"modal",now))s.fading=Modal.NONE;
        }
    }
    private void card(ServerData server,int index,UiRect r) {
        List<String> incoming=List.of(motdLines(server));float measured=0;
        for(int i=0;i<incoming.size();i++)measured=Math.max(measured,minecraftRuns(incoming.get(i),0,0,MOTD,i==0?WHITE:MOTD_SECONDARY,false,1));
        ServerCardMotion animation=cardMotion.computeIfAbsent(server,ignored->new ServerCardMotion());
        while(cardMotion.size()>128)cardMotion.remove(cardMotion.keySet().iterator().next());
        float targetWidth=Math.min(layout.viewport().width(),Math.max(250,(float)Math.ceil(measured)+128));
        var frame=animation.update(incoming,targetWidth,server.pingToServer>=0,state.motion.mode(),now);
        r=state.row(layout,index,frame.width());
        measured=0;for(int i=0;i<frame.lines().size();i++)measured=Math.max(measured,minecraftRuns(frame.lines().get(i),0,0,MOTD,i==0?WHITE:MOTD_SECONDARY,false,1));
        TextEngine.Style style=measured>r.width()-128?font(MOTD.size()*(r.width()-130)/measured,400):MOTD;
        boolean inViewport=layout.viewport().contains(mx,my);
        boolean selected=index==state.selected,hovered=inViewport&&r.contains(mx,my)&&state.modal==Modal.NONE;
        ui.shadow(r.x(),r.y(),r.width(),54,CARD_RADIUS,0,3.0623f,0,3.0623f,0x40000000);
        boolean offline=server.pingToServer==-2;
        ui.gradient(r.x(),r.y(),r.width(),54,CARD_RADIUS,offline?0xff242431:0xff19192c,offline?0xff0f0f12:0xff11111a);
        int border=selected?0xff9f9fc7:hovered?0xff6666b2:offline?0xff63637d:0xff464676;
        ui.border(r.x(),r.y(),r.width(),54,CARD_RADIUS,2,border,selected?0xff9090fb:border);
        var favicon=assets.favicon(server);
        if(favicon!=null)ui.image(favicon,r.x()+6,r.y()+6,42,42,0,1,frame.saturation());
        else {ui.rect(r.x()+6,r.y()+6,42,42,2,0xff25253b);centered("?",r.x()+27,r.y()+35,font(25,500),0xff6a68a5);}
        float spacing=style.size()*1.5f,baseline=r.y()+27+style.size()*.35f-(frame.lines().size()-1)*spacing/2;
        for(int i=0;i<frame.lines().size();i++)minecraftText(frame.lines().get(i),r.x()+r.width()/2,baseline+i*spacing,style,i==0?WHITE:MOTD_SECONDARY,frame.opacity());
        UiRect status=new UiRect(r.x()+r.width()-18,r.y()+8,10,10);
        float hover=state.motion.value("ping-hover-"+index,inViewport&&status.contains(mx,my)?1:0,120,true,now);
        if(hover>0)ui.rect(status.x()-3,status.y()-3,16,16,5,UiMotion.alpha(0x24ffffff,hover));
        float bars=state.motion.value(index,signalBars(server.pingToServer),180,false,now);
        if(server.pingToServer>=0)signal(status.x(),status.y(),server.pingToServer,bars);
        else if(offline)icon("error",status,1);
        else {var image=assets.icon("loading");if(image!=null)ui.image(image,status.x(),status.y(),10,10,state.motion.mode()==UiMotion.Mode.FULL?(float)(now/1e9*3):0);}
        state.add(PING,index,new UiRect(r.x()+r.width()-22,r.y()+4,18,18).intersect(layout.viewport()),true);
    }
    public static String[] motdLines(ServerData server) {
        if(server.pingToServer==-1)return new String[]{"Pinging…",server.serverIP};
        String text=server.serverMOTD;
        if(text==null||text.isBlank())text=server.serverName;
        String[] lines=text.split("\n",3);return lines.length>2?new String[]{lines[0],lines[1]}:lines;
    }
    private void connectionPanel(ConnectionOptions options) {
        float x=layout.width()-168,y=70;
        ui.shadow(x,y,144,114,PANEL_RADIUS,0,10,0,0,0x4d000000);ui.rect(x,y,144,114,PANEL_RADIUS,0xff383856);
        ui.pushRoundedClip(x,y,144,114,PANEL_RADIUS);
        ui.shadow(x,y,144,20,0,0,4,0,2,0x40000000);
        ui.rect(x,y,144,20,0,0xff5f5f8c);ui.horizontalGradient(x,y+19,144,2,0,0xff6ecfff,0xff6464fb);
        centered("Connection options",x+72,y+14,font(11,700),WHITE);
        ui.text("Version",x+16,y+39,font(11,700),WHITE);valueButton(VERSION,protocolName(options.protocol()),x+128,y+28,true);
        ui.text("Brand",x+16,y+61,font(11,700),WHITE);valueButton(BRAND,brandName(options.brand()),x+128,y+50,true);
        ui.text("Auto Antibot",x+16,y+83,font(11,700),WHITE);check(ANTIBOT,new UiRect(x+114,y+72,14,14),options.autoAntibot(),true);
        ui.text("Auto Config",x+16,y+105,font(11,700),0xff77778c);check(AUTOCONFIG,new UiRect(x+114,y+94,14,14),false,false);
        // One overlay traces the assembled popup, so the header and rows cannot break its outline.
        ui.border(x,y,144,114,PANEL_RADIUS,1,PANEL_OUTLINE_TOP,PANEL_OUTLINE_BOTTOM);
        ui.popClip();
    }
    private void toolbar(List<ServerData> entries) {
        float width=14+12*35+86+12*5+3*7;
        float x=(layout.width()-width)/2,y=layout.height()-73;
        ui.shadow(x,y,width,49,24.5f,3,10,0,2,0xb3000000);ui.rect(x,y,width,49,24.5f,0xff2a2a47);
        ui.border(x,y,width,49,24.5f,1,NAV_STROKE_TOP,NAV_STROKE_BOTTOM);
        float p=x+7;
        ServerListState.Action hovered=null;
        float hoveredX=0;
        for(int i=0;i<ServerListState.TOOLBAR.size();i++) {
            var action=ServerListState.TOOLBAR.get(i);
            if(i==6||i==8||i==12){ui.rect(p,y+14.5f,2,20,1,0xff4a4969);p+=7;}
            float w=action==JOIN?86:35;
            boolean inactive=action==CONFIG||action==STATS||action==CAT;
            boolean enabled=!inactive&&(!(action==JOIN||action==EDIT||action==DELETE)||state.selected>=0&&state.selected<entries.size());
            if(enabled&&(action==EDIT||action==DELETE)&&entries.get(state.selected).isOnLAN())enabled=false;
            UiRect r=new UiRect(p,y+7,w,35);button(action,r,action==JOIN?"Join":"",enabled,UiDialog.Button.solid(action==JOIN?0xff5652b0:0xff41416f),BUTTON,true);
            icon(iconName(action),new UiRect(p+10,y+16,16,17),enabled?1:.35f,0,true);
            if(state.modal==Modal.NONE&&r.contains(mx,my)&&action!=JOIN) {hovered=action;hoveredX=p+w/2;}
            p+=w+5;
        }
        if(hovered!=null) toolbarTooltip.label(hovered,actionLabel(hovered),hoveredX,y+4,true);
        toolbarTooltip.update(now,state.motion.mode());
        toolbarTooltip.draw(ui,layout.width(),layout.height());
    }
    private void details(GuiTextField[] fields,ConnectionOptions defaults) {
        UiRect d=dialog(244,310);float x=d.x(),y=d.y();
        ui.text("Server Address",x+15,y+20,UiDialog.LABEL,0xffc1bfd9);ui.text("Port",x+184,y+20,UiDialog.LABEL,0xffc1bfd9);
        input(fields[0],new UiRect(x+11,y+26,163,25),0);input(fields[1],new UiRect(x+180,y+26,48,25),1);
        ui.text("Anticheat",x+15,y+68,UiDialog.LABEL,0xffc1bfd9);
        fieldButton(ANTICHEATS,new UiRect(x+11,y+75,113,25),state.anticheats.isEmpty()?"None":String.join(" ",state.anticheats),true);
        ui.text("Auto Detect",x+143,y+91,UiDialog.LABEL,0xff77778c);check(AUTODETECT,new UiRect(x+209,y+81,14,14),false,false);
        ui.text("Config",x+15,y+117,UiDialog.LABEL,0xff77778c);fieldButton(AUTOCONFIG,new UiRect(x+11,y+124,113,25),"Unavailable",false);
        ui.rect(x+15,y+162,213,2,1,0xff626174);centered("Connection Options",x+122,y+182,font(12,700),0xffc1bfd9);
        ui.text("Use default options",x+66,y+204,LABEL,MUTED);check(DEFAULTS,new UiRect(x+164,y+194,14,14),state.useDefaults,true);
        ConnectionOptions options=state.useDefaults?defaults:state.draft;
        ui.text("Auto Antibot",x+15,y+226,LABEL,state.useDefaults?0xff77778c:MUTED);check(ANTIBOT,new UiRect(x+82,y+216,14,14),options.autoAntibot(),!state.useDefaults);
        ui.text("Auto Config",x+15,y+248,LABEL,0xff77778c);check(AUTOCONFIG,new UiRect(x+82,y+238,14,14),false,false);
        ui.text("Version",x+145,y+226,LABEL,MUTED);valueButton(VERSION,protocolName(options.protocol()),x+228,y+216,!state.useDefaults);
        ui.text("Brand",x+125,y+248,LABEL,MUTED);valueButton(BRAND,brandName(options.brand()),x+228,y+238,!state.useDefaults);
        UiDialog.ButtonPair footer=MODAL.footer(d,ui.textWidth("Cancel",UiDialog.BUTTON_TEXT),ui.textWidth(state.direct?"Join":"Save",UiDialog.BUTTON_TEXT));
        button(CANCEL,footer.cancel(),"Cancel",true,UiDialog.SECONDARY,UiDialog.LABEL);
        button(SAVE,footer.primary(),state.direct?"Join":"Save",true,UiDialog.POSITIVE,UiDialog.LABEL);
        if(!state.error.isEmpty())ui.text(fit(state.error,MODAL.contentWidth(d),SMALL),x+MODAL.padding(),MODAL.footerTop(d)-12,SMALL,0xffff9aa8);
        if(state.anticheatPopup) {
            state.controls.clear();ui.beginLayer(2);
            float py=Math.min(y+102,layout.height()-ServerPreferences.ANTICHEATS.size()*17-12);
            UiDialog.surface(ui,new UiRect(x+MODAL.padding(),py,132,216),UiDialog.POPUP.withShadowOffset(2));
            for(int i=0;i<ServerPreferences.ANTICHEATS.size();i++) {
                String name=ServerPreferences.ANTICHEATS.get(i);UiRect row=new UiRect(x+15,py+6+i*17,124,17);
                if(row.contains(mx,my))ui.rect(row.x(),row.y(),row.width(),17,3,0xff383650);
                ui.text(name,row.x()+4,row.y()+12,UiDialog.LABEL,WHITE);if(state.anticheats.contains(name)){ui.line(row.x()+109,row.y()+8,row.x()+112,row.y()+11,1.5f,0xff94dca8);ui.line(row.x()+112,row.y()+11,row.x()+118,row.y()+5,1.5f,0xff94dca8);}
                state.add(ANTICHEAT,i,row,true);
            }
        }
    }
    private void deletion(List<ServerData> entries) {
        UiRect d=dialog(244,95);String name=state.selected>=0&&state.selected<entries.size()?entries.get(state.selected).serverIP:"";
        UiDialog.header(ui,MODAL,d,name,font(12,700),"Are you sure you want to remove this server?",LABEL,
                0xffc1bfd9,MUTED);
        if(!state.error.isEmpty())centered(fit(state.error,222,SMALL),d.x()+122,MODAL.footerTop(d)-4,SMALL,0xffff9aa8);
        UiDialog.ButtonPair footer=MODAL.footer(d,ui.textWidth("Close",UiDialog.BUTTON_TEXT),ui.textWidth("Confirm",UiDialog.BUTTON_TEXT));
        button(CANCEL,footer.cancel(),"Close",true,UiDialog.SECONDARY,LABEL);
        button(CONFIRM,footer.primary(),"Confirm",true,UiDialog.DANGER,LABEL);
    }
    private void versions() {
        var versions=ViaMCP.availableVersions();var geometry=state.versionLayout(layout,versions.size());
        UiRect d=dialog(geometry.dialog().width(),geometry.dialog().height()),list=geometry.list();int rows=geometry.visibleRows();
        UiDialog.header(ui,MODAL,d,"ViaMCP",DIALOG_TITLE,null,LABEL,0xffc1bfd9,MUTED);
        float position=selector(geometry.slider(),versions.size()),first=Math.max(0,Math.min(versions.size()-rows,position-rows/2));
        ui.pushClip(list.x(),list.y(),list.width(),list.height());
        ui.rect(list.x(),d.y()+34+(position-first)*22,list.width(),18,4,0xff252338);
        for(int i=(int)Math.floor(first);i<Math.min(versions.size(),Math.ceil(first)+rows);i++) {
            var v=versions.get(i);float y=d.y()+36+(i-first)*22;int color=i==state.selectorIndex?WHITE:0xff8c8b99;
            ui.text(fit(protocolName(v.getVersion()),94,BODY),d.x()+53,y+11,BODY,color);
            ui.text("Protocol "+v.getVersion(),d.x()+156,y+11,BODY,color);
            String update=updateName(v.getName());ui.text(fit(update,d.width()-270,SMALL),d.x()+258,y+11,SMALL,0xff646da5);
            state.add(CHOICE,i,new UiRect(list.x(),y-2,list.width(),18).intersect(list),true);
        }
        ui.popClip();
        button(CLOSE,MODAL.action(d,ui.textWidth("Close",UiDialog.BUTTON_TEXT)),"Close",true,UiDialog.SECONDARY,LABEL);
    }
    private void brands(GuiTextField[] fields) {
        UiRect d=dialog(266,150);UiDialog.header(ui,MODAL,d,"Client Brand",DIALOG_TITLE,null,LABEL,0xffc1bfd9,MUTED);float position=selector(new UiRect(d.x()+23,d.y()+36,16,63),3);
        ui.rect(d.x()+48,d.y()+34+position*26,49,22,4,0xff252338);
        for(int i=0;i<3;i++) {
            UiRect row=new UiRect(d.x()+48,d.y()+34+i*26,49,22);
            centered(new String[]{"Vanilla","Custom","Forge"}[i],row.x()+row.width()/2,row.y()+15,BODY,i==state.selectorIndex?WHITE:0xff8c8b99);
            state.add(CHOICE,i,row,true);
        }
        input(fields[2],new UiRect(d.x()+101,d.y()+58,126,25),2);
        if(!state.error.isEmpty())ui.text(fit(state.error,244,SMALL),d.x()+MODAL.padding(),MODAL.footerTop(d)-12,SMALL,0xffff9aa8);
        button(CLOSE,MODAL.action(d,ui.textWidth("Close",UiDialog.BUTTON_TEXT)),"Close",true,UiDialog.SECONDARY,LABEL);
    }
    private float selector(UiRect track,int count) {
        state.slider=track;
        float position=state.selectorPosition(now),progress=count<2?0:position/(count-1)*track.height(),cy=track.y()+progress;
        ui.gradient(track.x()+4,track.y(),8,track.height(),4,0xff13141c,0xff0f1016);
        if(progress>0)ui.gradient(track.x()+4,track.y(),8,progress,4,0xff97a4e0,0xff586bca);
        ui.gradient(track.x(),cy-8,16,16,8,0xff333e77,0xff5f74dd);ui.border(track.x(),cy-8,16,16,8,3,0xff97a4e0);
        state.add(SLIDER,0,new UiRect(track.x()-4,track.y()-8,24,track.height()+16),true);
        return position;
    }
    private static final UiDialog.Frame MODAL=UiDialog.Frame.COMPACT;
    private UiRect dialog(float w,float h) {
        UiRect r=UiDialog.centered(layout.width(),layout.height(),w,h);state.dialog=r;
        UiDialog.surface(ui,r,UiDialog.DIALOG);return r;
    }
    private void latency(ServerData server,UiRect card,ServerGeolocation geo,float opacity) {
        var remote=server.resolvedIp==null?ServerGeolocation.Location.UNKNOWN:geo.get(server.resolvedIp);
        var local=geo.get("");String host=server.serverIP,where=remote.label(),population=plain(server.populationInfo);
        String country=local.country(),city=local.city(),ping=server.pingToServer>=0?server.pingToServer+"ms":server.pingToServer==-2?"Offline":"Pinging…";
        boolean remoteFlag=assets.flag(remote.countryCode())!=null,localFlag=assets.flag(local.countryCode())!=null;
        float hostWidth=ui.textWidth(host,SMALL),whereWidth=ui.textWidth(where,SMALL),populationWidth=ui.textWidth(population,SMALL);
        float countryWidth=ui.textWidth(country,SMALL),cityWidth=city.isBlank()?0:4+ui.textWidth(city,SMALL),pingWidth=ui.textWidth(ping,PING_TEXT);
        // Measured columns: the summary row (flag, city, population) and the inset connection row.
        float summaryWidth=(remoteFlag?16:0)+whereWidth+(population.isEmpty()?0:4+populationWidth);
        float rowWidth=10+12+(localFlag?11:0)+countryWidth+cityWidth+7+pingWidth+10,rowsWidth=rowWidth;
        float width=ServerListState.latencyWidth(layout.width(),Math.max(hostWidth,Math.max(summaryWidth,rowsWidth)));
        float hostLine=10,summaryHeight=12,rowsHeight=11+10,height=7+hostLine+3+summaryHeight+4+rowsHeight+7;
        // One shared shell; the card only lays out its measured content under the pointer.
        tooltip.draw(ui,card.x()+card.width()-13,card.y()+22,false,width,height,opacity,layout.width(),layout.height(),(u,x,y,w,h)->{
            String hostText=UiTooltip.fit(u,host,w-2*UiTooltip.PAD_X,SMALL);
            tiny(hostText,x+(w-u.textWidth(hostText,SMALL))/2,y+7+9,SMALL,0xb2ffffff);
            float summaryY=y+7+hostLine+3,sx=x+(w-summaryWidth)/2;
            if(remoteFlag){flag(remote.countryCode(),sx,summaryY,12);sx+=16;}
            tiny(where,sx,summaryY+10,SMALL,WHITE);sx+=whereWidth;
            if(!population.isEmpty())tiny(population,sx+4,summaryY+10,SMALL,WHITE);
            float rowsY=summaryY+summaryHeight+4,rowsX=x+(w-rowsWidth)/2;
            u.rect(rowsX,rowsY,rowsWidth,rowsHeight,4,0x59181825);
            float ix=rowsX+10,center=rowsY+rowsHeight/2;
            signal(ix,center-5,server.pingToServer,signalBars(server.pingToServer));ix+=12;
            if(localFlag){flag(local.countryCode(),ix,center-4.5f,9);ix+=11;}
            tiny(country,ix,rowsY+14,SMALL,WHITE);ix+=countryWidth;
            if(!city.isBlank()){tiny(city,ix+4,rowsY+14,SMALL,0xff4494fd);ix+=cityWidth;}
            u.text(ping,rowsX+rowsWidth-10-pingWidth,rowsY+14,PING_TEXT,latencyColor(server.pingToServer));
        });
    }
    private void input(GuiTextField field,UiRect r,int index) {
        UiDialog.field(ui,r,field.isFocused()||state.focus==state.controls.size());
        String text=field.getText();int cursor=Math.min(text.length(),field.getCursorPosition());float offset=Math.max(0,ui.textWidth(text.substring(0,cursor),UiDialog.INPUT)-r.width()+16);
        if(state.inputClick==index) {
            float point=state.inputClickX-r.x()-9+offset;int nearest=0;float previous=0;
            while(nearest<text.length()) {int next=text.offsetByCodePoints(nearest,1);float advance=ui.textWidth(text.substring(0,next),UiDialog.INPUT);if(point<(previous+advance)/2)break;nearest=next;previous=advance;}
            field.setCursorPosition(nearest);state.inputClick=-1;cursor=nearest;
        }
        ui.pushClip(r.x()+6,r.y()+3,r.width()-12,r.height()-6);
        int end=Math.min(text.length(),field.getSelectionEnd());
        if(field.isFocused()&&end!=cursor) {float left=ui.textWidth(text.substring(0,Math.min(cursor,end)),UiDialog.INPUT),right=ui.textWidth(text.substring(0,Math.max(cursor,end)),UiDialog.INPUT);ui.rect(r.x()+9-offset+left,r.y()+5,right-left,15,0,0x665c60aa);}
        ui.text(text,r.x()+9-offset,r.y()+17,UiDialog.INPUT,WHITE);
        if(field.isFocused()&&(now/500_000_000L)%2==0)ui.rect(r.x()+9-offset+ui.textWidth(text.substring(0,cursor),UiDialog.INPUT),r.y()+6,1,13,0,WHITE);
        ui.popClip();state.add(INPUT,index,r,true);
    }
    private void fieldButton(ServerListState.Action action,UiRect r,String value,boolean enabled) {
        UiDialog.field(ui,r,state.focus==state.controls.size());
        ui.text(fit(value,r.width()-25,LABEL),r.x()+8,r.y()+17,LABEL,enabled?WHITE:0xff77778c);
        if(enabled){ui.line(r.x()+r.width()-17,r.y()+10,r.x()+r.width()-13,r.y()+14,1.5f,MUTED);ui.line(r.x()+r.width()-13,r.y()+14,r.x()+r.width()-9,r.y()+10,1.5f,MUTED);}state.add(action,0,r,enabled);
    }
    private void valueButton(ServerListState.Action action,String label,float right,float y,boolean enabled) {
        float w=Math.min(69,ui.textWidth(label,BODY)+10);UiRect r=new UiRect(right-w,y,w,14);
        ui.rect(r.x(),y,w,14,5,0xff191927);centered(fit(label,w-8,BODY),r.x()+w/2,y+11,BODY,enabled?WHITE:0xff88859b);state.add(action,0,r,enabled);focusRing(r,5);
    }
    private void check(ServerListState.Action action,UiRect r,boolean on,boolean enabled) {
        ui.shadow(r.x(),r.y(),14,14,4,0,4,0,0,0x66000000);
        ui.rect(r.x(),r.y(),14,14,4,enabled?on?0xff5353af:0xff181825:0xff262533);
        if(enabled)ui.border(r.x(),r.y(),14,14,4,1,on?0xffaaa8ed:0xff8e8aa8);
        if(on){ui.line(r.x()+3,r.y()+7,r.x()+6,r.y()+10,1.5f,WHITE);ui.line(r.x()+6,r.y()+10,r.x()+11,r.y()+4,1.5f,WHITE);}
        state.add(action,0,r,enabled);focusRing(r,4);
    }
    private void button(ServerListState.Action action,UiRect r,String label,boolean enabled,UiDialog.Button chrome,TextEngine.Style style) {
        button(action,r,label,enabled,chrome,style,false);
    }
    private void button(ServerListState.Action action,UiRect r,String label,boolean enabled,UiDialog.Button chrome,TextEngine.Style style,boolean entry) {
        float hover=state.motion.value(action,enabled&&r.contains(mx,my)?1:0,100,false,now);
        if(entry)chrome=chrome.outlined(NAV_STROKE_TOP,NAV_STROKE_BOTTOM);
        if(!entry && state.modal!=Modal.NONE) {
            float availability=UiDialog.buttonAvailability(state.motion,action,enabled,now);
            UiDialog.footerButton(ui,r,chrome,label,UiDialog.BUTTON_TEXT,availability,hover,state.focus==state.controls.size());
            state.add(action,0,r,enabled);
            return;
        }
        UiDialog.button(ui,r,chrome,hover,state.focus==state.controls.size());
        if(!label.isEmpty()) {
            if(action==JOIN) {
                if(entry)ui.textShadow(label,r.x()+37,r.y()+24+ENTRY_SHADOW_OFFSET,style,ENTRY_SHADOW_SIGMA,ENTRY_SHADOW);
                ui.text(label,r.x()+37,r.y()+24,style,enabled?WHITE:0xff77778c);
            } else centered(label,r.x()+r.width()/2,r.y()+15,style,enabled?WHITE:0xff77778c);
        }
        state.add(action,0,r,enabled);
    }
    private void focusRing(UiRect r,float radius) { if(state.focus==state.controls.size()-1)UiDialog.highlight(ui,r,radius,1); }
    private void icon(String name,UiRect r,float opacity){icon(name,r,opacity,0,false);}
    private void icon(String name,UiRect r,float opacity,float rotation){icon(name,r,opacity,rotation,false);}
    /** The entry shadow follows the glyph's own coverage, not its transparent frame. */
    private void icon(String name,UiRect r,float opacity,float rotation,boolean shadow){
        var image=assets.icon(name);if(image==null)return;
        if(shadow)ui.imageShadow(image,r.x(),r.y(),r.width(),r.height(),ENTRY_SHADOW_SIGMA,0,ENTRY_SHADOW_OFFSET,UiMotion.alpha(ENTRY_SHADOW,opacity));
        ui.image(image,r.x(),r.y(),r.width(),r.height(),rotation,opacity);
    }
    private void flag(String code,float x,float y,float size){var image=assets.flag(code);if(image!=null)ui.image(image,x,y,size,size,0);}
    private static int signalBars(long ping){return ping<0?0:ping<100?4:ping<180?3:ping<250?2:1;}
    private void signal(float x,float y,long ping,float bars){for(int i=0;i<4;i++) {
        float h=(i+1)*2;ui.rect(x+i*2.4f,y+9-h,1.5f,h,.6f,0xff555268);
        float amount=Math.max(0,Math.min(1,bars-i));if(amount>0)ui.rect(x+i*2.4f,y+9-h*amount,1.5f,h*amount,.6f,UiMotion.alpha(latencyColor(ping),amount));
    }}
    private static int latencyColor(long ping){return ping<0?0xff8c899d:ping<100?0xff62ff62:ping<150?0xff9aff9a:ping<200?0xffffe49a:0xffff9a9a;}
    /** Design text shadow: radius 4, offset (0,1), 50% black. */
    private void tiny(String s,float x,float baseline,TextEngine.Style style,int color){ui.textShadow(s,x,baseline,style,2,0x80000000);ui.text(s,x,baseline,style,color);}
    private void centered(String s,float center,float baseline,TextEngine.Style style,int color){ui.text(s,center-ui.textWidth(s,style)/2,baseline,style,color);}
    private String fit(String s,float width,TextEngine.Style style){if(s==null)return "";if(ui.textWidth(s,style)<=width)return s;int end=s.length();while(end>0&&ui.textWidth(s.substring(0,end)+"…",style)>width)end=s.offsetByCodePoints(end,-1);return end==0?"":s.substring(0,end)+"…";}
    private List<String> wrap(String text,float width,TextEngine.Style style) {
        var lines=new java.util.ArrayList<String>();String remaining=text;
        while(!remaining.isEmpty()) {
            int end=remaining.length();while(end>0&&ui.textWidth(remaining.substring(0,end),style)>width)end=remaining.offsetByCodePoints(end,-1);
            if(end==0)end=remaining.offsetByCodePoints(0,1);
            if(end<remaining.length()){int space=remaining.lastIndexOf(' ',end);if(space>0)end=space;}
            lines.add(remaining.substring(0,end));remaining=remaining.substring(end).stripLeading();
        }
        return lines.isEmpty()?List.of(""):lines;
    }
    private void minecraftText(String value,float center,float baseline,TextEngine.Style style,int defaultColor,float opacity) {
        float width=minecraftRuns(value,0,baseline,style,defaultColor,false,1);
        minecraftRuns(value,center-width/2,baseline,style,defaultColor,true,opacity);
    }
    private float minecraftRuns(String value,float x,float baseline,TextEngine.Style style,int defaultColor,boolean draw,float opacity) {
        int color=defaultColor;boolean bold=false;StringBuilder run=new StringBuilder();int[] colors={0x000000,0x0000aa,0x00aa00,0x00aaaa,0xaa0000,0xaa00aa,0xffaa00,0xaaaaaa,0x555555,0x5555ff,0x55ff55,0x55ffff,0xff5555,0xff55ff,0xffff55,0xffffff};
        for(int i=0;i<Math.min(value.length(),1024);i++) {
            char c=value.charAt(i);
            if(c=='§'&&i+1<value.length()) {
                String text=run.toString();var f=bold?font(style.size(),700):style;if(draw)ui.text(text,x,baseline,f,UiMotion.alpha(color,opacity));x+=ui.textWidth(text,f);run.setLength(0);
                char code=Character.toLowerCase(value.charAt(++i));int index="0123456789abcdef".indexOf(code);
                if(index>=0){color=0xff000000|colors[index];bold=false;}else if(code=='l')bold=true;else if(code=='r'){color=defaultColor;bold=false;}
            } else run.append(c);
        }
        String tail=run.toString();var tailStyle=bold?font(style.size(),700):style;
        if(draw)ui.text(tail,x,baseline,tailStyle,UiMotion.alpha(color,opacity));
        return x+ui.textWidth(tail,tailStyle);
    }
    private static String plain(String s){return s==null?"":EnumChatFormatting.getTextWithoutFormattingCodes(s);}
    public static String protocolName(int id){return id==47?"1.8.9":ViaMCP.availableVersions().stream().filter(v->v.getVersion()==id).map(v->v.getName()).findFirst().orElse("1.8.9");}
    public static String brandName(String brand){return brand.equals("vanilla")?"Vanilla":brand.equals("fml,forge")?"Forge":brand;}
    private static String iconName(ServerListState.Action a){return switch(a){case DIRECT->"direct";case SINGLEPLAYER->"singleplayer";case ACCOUNTS->"accounts";default->a.name().toLowerCase(java.util.Locale.ROOT);};}
    private static String actionLabel(ServerListState.Action a){return switch(a){case DIRECT->"Direct Connect";case SINGLEPLAYER->"Singleplayer";case ACCOUNTS->"Account Manager";case EXIT->"Main Menu";default->a.name().charAt(0)+a.name().substring(1).toLowerCase(java.util.Locale.ROOT);};}
    static String updateName(String name){
        if(name.startsWith("1.7"))return "The Update that Changed the World";
        if(name.startsWith("1.8"))return "Bountiful Update";
        if(name.startsWith("1.9"))return "Combat Update";
        if(name.startsWith("1.10"))return "Frostburn Update";
        if(name.startsWith("1.11"))return "Exploration Update";
        if(name.startsWith("1.12"))return "World of Color Update";
        if(name.startsWith("1.13"))return "Update Aquatic";
        if(name.startsWith("1.14"))return "Village & Pillage";
        if(name.startsWith("1.15"))return "Buzzy Bees";
        if(name.startsWith("1.16"))return "Nether Update";
        if(name.startsWith("1.17"))return "Caves & Cliffs: Part I";
        if(name.startsWith("1.18"))return "Caves & Cliffs: Part II";
        if(name.startsWith("1.19"))return "The Wild Update";
        if(name.startsWith("1.20.5"))return "Armored Paws";
        if(name.startsWith("1.20.3"))return "Bats and Pots";
        if(name.startsWith("1.20"))return "Trails & Tales";
        if(name.startsWith("1.21.11"))return "Mounts of Mayhem";
        if(name.startsWith("1.21.9"))return "The Copper Age";
        if(name.startsWith("1.21.6"))return "Chase the Skies";
        if(name.startsWith("1.21.5"))return "Spring to Life";
        if(name.startsWith("1.21.4"))return "The Garden Awakens";
        if(name.startsWith("1.21.2"))return "Bundles of Bravery";
        if(name.startsWith("1.21"))return "Tricky Trials";
        if(name.startsWith("26.1"))return "Tiny Takeover";
        if(name.startsWith("26.2"))return "Chaos Cubed";
        if(name.startsWith("26.3"))return "Wilderness Bound";
        return "";
    }
}
