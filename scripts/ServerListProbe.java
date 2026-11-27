package myau;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import myau.network.server.ConnectionOptions;
import myau.network.server.ServerGeolocation;
import myau.platform.GlfwProbeContext;
import myau.render.serverlist.ServerListScene;
import myau.render.serverlist.ServerListState;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRenderer;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Fixed-framebuffer rendering only: no game launch, public-server join or external lookup. */
public final class ServerListProbe {
    private static float mouseX=-1,mouseY=-1;
    private static long renderTime=1_000_000_000L;
    public static void main(String[] args)throws Exception {
        Path output=Path.of(args.length==0?"target/server-list":args[0]);Files.createDirectories(output);
        Myau.initializeServices(Files.createTempDirectory("myau-server-list-probe-"),Runnable::run);
        try(var context=new GlfwProbeContext(1920,1080);var ui=new UiRenderer();var geo=new ServerGeolocation()) {
            OpenGlHelper.initializeTextures();ServerListState state=new ServerListState();state.motion.setMode(UiMotion.Mode.OFF);ServerListScene scene=new ServerListScene();
            ServerData online=new ServerData("Hypixel","mc.hypixel.net",false);online.serverMOTD="§aMOTD Line 1\n§6MOTD Line 2";online.pingToServer=80;online.populationInfo="2,649/5,000";
            ServerData error=new ServerData("Offline","example.invalid",false);error.serverMOTD="Can't connect to server";error.pingToServer=-2;
            ServerData pending=new ServerData("Pending","pending.invalid",false);pending.serverMOTD="Pinging…";pending.pingToServer=-1;
            BufferedImage favicon=new BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB);
            for(int y=0;y<64;y++)for(int x=0;x<64;x++)favicon.setRGB(x,y,y<32?0xffff6600:0xff00ccff);
            var iconBytes=new java.io.ByteArrayOutputStream();ImageIO.write(favicon,"png",iconBytes);String encoded=java.util.Base64.getEncoder().encodeToString(iconBytes.toByteArray());
            for(ServerData server:List.of(online,error,pending))server.setBase64EncodedIconData(encoded);
            GuiTextField[] fields=new GuiTextField[3];for(int i=0;i<3;i++){fields[i]=new GuiTextField(i,null,0,0,200,25);fields[i].setMaxStringLength(253);}fields[0].setText("rewound.cc");fields[1].setText("25565");fields[2].setText("Myau");
            state.selected=0;List<ServerData> entries=List.of(online,online,online,error,pending);
            for(int[] size:new int[][]{{854,480},{1708,960},{480,320}})render(ui,scene,state,geo,fields,entries,size[0],size[1],output.resolve("servers-"+size[0]+"x"+size[1]+".png"));
            var clippedEntries=List.of(online,online,online,online,online,online,error);
            state.scroll=48;mouseX=mouseY=-1;
            Path clippedNeutral=output.resolve("clipped-neutral.png"),clippedPointer=output.resolve("clipped-pointer.png");
            render(ui,scene,state,geo,fields,clippedEntries,1708,960,clippedNeutral);
            var clippedRow=state.row(state.layout(1708,960),6);
            mouseX=clippedRow.x()+10;mouseY=410;
            require(clippedRow.contains(mouseX,mouseY)&&!state.layout(1708,960).viewport().contains(mouseX,mouseY),"pointer is over clipped card behind toolbar");
            render(ui,scene,state,geo,fields,clippedEntries,1708,960,clippedPointer);
            BufferedImage clippedA=ImageIO.read(clippedNeutral.toFile()),clippedB=ImageIO.read(clippedPointer.toFile());
            for(int y=(int)clippedRow.y()*2;y<766;y++)for(int x=(int)clippedRow.x()*2;x<(int)(clippedRow.x()+clippedRow.width())*2;x++)
                require(clippedA.getRGB(x,y)==clippedB.getRGB(x,y),"clipped card does not hover behind toolbar");
            state.scroll=0;mouseX=mouseY=-1;
            state.useDefaults=false;state.anticheats.addAll(List.of("Watchdog","NCP"));
            for(var modal:List.of(ServerListState.Modal.DETAILS,ServerListState.Modal.DELETE,ServerListState.Modal.VERSION,ServerListState.Modal.BRAND)) {
                state.open(modal);render(ui,scene,state,geo,fields,entries,1708,960,output.resolve(modal.name().toLowerCase()+".png"));
            }
            state.open(ServerListState.Modal.DETAILS);
            Path unfocusedPort=output.resolve("port-unfocused.png"),focusedPort=output.resolve("port-focused.png");
            render(ui,scene,state,geo,fields,entries,1708,960,unfocusedPort);
            var port=state.controls.stream().filter(c->c.action()==ServerListState.Action.INPUT&&c.index()==1).findFirst().orElseThrow();
            int portIndex=state.controls.indexOf(port);
            fields[1].setFocused(true);
            render(ui,scene,state,geo,fields,entries,1708,960,focusedPort);
            BufferedImage beforePort=ImageIO.read(unfocusedPort.toFile()),afterPort=ImageIO.read(focusedPort.toFile());
            float portScale=1708/state.layout(1708,960).width();
            int changedPortPixels=0;
            for(int y=0;y<afterPort.getHeight();y++)for(int x=0;x<afterPort.getWidth();x++) {
                if(beforePort.getRGB(x,y)==afterPort.getRGB(x,y))continue;
                changedPortPixels++;
                require(port.bounds().contains((x+.5f)/portScale,(y+.5f)/portScale),"field focus cannot paint a detached outline");
            }
            require(changedPortPixels>0,"field focus is visible");
            state.focus=portIndex;
            Path keyboardPort=output.resolve("port-keyboard-focus.png");
            render(ui,scene,state,geo,fields,entries,1708,960,keyboardPort);
            BufferedImage keyboardPortImage=ImageIO.read(keyboardPort.toFile());
            for(int y=0;y<afterPort.getHeight();y++)for(int x=0;x<afterPort.getWidth();x++)
                require(afterPort.getRGB(x,y)==keyboardPortImage.getRGB(x,y),"field and keyboard focus share one outline");
            fields[1].setFocused(false);
            state.open(ServerListState.Modal.DELETE);mouseX=mouseY=-1;
            Path neutral=output.resolve("modal-pointer-neutral.png");render(ui,scene,state,geo,fields,entries,1708,960,neutral);
            var rowBehind=state.row(state.layout(1708,960),0);
            mouseX=rowBehind.x()+10;mouseY=rowBehind.y()+10;
            Path behind=output.resolve("modal-pointer-behind.png");render(ui,scene,state,geo,fields,entries,1708,960,behind);
            BufferedImage a=ImageIO.read(neutral.toFile()),b=ImageIO.read(behind.toFile());
            for(int y=0;y<a.getHeight();y++)for(int x=0;x<a.getWidth();x++)
                require(a.getRGB(x,y)==b.getRGB(x,y),"popup blocks background hover");
            mouseX=rowBehind.x()+rowBehind.width()-12;mouseY=rowBehind.y()+12;
            render(ui,scene,state,geo,fields,entries,1708,960,behind);b=ImageIO.read(behind.toFile());
            for(int y=0;y<a.getHeight();y++)for(int x=0;x<a.getWidth();x++)
                require(a.getRGB(x,y)==b.getRGB(x,y),"popup blocks ping hover");
            mouseX=mouseY=-1;
            state.motion.setMode(UiMotion.Mode.FULL);state.open(ServerListState.Modal.DELETE);
            Path fade=output.resolve("modal-fade.png");render(ui,scene,state,geo,fields,entries,1708,960,fade);
            int bright=ImageIO.read(fade.toFile()).getRGB(4,480)&255;
            renderTime+=60_000_000L;render(ui,scene,state,geo,fields,entries,1708,960,fade);
            int fadeMiddle=ImageIO.read(fade.toFile()).getRGB(4,480)&255;
            renderTime+=80_000_000L;render(ui,scene,state,geo,fields,entries,1708,960,fade);
            int dark=ImageIO.read(fade.toFile()).getRGB(4,480)&255;
            require(bright>fadeMiddle&&fadeMiddle>dark,"backdrop dims gradually on open");
            state.open(ServerListState.Modal.NONE);render(ui,scene,state,geo,fields,entries,1708,960,fade);
            renderTime+=60_000_000L;render(ui,scene,state,geo,fields,entries,1708,960,fade);
            int closing=ImageIO.read(fade.toFile()).getRGB(4,480)&255;
            renderTime+=80_000_000L;render(ui,scene,state,geo,fields,entries,1708,960,fade);
            int closed=ImageIO.read(fade.toFile()).getRGB(4,480)&255;
            require(dark<closing&&closing<closed,"backdrop fades out on close");
            state.motion.setMode(UiMotion.Mode.OFF);
            state.selectorIndex=2;state.open(ServerListState.Modal.BRAND);
            Path brandCentered=output.resolve("brand-centered.png");render(ui,scene,state,geo,fields,entries,1708,960,brandCentered);verifyBrandCenter(brandCentered,state);
            var versions=myau.network.ViaMCP.availableVersions();state.selectorIndex=versions.size()/2;state.open(ServerListState.Modal.VERSION);
            for(int[] size:new int[][]{{854,480},{1708,960},{480,320}}) {
                render(ui,scene,state,geo,fields,entries,size[0],size[1],output.resolve("version-expanded-"+size[0]+"x"+size[1]+".png"));
                require(state.controls.stream().filter(c->c.action()==ServerListState.Action.CHOICE&&!c.bounds().empty()).count()>=16,"expanded version list shows many entries");
            }
            state.selectorIndex=versions.size()-1;state.open(ServerListState.Modal.VERSION);
            render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("version-last.png"));
            require(state.controls.stream().anyMatch(c->c.action()==ServerListState.Action.CHOICE&&c.index()==versions.size()-1&&!c.bounds().empty()),"last version stays reachable");
            state.open(ServerListState.Modal.DETAILS);state.anticheatPopup=true;render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("anticheats.png"));
            state.open(ServerListState.Modal.NONE);
            seed(geo,"1.1.1.1",new ServerGeolocation.Location("1.1.1.1","US","United States","Chicago"));
            seed(geo,"",new ServerGeolocation.Location("203.0.113.24","CR","Costa Rica","San José"));
            online.resolvedIp="1.1.1.1";mouseX=544;mouseY=78;
            // The previous modal's fade still blocks hover on its first frame, so prime twice.
            render(ui,scene,state,geo,fields,entries,854,480,output.resolve("latency-tooltip-delay.png"));
            render(ui,scene,state,geo,fields,entries,854,480,output.resolve("latency-tooltip-dwell.png"));
            java.util.concurrent.CompletableFuture.allOf(
                    myau.render.ui.UiAssets.request("/assets/myau/serverlist/flags/US.png"),
                    myau.render.ui.UiAssets.request("/assets/myau/serverlist/flags/CR.png")).join();
            int uploads=ui.imageUploads();renderTime+=300_000_000L;
            render(ui,scene,state,geo,fields,entries,854,480,output.resolve("latency-tooltip.png"));
            require(ui.imageUploads()>=uploads+2,"both Twemoji country flags uploaded");
            require(Integer.parseInt(ui.stats().replaceAll(".*blur passes (\\d+).*","$1"))>0,
                    "masked backdrop blur ran behind the tooltip");
            verifySurfaces(output.resolve("servers-1708x960.png"));
            verifyStatusColors(output.resolve("servers-1708x960.png"),state);
            ServerData longMotd=new ServerData("Long MOTD","long.example",false);longMotd.pingToServer=80;longMotd.serverMOTD="UniversoCraft Network [1.8-26.3]\n§fChatea en: discord.universocraft.com";longMotd.setBase64EncodedIconData(encoded);
            render(ui,scene,state,geo,fields,List.of(longMotd),1708,960,output.resolve("dynamic-card.png"));
            var dynamic=state.row(state.layout(1708,960),0);require(dynamic.width()>250,"long MOTD expands the card");
            verifyMotdCenter(output.resolve("dynamic-card.png"),dynamic);
            var pingBounds=state.controls.stream().filter(c->c.action()==ServerListState.Action.PING).findFirst().orElseThrow().bounds();
            require(pingBounds.x()>dynamic.x()+dynamic.width()-32,"latency follows the expanded right edge");
            render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("statuses.png"));
            var offlinePing=state.controls.stream().filter(c->c.action()==ServerListState.Action.PING&&c.index()==3).findFirst().orElseThrow().bounds();
            mouseX=offlinePing.x()+9;mouseY=offlinePing.y()+9;error.serverIP="test-test-test-test";
            render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("offline-tooltip-delay.png"));
            renderTime+=300_000_000L;
            render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("offline-tooltip.png"));
            mouseX=544;mouseY=78;
            online.serverIP="kaizenmc.gg";online.populationInfo="121/2000";online.pingToServer=246;
            seed(geo,"1.1.1.1",new ServerGeolocation.Location("1.1.1.1","BR","Brazil","São Paulo"));
            render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("latency-costa-rica-delay.png"));
            renderTime+=300_000_000L;
            render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("latency-costa-rica.png"));
            seed(geo,"",new ServerGeolocation.Location("203.0.113.24","GS","South Georgia and the South Sandwich Islands",""));
            online.serverIP="a-long-server-address.".repeat(12)+"example";
            render(ui,scene,state,geo,fields,entries,480,320,output.resolve("latency-wrapped.png"));
            mouseX=mouseY=-1;
            state.motion.setMode(UiMotion.Mode.FULL);state.selectorIndex=0;state.open(ServerListState.Modal.BRAND);
            render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("slider-start.png"));
            state.selectorIndex=2;render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("slider-drag-start.png"));
            renderTime+=70_000_000L;render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("slider-middle.png"));
            require(Math.abs(state.selectorPosition(renderTime)-1)<.001,"slider interpolates between entries");
            renderTime+=70_000_000L;render(ui,scene,state,geo,fields,entries,1708,960,output.resolve("slider-end.png"));
            require(state.selectorPosition(renderTime)==2,"slider settles exactly on entry");
            state.open(ServerListState.Modal.NONE);
            render(ui,scene,state,geo,fields,entries,854,480,output.resolve("modal-close-start.png"));
            renderTime+=140_000_000L;render(ui,scene,state,geo,fields,entries,854,480,output.resolve("modal-close-end.png"));
            online.serverIP="kaizenmc.gg";mouseX=544;mouseY=78;
            render(ui,scene,state,geo,fields,entries,854,480,output.resolve("tooltip-fade-start.png"));
            renderTime+=255_000_000L;render(ui,scene,state,geo,fields,entries,854,480,output.resolve("tooltip-fade-dwell.png"));
            require(!scene.tooltip().settled(renderTime),"tooltip fades over elapsed time");
            renderTime+=70_000_000L;render(ui,scene,state,geo,fields,entries,854,480,output.resolve("tooltip-fade-middle.png"));
            renderTime+=70_000_000L;render(ui,scene,state,geo,fields,entries,854,480,output.resolve("tooltip-fade-end.png"));
            require(scene.tooltip().settled(renderTime),"tooltip fade settles");mouseX=mouseY=-1;
            var edit=state.controls.stream().filter(c->c.action()==ServerListState.Action.EDIT).reduce((first,second)->second).orElseThrow();
            mouseX=edit.bounds().x()+edit.bounds().width()/2;mouseY=edit.bounds().y()+edit.bounds().height()/2;
            renderTime+=40_000_000L;render(ui,scene,state,geo,fields,entries,854,480,output.resolve("toolbar-tooltip-delay.png"));
            require(scene.toolbarTooltip().alpha(ServerListState.Action.EDIT)<.001f,"toolbar callout waits for the dwell");
            renderTime+=300_000_000L;render(ui,scene,state,geo,fields,entries,854,480,output.resolve("toolbar-tooltip-dwell.png"));
            renderTime+=140_000_000L;render(ui,scene,state,geo,fields,entries,854,480,output.resolve("toolbar-tooltip.png"));
            require(scene.toolbarTooltip().alpha(ServerListState.Action.EDIT)>=.99f,"toolbar callout shows after the dwell");
            // Moving straight to another icon must not cut the shown callout short: it keeps fading
            // on its own clock while the new trigger waits out its dwell.
            var remove=state.controls.stream().filter(c->c.action()==ServerListState.Action.DELETE).reduce((first,second)->second).orElseThrow();
            mouseX=remove.bounds().x()+remove.bounds().width()/2;mouseY=remove.bounds().y()+remove.bounds().height()/2;
            renderTime+=40_000_000L;render(ui,scene,state,geo,fields,entries,854,480,output.resolve("toolbar-tooltip-switch.png"));
            require(scene.toolbarTooltip().alpha(ServerListState.Action.EDIT)>.5f,"previous callout keeps its own fade");
            require(scene.toolbarTooltip().alpha(ServerListState.Action.DELETE)<.001f,"next callout waits for its dwell");
            mouseX=mouseY=-1;
            state.motion.setMode(UiMotion.Mode.OFF);
            state.open(ServerListState.Modal.NONE);render(ui,scene,state,geo,fields,List.of(),854,480,output.resolve("empty.png"));
            ServerData changing=new ServerData("Changing","pending.example",false);changing.pingToServer=-1;changing.setBase64EncodedIconData(encoded);
            state.motion.setMode(UiMotion.Mode.FULL);renderTime=2_000_000_000L;
            render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-start.png"));
            float initial=state.row(state.layout(1708,960),0).width();
            changing.pingToServer=60;changing.serverMOTD="§bA much longer server message arriving after a ping\n§fThe updated second line";
            render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-change.png"));
            renderTime+=35_000_000L;render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-out.png"));
            float middle=state.row(state.layout(1708,960),0).width();require(middle>initial,"card width begins easing");
            renderTime+=35_000_000L;render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-swap.png"));
            renderTime+=50_000_000L;render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-in.png"));
            renderTime+=50_000_000L;render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-end.png"));
            var finalRow=state.row(state.layout(1708,960),0);require(finalRow.width()>middle,"card width settles beyond middle frame");
            require(state.rowAt(state.layout(1708,960),finalRow.x()+4,finalRow.y()+27,1)==0,"animated card's expanded edge remains clickable");
            changing.pingToServer=-2;changing.serverMOTD="Can't connect to server";
            render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-offline-start.png"));
            renderTime+=80_000_000L;render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-desaturating.png"));
            renderTime+=100_000_000L;render(ui,scene,state,geo,fields,List.of(changing),1708,960,output.resolve("card-motion-offline-end.png"));
            verifySaturation(ui);
            verifyGradientText(ui);
            require(ui.imageUploads()>10,"real local icons uploaded");require(GL11.glGetError()==0,"GL state remains clean");System.out.println("Server-list probe passed: "+GL11.glGetString(GL11.GL_RENDERER));
        }finally{Myau.shutdown();}
    }
    private static void render(UiRenderer ui,ServerListScene scene,ServerListState state,ServerGeolocation geo,GuiTextField[] fields,List<ServerData> entries,int w,int h,Path path)throws Exception {
        GL11.glClearColor(0,0,0,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);var layout=state.layout(w,h);
        ui.beginFrame(w,h,layout.width(),layout.height());try{scene.render(ui,state,layout,entries,ConnectionOptions.DEFAULT,geo,fields,mouseX,mouseY,renderTime);}finally{ui.endFrame();}
        ByteBuffer pixels=BufferUtils.createByteBuffer(w*h*4);GL11.glReadPixels(0,0,w,h,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){int i=((h-y-1)*w+x)*4;image.setRGB(x,y,0xff000000|(pixels.get(i)&255)<<16|(pixels.get(i+1)&255)<<8|pixels.get(i+2)&255);}
        ImageIO.write(image,"png",path.toFile());require(GL11.glGetError()==0,"GL error in "+path.getFileName());
        for(var c:state.controls)require(c.bounds().x()>=0&&c.bounds().y()>=0&&c.bounds().x()+c.bounds().width()<=layout.width()+1&&c.bounds().y()+c.bounds().height()<=layout.height()+1,"control remains inside viewport: "+c.action());
    }
    private static void verifySurfaces(Path capture)throws Exception {
        BufferedImage image=ImageIO.read(capture.toFile());
        int panelCorner=image.getRGB(1372,140)&0xffffff,panelCenter=image.getRGB(1400,142)&0xffffff;
        require(panelCorner!=panelCenter,"panel top corners remain rounded under its header");
        int top=image.getRGB(780,140)&255,bottom=image.getRGB(780,246)&255;
        require(bottom>top+20,"selected card border retains its purple gradient");
        int blueLeft=image.getRGB(1380,179)&255,blueRight=image.getRGB(1650,179)&255;
        int redLeft=image.getRGB(1380,179)>>16&255,redRight=image.getRGB(1650,179)>>16&255;
        require(blueLeft>220&&blueRight>220&&Math.abs(redLeft-redRight)>3,"panel accent retains its horizontal gradient");
    }
    private static void verifyBrandCenter(Path capture,ServerListState state)throws Exception {
        BufferedImage image=ImageIO.read(capture.toFile());
        var row=state.controls.stream().filter(c->c.action()==ServerListState.Action.CHOICE&&c.index()==2).findFirst().orElseThrow().bounds();
        int left=image.getWidth(),right=-1,top=image.getHeight(),bottom=-1;
        for(int y=(int)(row.y()*2);y<(row.y()+row.height())*2;y++)for(int x=(int)(row.x()*2);x<(row.x()+row.width())*2;x++) {
            int rgb=image.getRGB(x,y);if((rgb>>16&255)<190||(rgb>>8&255)<190||(rgb&255)<190)continue;
            left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
        }
        require(right>=left&&Math.abs((left+right)/2f-(row.x()+row.width()/2)*2)<3,"brand text horizontally centered");
        require(Math.abs((top+bottom)/2f-(row.y()+row.height()/2)*2)<3,"brand text vertically centered");
    }
    private static void verifyStatusColors(Path capture,ServerListState state)throws Exception {
        BufferedImage image=ImageIO.read(capture.toFile());
        var layout=state.layout(image.getWidth(),image.getHeight());var a=state.row(layout,0);var b=state.row(layout,3);var c=state.row(layout,4);
        int color=image.getRGB((int)((a.x()+10)*2),(int)((a.y()+10)*2)),offline=image.getRGB((int)((b.x()+10)*2),(int)((b.y()+10)*2)),pending=image.getRGB((int)((c.x()+10)*2),(int)((c.y()+10)*2));
        require((color>>16&255)!=(color>>8&255),"online favicon retains color");
        for(int gray:new int[]{offline,pending})require((gray>>16&255)==(gray>>8&255)&&(gray>>8&255)==(gray&255),"unavailable/pending favicon fully desaturated");
        boolean red=false;for(int y=(int)((b.y()+8)*2);y<(b.y()+18)*2;y++)for(int x=(int)((b.x()+b.width()-18)*2);x<(b.x()+b.width()-8)*2;x++) {
            int pixel=image.getRGB(x,y);if((pixel>>16&255)>230&&Math.abs((pixel>>8&255)-66)<4&&Math.abs((pixel&255)-66)<4)red=true;
        }
        require(red,"unavailable icon renders FF4242");
    }
    private static void verifyMotdCenter(Path capture,myau.render.ui.UiRect row)throws Exception {
        BufferedImage image=ImageIO.read(capture.toFile());int left=image.getWidth(),right=-1,top=image.getHeight(),bottom=-1;
        for(int y=(int)((row.y()+8)*2);y<(row.y()+46)*2;y++)for(int x=(int)((row.x()+64)*2);x<(row.x()+row.width()-64)*2;x++) {
            int rgb=image.getRGB(x,y);if((rgb>>16&255)<190||(rgb>>8&255)<190||(rgb&255)<190)continue;
            left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
        }
        require(right>=left&&Math.abs((left+right)/2f-(row.x()+row.width()/2)*2)<3,"MOTD horizontally centered on the whole card");
        require(Math.abs((top+bottom)/2f-(row.y()+27)*2)<3,"MOTD block vertically centered");
    }
    private static void verifyGradientText(UiRenderer ui) {
        var style=new myau.render.font.TextEngine.Style("sn-pro",50,java.util.Map.of("wght",800f));
        ui.beginFrame(854,480,854,480);
        try{ui.rect(0,0,854,480,0,0xff000000);ui.textGradient("H",40,85,style,0xffff0000,0xff0000ff);}finally{ui.endFrame();}
        ByteBuffer pixels=BufferUtils.createByteBuffer(854*480*4);GL11.glReadPixels(0,0,854,480,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        long upper=0,lower=0;int upperCount=0,lowerCount=0;
        for(int y=30;y<85;y++)for(int x=35;x<100;x++) {
            int i=((479-y)*854+x)*4,red=pixels.get(i)&255,blue=pixels.get(i+2)&255;
            if(red+blue<200)continue;
            if(y<60){upper+=red-blue;upperCount++;}else{lower+=red-blue;lowerCount++;}
        }
        require(upperCount>0&&lowerCount>0&&upper/(float)upperCount>lower/(float)lowerCount+80,"text gradient follows shaped glyph coverage");
        int uploads=ui.maskUploads();ui.beginFrame(854,480,854,480);try{ui.text("H",40,85,style,0xffffffff);}finally{ui.endFrame();}
        require(ui.maskUploads()==uploads,"flat and gradient text share the same cached glyph mask");
    }
    private static void verifySaturation(UiRenderer ui) {
        BufferedImage image=new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB);image.setRGB(0,0,0x80ff0000);int uploads=ui.imageUploads();
        ui.beginFrame(854,480,854,480);
        try {
            ui.rect(0,0,854,480,0,0xffffffff);
            for(int i=0;i<3;i++)ui.image(image,10+i*30,10,20,20,0,1,i*.5f);
        }finally{ui.endFrame();}
        require(ui.imageUploads()==uploads+1,"saturation levels share one cached image");
        ByteBuffer pixels=BufferUtils.createByteBuffer(854*480*4);GL11.glReadPixels(0,0,854,480,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        int[] red=new int[3],green=new int[3];for(int i=0;i<3;i++){int at=((479-20)*854+20+i*30)*4;red[i]=pixels.get(at)&255;green[i]=pixels.get(at+1)&255;}
        require(Math.abs(red[0]-154)<=3&&Math.abs(red[0]-green[0])<=1,"grayscale preserves source alpha over white");
        require(red[0]<red[1]&&red[1]<red[2]&&green[0]>green[1]&&green[1]>green[2],"saturation smoothly restores color");
        require(Math.abs(red[2]-255)<=1&&Math.abs(green[2]-127)<=2,"full saturation preserves original premultiplied color");
    }
    private static void seed(ServerGeolocation geo,String key,ServerGeolocation.Location location)throws Exception {
        var field=ServerGeolocation.class.getDeclaredField("cache");field.setAccessible(true);
        Class<?> cached=Class.forName("myau.network.server.ServerGeolocation$Cached");var constructor=cached.getDeclaredConstructor(ServerGeolocation.Location.class,long.class);constructor.setAccessible(true);
        ((java.util.Map)field.get(geo)).put(key,constructor.newInstance(location,Long.MAX_VALUE));
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
