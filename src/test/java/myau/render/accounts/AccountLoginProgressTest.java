package myau.render.accounts;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import myau.accounts.MicrosoftAccounts.Stage;
import myau.render.ui.UiMotion;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

public class AccountLoginProgressTest {
    @Test public void appendsObservedStagesAndRevealsRowsInOrderWithoutShowingFutureSteps() {
        var progress = new AccountLoginProgress();
        progress.begin(AccountLoginProgress.Method.OAUTH, 0);
        assertEquals(1, progress.count());assertEquals(Stage.WAITING,progress.stage(0));
        progress.advance(Stage.MICROSOFT,200_000_000L);
        assertEquals(2,progress.visible(200_000_000L,UiMotion.Mode.FULL));
        assertEquals(0,progress.alpha(1,200_000_000L,UiMotion.Mode.FULL),0);
        assertEquals(.5f,progress.alpha(1,290_000_000L,UiMotion.Mode.FULL),.001f);
        assertEquals(1,progress.alpha(1,380_000_000L,UiMotion.Mode.FULL),0);
        progress.advance(Stage.MICROSOFT,400_000_000L);assertEquals(2,progress.count());
        progress.advance(Stage.WAITING,400_000_000L);assertEquals(2,progress.count());
        progress.advance(Stage.XBOX,400_000_000L);progress.advance(Stage.XSTS,400_000_000L);
        assertEquals(3,progress.visible(400_000_000L,UiMotion.Mode.FULL));
        assertEquals(4,progress.visible(560_000_000L,UiMotion.Mode.FULL));
        assertEquals(4,progress.visible(400_000_000L,UiMotion.Mode.OFF));
    }
    @Test public void methodsOnlyShowRelevantStagesAndFinishRequiresRealSuccess() {
        var progress=new AccountLoginProgress();
        progress.begin(AccountLoginProgress.Method.ACCESS,0);
        progress.advance(Stage.XBOX,0);assertEquals(1,progress.count());
        progress.advance(Stage.SAVING,0);assertFalse(progress.finished(1_000_000_000L,UiMotion.Mode.FULL));
        progress.advance(Stage.FINISHED,10_000_000L);assertEquals(2,progress.count());
        assertFalse(progress.finished(200_000_000L,UiMotion.Mode.FULL));
        assertTrue(progress.finished(400_000_000L,UiMotion.Mode.FULL));
        progress.begin(AccountLoginProgress.Method.REFRESH,0);
        for(var stage:List.of(Stage.XBOX,Stage.XSTS,Stage.MINECRAFT,Stage.PROFILE,Stage.SAVING,Stage.FINISHED))progress.advance(stage,0);
        assertEquals(6,progress.count());assertTrue(progress.finished(0,UiMotion.Mode.OFF));
    }
    @Test public void failureIsTerminalUntilTheNextLoginAndDoesNotUnlockFinish() {
        var progress=new AccountLoginProgress();progress.begin(AccountLoginProgress.Method.OAUTH,0);
        progress.fail("Timeout while logging in");progress.advance(Stage.FINISHED,1);
        assertEquals(1,progress.count());assertFalse(progress.active(0));assertFalse(progress.finished(1_000_000_000L,UiMotion.Mode.FULL));
        assertEquals("Timeout while logging in",progress.error());
        progress.begin(AccountLoginProgress.Method.ACCESS,2);assertEquals("",progress.error());assertTrue(progress.active(0));
    }
    @Test public void denseOAuthQrFillsItsSquareWithOnlyTheFourModuleQuietZoneAndDecodes() throws Exception {
        String url="https://login.live.com/oauth20_authorize.srf?client_id=42a60a84-599d-44b2-a7c6-b00cdef1d6a2"
                +"&response_type=code&redirect_uri=http%3A%2F%2Flocalhost%3A25575%2Fcallback&scope=XboxLive.signin%20XboxLive.offline_access"
                +"&state=01234567-89ab-cdef-0123-456789abcdef&prompt=select_account";
        var image=AccountPanelScene.createQrCode(url);assertNotNull(image);
        int size=image.getWidth(),min=size,max=0;
        for(int y=0;y<size;y++)for(int x=0;x<size;x++)if((image.getRGB(x,y)&0xffffff)==0){min=Math.min(min,Math.min(x,y));max=Math.max(max,Math.max(x,y));}
        assertEquals(16,min);assertEquals(size-17,max);
        int[] pixels=image.getRGB(0,0,size,size,null,0,size);
        String decoded=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(size,size,pixels)))).getText();
        assertEquals(url,decoded);assertNull(AccountPanelScene.createQrCode(""));
    }
}
