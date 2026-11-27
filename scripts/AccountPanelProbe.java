package myau.render.accounts;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import myau.accounts.Account;
import myau.accounts.AccountException;
import myau.accounts.AccountService;
import myau.accounts.AccountType;
import myau.accounts.MicrosoftAccounts;
import myau.platform.GlfwProbeContext;
import myau.render.accounts.AccountPanelScene;
import myau.render.accounts.AccountPanelState;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRenderer;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Fixed-framebuffer captures of the account panel and its dialogs; no game launch or network. */
public final class AccountPanelProbe {
    private static float mouseX = -1, mouseY = -1;
    private static long renderTime = 5_000_000_000L;

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length == 0 ? "target/accounts" : args[0]);
        Files.createDirectories(output);
        Path directory = Files.createTempDirectory("myau-account-probe-");
        Path skins = directory.resolve("skins");
        Files.createDirectories(skins);
        List<Path> skinFiles = sampleSkins(directory, skins);
        Path accountsFile = directory.resolve("accounts.json");
        long now = System.currentTimeMillis();
        Files.writeString(accountsFile, sampleAccounts(now, skinFiles.get(0)), StandardCharsets.UTF_8);
        FakeMicrosoft fake = new FakeMicrosoft();
        net.minecraft.util.Session[] session = new net.minecraft.util.Session[1];
        AccountService service = new AccountService(accountsFile, fake, new myau.accounts.MemoryMinecraftTokenStore(),
                Runnable::run, AccountService.inline(), new AccountService.Sessions() {
                    public net.minecraft.util.Session current() { return session[0]; }
                    public void set(net.minecraft.util.Session value) { session[0] = value; }
                });
        List<Account> loaded = service.accounts(AccountType.MICROSOFT);
        service.select(loaded.get(0));
        service.tick(System.currentTimeMillis() + 2100);
        service.tick(System.currentTimeMillis() + 2100);

        try (var context = new GlfwProbeContext(1920, 1080); var ui = new UiRenderer()) {
            OpenGlHelper.initializeTextures();
            AccountPanelState state = new AccountPanelState();
            state.motion.setMode(UiMotion.Mode.OFF);
            BufferedImage headSkin = ImageIO.read(AccountPanelProbe.class.getResourceAsStream("/assets/minecraft/textures/entity/steve.png"));
            AccountPanelScene scene = new AccountPanelScene(new AccountAssets(name -> headSkin, () -> headSkin));
            GuiTextField[] fields = new GuiTextField[5];
            for (int i = 0; i < fields.length; i++) {
                fields[i] = new GuiTextField(i, null, 0, 0, 205, 25);
                fields[i].setMaxStringLength(i <= 1 ? 4096 : 16);
            }
            state.openPanel();
            state.motion.reset("slide", 1);

            for (int[] size : new int[][]{{854, 480}, {1708, 960}}) {
                render(ui, scene, state, service, fields, size[0], size[1],
                        output.resolve("panel-" + size[0] + "x" + size[1] + ".png"));
            }
            if (service.loginState(loaded.get(0)).status() != AccountService.LoginStatus.READY
                    || service.loginState(loaded.get(3)).status() != AccountService.LoginStatus.FAILED
                    || service.loginState(loaded.get(4)).status() != AccountService.LoginStatus.LOGGING)
                throw new AssertionError("Expected ready, failed and loading fixtures");
            if (state.controls.stream().anyMatch(c -> c.action() == AccountPanelState.Action.LOGIN && c.index() == 4 && c.enabled()))
                throw new AssertionError("Loading accounts must not have a clickable login action");
            mouseX = 220; mouseY = 260;
            render(ui, scene, state, service, fields, 1708, 960, output.resolve("panel-error-tooltip-delay.png"));
            renderTime += 300_000_000L;
            render(ui, scene, state, service, fields, 1708, 960, output.resolve("panel-error-tooltip.png"));
            // Export sits near the panel's right edge, so its callout must escape the panel clip.
            mouseX = 255; mouseY = 382;
            render(ui, scene, state, service, fields, 1708, 960, output.resolve("panel-action-tooltip-delay.png"));
            renderTime += 300_000_000L;
            render(ui, scene, state, service, fields, 1708, 960, output.resolve("panel-action-tooltip.png"));
            mouseX = mouseY = -1;
            state.filter = 1;
            render(ui, scene, state, service, fields, 854, 480, output.resolve("panel-offline.png"));
            service.login(service.accounts(AccountType.OFFLINE).getFirst());
            render(ui, scene, state, service, fields, 854, 480, output.resolve("panel-offline-active.png"));
            if (state.controls.stream().anyMatch(c -> c.action() == AccountPanelState.Action.LOGIN && c.enabled()))
                throw new AssertionError("Active offline account must hide Login");
            state.filter = 0;
            service.login(loaded.get(0));
            service.select(loaded.get(2));
            render(ui, scene, state, service, fields, 1708, 960, output.resolve("panel-active.png"));
            if (state.controls.stream().anyMatch(c -> c.action() == AccountPanelState.Action.LOGIN && c.index() == 0 && c.enabled())
                    || state.controls.stream().noneMatch(c -> c.action() == AccountPanelState.Action.LOGIN && c.index() == 2 && c.enabled()))
                throw new AssertionError("Only the active session must hide Login, regardless of row selection");
            service.select(loaded.get(0));
            state.scroll = 24;
            render(ui, scene, state, service, fields, 854, 480, output.resolve("panel-scrolled.png"));
            state.scroll = 0;


            capture(ui, scene, state, service, fields, AccountPanelState.Modal.METHOD, "method", output);
            fields[0].setText("eyJra...");
            fields[1].setText("M.XXX_XXX.X.X.MsaArtifacts");
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.TOKEN, "token", output);
            checkButtonAvailability(ui,scene,state,service,fields,output,AccountPanelState.Action.TOKEN_LOGIN,0,"eyJra...");

            capture(ui, scene, state, service, fields, AccountPanelState.Modal.REFRESH, "refresh", output);
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.OAUTH, "oauth", output);
            state.oauthUrl = "https://login.live.com/oauth20_authorize.srf?client_id=42a60a84-599d-44b2-a7c6-b00cdef1d6a2"
                    + "&response_type=code&redirect_uri=http%3A%2F%2Flocalhost%3A25575%2Fcallback"
                    + "&scope=XboxLive.signin%20XboxLive.offline_access&state=01234567-89ab-cdef-0123-456789abcdef&prompt=select_account";
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.OAUTH, "oauth-link", output);
            BufferedImage qrCapture = ImageIO.read(output.resolve("oauth-link.png").toFile());
            int qrX = 726, qrY = 360, qrSize = 256;
            if ((qrCapture.getRGB(qrX, qrY) & 0xffffff) == 0xffffff)
                throw new AssertionError("QR image must respect its rounded clip");
            int[] qrPixels = qrCapture.getRGB(qrX, qrY, qrSize, qrSize, null, 0, qrSize);
            String decoded = new com.google.zxing.qrcode.QRCodeReader().decode(new com.google.zxing.BinaryBitmap(
                    new com.google.zxing.common.HybridBinarizer(new com.google.zxing.RGBLuminanceSource(qrSize, qrSize, qrPixels)))).getText();
            if (!state.oauthUrl.equals(decoded)) throw new AssertionError("Rendered dense QR must remain scannable");
            state.oauthUrl = "";
            state.motion.setMode(UiMotion.Mode.FULL);
            state.progress.begin(AccountLoginProgress.Method.OAUTH, renderTime);
            renderTime += 200_000_000L;
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.PROGRESS, "progress-one", output);
            if (state.controls.stream().anyMatch(c -> c.action() == AccountPanelState.Action.PROGRESS_FINISH))
                throw new AssertionError("Finish must not exist while login is running");
            state.motion.setMode(UiMotion.Mode.FULL);
            renderTime += 200_000_000L;
            state.progress.advance(MicrosoftAccounts.Stage.MICROSOFT, renderTime);
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.PROGRESS, "progress-two-start", output);
            renderTime += 90_000_000L;
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.PROGRESS, "progress-two-middle", output);
            renderTime = (renderTime / 2_000_000_000L + 1) * 2_000_000_000L + 1_000_000_000L;
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.PROGRESS, "progress", output);
            float highlight = highlightCenter(output.resolve("progress.png"), state.dialog, 1);
            renderTime += 200_000_000L;
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.PROGRESS, "progress-shimmer-next", output);
            if (highlightCenter(output.resolve("progress-shimmer-next.png"), state.dialog, 1) <= highlight + 8)
                throw new AssertionError("Active text highlight must move smoothly across the line");
            for (var stage : List.of(MicrosoftAccounts.Stage.XBOX, MicrosoftAccounts.Stage.XSTS,
                    MicrosoftAccounts.Stage.MINECRAFT, MicrosoftAccounts.Stage.PROFILE, MicrosoftAccounts.Stage.FINISHED))
                state.progress.advance(stage, renderTime);
            renderTime += 2_000_000_000L;
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.PROGRESS, "progress-success", output);
            if (state.controls.stream().noneMatch(c -> c.action() == AccountPanelState.Action.PROGRESS_FINISH)
                    || state.controls.stream().anyMatch(c -> c.action() == AccountPanelState.Action.PROGRESS_CANCEL))
                throw new AssertionError("Successful login must show only Finish");
            state.motion.setMode(UiMotion.Mode.OFF);
            state.progress.begin(AccountLoginProgress.Method.ACCESS, renderTime);
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.PROGRESS, "progress-access", output);
            state.progress.begin(AccountLoginProgress.Method.REFRESH, renderTime);
            state.progress.advance(MicrosoftAccounts.Stage.XBOX, renderTime);
            state.progress.fail("Invalid Microsoft refresh token");
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.PROGRESS, "progress-error", output);
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.DELETE, "delete", output);
            checkModalButtonHover(ui,scene,state,service,fields,output,AccountPanelState.Action.DELETE_CONFIRM);
            fields[2].setText("gaysoftpaws");
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.RENAME, "rename", output);
            checkModalButtonHover(ui,scene,state,service,fields,output,AccountPanelState.Action.RENAME_CHANGE);
            checkButtonAvailability(ui,scene,state,service,fields,output,AccountPanelState.Action.RENAME_CHANGE,2,"SullensTest");
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.EXPORT, "export", output);
            fields[3].setText("SullensCR");
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.OFFLINE_CUSTOM, "offline-custom", output);
            fields[3].setText("Ab_kfj_5i2n");
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.OFFLINE_RANDOM, "offline-random", output);

            scene.skins().scan(skins);
            state.skinSelected = 2;
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.SKINS, "skins", output);
            scene.skins().scan(directory.resolve("missing"));
            state.skinSelected = -1;
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.SKINS, "skins-empty", output);

            scene.skins().scan(skins);
            state.skinSource = 3;
            state.skinSelected = 0;
            mouseX = 420;
            mouseY = 600;
            capture(ui, scene, state, service, fields, AccountPanelState.Modal.SKINS, "skins-hover", output);
            mouseX = mouseY = -1;
            state.skinSource = 1;

            StringBuilder geometry = new StringBuilder();
            for (var control : state.controls) {
                geometry.append(control.action()).append(' ').append(control.index()).append(' ')
                        .append(control.bounds().x()).append(',').append(control.bounds().y()).append(' ')
                        .append(control.bounds().width()).append('x').append(control.bounds().height())
                        .append(' ').append(control.enabled()).append('\n');
            }
            Files.writeString(output.resolve("controls.txt"), geometry.toString(), StandardCharsets.UTF_8);
            checkModalMotion(ui,scene,state,service,fields,output);
            scene.close(); service.close();
            System.out.println("Account probe passed: " + GL11.glGetString(GL11.GL_RENDERER));
        }
    }

    private static float highlightCenter(Path path, myau.render.ui.UiRect dialog, int row) throws Exception {
        BufferedImage image = ImageIO.read(path.toFile());
        int left = Math.round((dialog.x() + 28) * 2), top = Math.round((dialog.y() + 56 + row * 20) * 2);
        long sum = 0; int count = 0;
        for (int y = top; y < top + 24; y++) for (int x = left; x < left + 316; x++) {
            int c = image.getRGB(x, y);
            if ((c >> 16 & 255) > 230 && (c >> 8 & 255) > 230 && (c & 255) > 230) { sum += x; count++; }
        }
        if (count < 4) throw new AssertionError("Active step must contain a full-white text highlight");
        return sum / (float) count;
    }

    private static void checkModalButtonHover(UiRenderer ui, AccountPanelScene scene, AccountPanelState state,
            AccountService service, GuiTextField[] fields, Path output, AccountPanelState.Action action) throws Exception {
        state.motion.setMode(UiMotion.Mode.FULL);
        var button=state.controls.stream().filter(c->c.action()==action).findFirst().orElseThrow();
        var r=button.bounds();String name=action.name().toLowerCase();
        Path normal=output.resolve(name+"-normal.png"),middle=output.resolve(name+"-hover-middle.png"),hovered=output.resolve(name+"-hover.png");
        mouseX=mouseY=-1;render(ui,scene,state,service,fields,1708,960,normal);
        mouseX=r.x()+r.width()/2;mouseY=r.y()+r.height()/2;
        render(ui,scene,state,service,fields,1708,960,middle);
        renderTime+=50_000_000L;render(ui,scene,state,service,fields,1708,960,middle);
        renderTime+=50_000_000L;render(ui,scene,state,service,fields,1708,960,hovered);
        int px=Math.round((r.x()+r.width()/2)*2),py=Math.round((r.y()+.5f)*2);
        int[] brightness=new int[3];Path[] paths={normal,middle,hovered};
        for(int i=0;i<paths.length;i++) {
            int pixel=ImageIO.read(paths[i].toFile()).getRGB(px,py);
            brightness[i]=((pixel>>>16)&255)+((pixel>>>8)&255)+(pixel&255);
        }
        if(!(brightness[0]<brightness[1] && brightness[1]<brightness[2]))
            throw new AssertionError("Modal hover outline must fade through an intermediate state: "+action);
        if(state.hit(mouseX,mouseY).action()!=action)throw new AssertionError("Modal button owns its hover and hit bounds");
        mouseX=mouseY=-1;state.motion.setMode(UiMotion.Mode.OFF);
    }

    private static void checkButtonAvailability(UiRenderer ui, AccountPanelScene scene, AccountPanelState state,
            AccountService service, GuiTextField[] fields, Path output, AccountPanelState.Action action,
            int fieldIndex, String validText) throws Exception {
        output=output.resolve(action.name().toLowerCase());Files.createDirectories(output);
        state.motion.setMode(UiMotion.Mode.FULL);
        fields[fieldIndex].setText("");
        Path disabled=output.resolve("button-disabled.png"),middle=output.resolve("button-enabling.png"),enabled=output.resolve("button-enabled.png");
        render(ui,scene,state,service,fields,1708,960,disabled);
        renderTime+=100_000_000L;
        render(ui,scene,state,service,fields,1708,960,disabled);
        var button=state.controls.stream().filter(c->c.action()==action).findFirst().orElseThrow();
        if(button.enabled())throw new AssertionError("Empty field disables its modal action immediately");
        var bounds=button.bounds();
        if(state.hit(bounds.x()+bounds.width()/2,bounds.y()+bounds.height()/2)!=null)
            throw new AssertionError("Disabled modal action cannot receive a click");
        fields[fieldIndex].setText(validText);
        render(ui,scene,state,service,fields,1708,960,middle);
        if(state.controls.stream().noneMatch(c->c.action()==action&&c.enabled()))
            throw new AssertionError("Modal action enables before its appearance finishes transitioning");
        renderTime+=50_000_000L;
        render(ui,scene,state,service,fields,1708,960,middle);
        renderTime+=50_000_000L;
        render(ui,scene,state,service,fields,1708,960,enabled);
        int low=buttonBlue(disabled,bounds),mid=buttonBlue(middle,bounds),high=buttonBlue(enabled,bounds);
        if(!(low<mid && mid<high))throw new AssertionError("Button fill must blend through an intermediate color");
        fields[fieldIndex].setText("");
        Path disabling=output.resolve("button-disabling.png");
        render(ui,scene,state,service,fields,1708,960,disabling);
        if(state.controls.stream().anyMatch(c->c.action()==action&&c.enabled()))
            throw new AssertionError("Modal action disables before its appearance finishes transitioning");
        if(state.hit(bounds.x()+bounds.width()/2,bounds.y()+bounds.height()/2)!=null)
            throw new AssertionError("Fading-out modal action cannot receive a click");
        if(Math.abs(high-buttonBlue(disabling,bounds))>1)throw new AssertionError("Disabling cannot snap the appearance");
        renderTime+=50_000_000L;
        render(ui,scene,state,service,fields,1708,960,disabling);
        int reversed=buttonBlue(disabling,bounds);
        fields[fieldIndex].setText(validText);
        Path reversal=output.resolve("button-reversal.png");
        render(ui,scene,state,service,fields,1708,960,reversal);
        if(Math.abs(reversed-buttonBlue(reversal,bounds))>1)throw new AssertionError("Rapid reversal must preserve the visible color");
        state.motion.setMode(UiMotion.Mode.OFF);
    }
    private static int buttonBlue(Path capture, myau.render.ui.UiRect bounds) throws Exception {
        return ImageIO.read(capture.toFile()).getRGB(Math.round((bounds.x()+bounds.width()/2)*2),
                Math.round((bounds.y()+bounds.height()-5)*2))&255;
    }

    private static void checkModalMotion(UiRenderer ui,AccountPanelScene scene,AccountPanelState state,
                                        AccountService service,GuiTextField[] fields,Path output) throws Exception {
        state.motion.setMode(UiMotion.Mode.FULL);state.setModal(AccountPanelState.Modal.DELETE);
        long start=renderTime;
        for(int ms:new int[]{0,45,90,135,180}) {
            renderTime=start+ms*1_000_000L;
            render(ui,scene,state,service,fields,1708,960,output.resolve("modal-open-"+ms+".png"));
            if (ms == 0 && Math.abs(.90f-state.dialogScale)>.0001f)
                throw new AssertionError("Modal opens at 90% size");
        }
        state.setModal(AccountPanelState.Modal.NONE);start=renderTime;
        for(int ms:new int[]{0,35,70,105,140}) {
            renderTime=start+ms*1_000_000L;
            render(ui,scene,state,service,fields,1708,960,output.resolve("modal-close-"+ms+".png"));
            if (ms == 70 && Math.abs(1.075f-state.dialogScale)>.0001f)
                throw new AssertionError("Modal grows with ease-out during closing");
        }
        if(state.fading!=AccountPanelState.Modal.NONE)throw new AssertionError("Closed modal is released after 140 ms");
        state.motion.setMode(UiMotion.Mode.OFF);
    }

    private static void capture(UiRenderer ui, AccountPanelScene scene, AccountPanelState state, AccountService service,
                                GuiTextField[] fields, AccountPanelState.Modal modal, String name, Path output) throws Exception {
        state.setModal(modal);
        myau.render.ui.UiDialog.resetAnimation(state.motion, "dialog", true);
        render(ui, scene, state, service, fields, 1708, 960, output.resolve(name + ".png"));
    }

    private static void render(UiRenderer ui, AccountPanelScene scene, AccountPanelState state, AccountService service,
                               GuiTextField[] fields, int w, int h, Path path) throws Exception {
        GL11.glClearColor(0, 0, 0, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        float scale = h / 480f;
        float logicalWidth = w / scale, logicalHeight = h / scale;
        ui.beginFrame(w, h, logicalWidth, logicalHeight);
        try {
            ui.gradient(0, 0, logicalWidth, logicalHeight, 0, 0xff1c1c33, 0xff0f0f1b);
            ui.rect(0, 0, logicalWidth, 46, 0, 0xff29254c);
            ui.shadow(0, 46, logicalWidth, 20, 0, 0, 20, 0, 10, 0x4a000000);
            for (int i = 0; i < 3; i++) {
                ui.gradient(logicalWidth / 2f - 210, 70 + i * 58, 420, 54, 4, 0xff19192c, 0xff11111a);
            }
            ui.rect(0, logicalHeight - 73, logicalWidth, 73, 0, 0xff1c1c33);
            var shown=state.modal!=AccountPanelState.Modal.NONE?state.modal:state.fading;
            scene.render(ui, state, logicalWidth, logicalHeight, service, fields, mouseX, mouseY, renderTime);
            verifyActionGeometry(ui,state,logicalWidth,logicalHeight,shown);
        } finally {
            ui.endFrame();
        }
        ByteBuffer pixels = BufferUtils.createByteBuffer(w * h * 4);
        GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = ((h - y - 1) * w + x) * 4;
            image.setRGB(x, y, 0xff000000 | (pixels.get(i) & 255) << 16 | (pixels.get(i + 1) & 255) << 8 | (pixels.get(i + 2) & 255));
        }
        ImageIO.write(image, "png", path.toFile());
        if (GL11.glGetError() != 0) throw new IllegalStateException("GL error in " + path.getFileName());
    }

    private static void verifyActionGeometry(UiRenderer ui, AccountPanelState state, float width, float height,AccountPanelState.Modal shown) {
        if(shown==AccountPanelState.Modal.METHOD) {
            var last=state.controls.stream().filter(c->c.action()==AccountPanelState.Action.OFFLINE_RANDOM).findFirst().orElseThrow().bounds();
            var cancel=state.controls.stream().filter(c->c.action()==AccountPanelState.Action.CANCEL).findFirst().orElseThrow().bounds();
            if(cancel.y()-last.y()-last.height()<16)
                throw new AssertionError("Add Account footer leaves a gap after its choices");
        }
        var actions=state.controls.stream().filter(c->switch(c.action()) {
            case CARD,TAB,SKIN_TILE,INPUT,SCROLL -> false;
            default -> true;
        }).toList();
        for(int i=0;i<actions.size();i++) {
            var c=actions.get(i);var r=c.bounds();
            boolean methodChoice=switch(c.action()) {
                case METHOD_ACCESS,METHOD_REFRESH,METHOD_OAUTH,OFFLINE_NAME,OFFLINE_RANDOM -> true;
                default -> false;
            };
            if(r.height()!=(methodChoice?40:myau.render.ui.UiDialog.BUTTON_HEIGHT))
                throw new AssertionError("Action height: "+c.action());
            if(methodChoice && (Math.abs(r.width()-myau.render.ui.UiDialog.Frame.COMPACT.contentWidth(state.dialog))>.01f
                    || Math.abs(r.x()-state.dialog.x()-myau.render.ui.UiDialog.Frame.COMPACT.padding())>.01f))
                throw new AssertionError("Login-method choice fills its original row: "+c.action());
            if(r.x()<0 || r.y()<0 || r.x()+r.width()>width || r.y()+r.height()>height)
                throw new AssertionError("Action remains inside viewport: "+c.action());
            if(c.enabled() && state.hit(r.x()+r.width()/2,r.y()+r.height()/2)!=c)
                throw new AssertionError("Action owns its visible hit bounds: "+c.action());
            String label=switch(c.action()) {
                case METHOD_ACCESS -> "Access Token";case METHOD_REFRESH -> "Refresh Token";
                case METHOD_OAUTH -> "Microsoft OAuth Login";case OFFLINE_NAME -> "Username";
                case OFFLINE_RANDOM -> "Random Username";case OFFLINE_GENERATE -> "RandomCharacters";
                default -> null;
            };
            if(label!=null && !methodChoice && Math.abs(r.width()-myau.render.ui.UiDialog.actionWidth(ui,label,true))>.01f)
                throw new AssertionError("Icon and text action hugs its content: "+c.action());
            String footerLabel=switch(c.action()) {
                case DELETE_CONFIRM -> "Confirm";case RENAME_CANCEL -> "Cancel";case RENAME_CHANGE -> "Change";
                case CANCEL -> shown==AccountPanelState.Modal.DELETE?"Close":"Cancel";
                default -> null;
            };
            if(footerLabel!=null && Math.abs(r.width()-myau.render.ui.UiDialog.actionWidth(ui,footerLabel,false))>.01f)
                throw new AssertionError("Modal footer follows shared text and padding: "+c.action());
            for(int j=0;j<i;j++)if(!r.intersect(actions.get(j).bounds()).empty())
                throw new AssertionError("Actions overlap: "+c.action()+" / "+actions.get(j).action());
        }
    }

    private static String sampleAccounts(long now, Path skin) {
        String[][] rows = {
                {"ArchLinuxDragon", "selected", "0", "false"},
                {"BannedDragon", "banned", String.valueOf(now - 86_400_000L), "true"},
                {"ReadyDragon", "plain", "0", "false"},
                {"InvalidDragon", "invalid", "0", "false"},
                {"LoadingDragon", "loading", "0", "false"},
        };
        StringBuilder json = new StringBuilder("{\"version\":1,\"accounts\":[");
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) json.append(',');
            json.append("{\"type\":\"MICROSOFT\",\"id\":\"").append(UUID.randomUUID())
                    .append("\",\"name\":\"").append(rows[i][0])
                    .append("\",\"minecraftId\":\"").append(UUID.nameUUIDFromBytes(rows[i][0].getBytes(StandardCharsets.UTF_8)))
                    .append("\",\"createdAt\":").append(1000 + i)
                    .append(",\"lastLogin\":").append(rows[i][2])
                    .append(",\"accessToken\":\"").append(rows[i][0]).append("\",\"refreshToken\":\"refresh\",\"skin\":\"")
                    .append(skin.toAbsolutePath()).append("\",\"banned\":").append(rows[i][3]).append('}');
        }
        Account offline = Account.offline("OfflineDragon", now - 5_000_000L);
        json.append(",{\"type\":\"OFFLINE\",\"id\":\"").append(offline.id()).append("\",\"name\":\"OfflineDragon\"")
                .append(",\"minecraftId\":\"").append(offline.minecraftId()).append("\",\"createdAt\":1005")
                .append(",\"lastLogin\":0,\"skin\":null,\"banned\":false}]}");
        return json.toString();
    }

    private static List<Path> sampleSkins(Path directory, Path skins) throws Exception {
        BufferedImage steve = ImageIO.read(AccountPanelProbe.class.getResourceAsStream("/assets/minecraft/textures/entity/steve.png"));
        BufferedImage alex = ImageIO.read(AccountPanelProbe.class.getResourceAsStream("/assets/minecraft/textures/entity/alex.png"));
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            Path file = skins.resolve("skin" + (i + 1) + ".png");
            ImageIO.write(i % 2 == 0 ? steve : alex, "png", file.toFile());
            files.add(file);
        }
        Path primary = directory.resolve("skin.png");
        ImageIO.write(steve, "png", primary.toFile());
        return files;
    }

    /** Login states for the two right-hand icons; nothing leaves the process. */
    private static final class FakeMicrosoft implements MicrosoftAccounts {
        @Override public boolean available() { return true; }
        @Override public String unavailableReason() { return ""; }
        @Override public myau.accounts.MicrosoftRegistration deviceRegistration() { return myau.accounts.MicrosoftRegistration.V1_BROWSER; }
        @Override public myau.accounts.AccountOperation<Profile> loginWithAccessToken(String token, Observer observer) { return failed(); }
        @Override public myau.accounts.AccountOperation<Profile> loginWithRefreshToken(String token, myau.accounts.MicrosoftRegistration registration, Observer observer) { return failed(); }
        @Override public myau.accounts.AccountOperation<Profile> signIn(Observer observer) { return failed(); }
        @Override public myau.accounts.AccountOperation<Profile> refresh(Credentials credentials, Observer observer) {
            String name = credentials.accessToken();
            if ("InvalidDragon".equals(name)) return failed();
            if ("LoadingDragon".equals(name)) return new myau.accounts.AccountOperation<>();
            return myau.accounts.AccountOperation.completed(new Profile(name,
                    UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name,"refresh",deviceRegistration()));
        }
        @Override public myau.accounts.AccountOperation<Long> nameChangeAvailableAt(String token) { return myau.accounts.AccountOperation.completed(0L); }
        @Override public myau.accounts.AccountOperation<Void> changeName(String token,String name) { return myau.accounts.AccountOperation.completed(null); }
        @Override public void close() { }
        private static <T> myau.accounts.AccountOperation<T> failed() { return myau.accounts.AccountOperation.failed("Invalid Minecraft access token"); }
    }
}
