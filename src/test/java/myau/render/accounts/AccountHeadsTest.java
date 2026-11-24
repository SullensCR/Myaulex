package myau.render.accounts;

import static org.junit.Assert.*;
import java.awt.image.BufferedImage;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import myau.accounts.Account;
import myau.accounts.AccountType;
import org.junit.Test;

public class AccountHeadsTest {
    static Account online() { return new Account(UUID.randomUUID(),AccountType.MICROSOFT,"HeadPlayer",UUID.randomUUID(),0,null,null,0,null,false); }
    static BufferedImage skin() {
        BufferedImage skin=new BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<16;y++)for(int x=0;x<32;x++)skin.setRGB(x,y,y<8?0xff0000ff:x<8?0xff00ff00:0xffff0000);
        return skin;
    }
    @Test public void showsThreeFacesAtIsometricAngleAndIncludesOuterLayer() {
        BufferedImage skin=skin(),head=SkinBusts.renderHead(skin,208);
        int red=0,green=0,blue=0,transparent=0;
        for(int y=0;y<208;y++)for(int x=0;x<208;x++) {
            int c=head.getRGB(x,y);if((c>>>24)==0)transparent++;
            else if((c>>16&255)>100)red++;else if((c>>8&255)>100)green++;else if((c&255)>100)blue++;
        }
        assertTrue(red>1000&&green>1000&&blue>1000&&transparent>1000);
        for(int y=0;y<16;y++)for(int x=32;x<64;x++)skin.setRGB(x,y,0xff00ff00);
        BufferedImage hat=SkinBusts.renderHead(skin,208);int changes=0;
        for(int y=0;y<208;y++)for(int x=0;x<208;x++)if(hat.getRGB(x,y)!=head.getRGB(x,y))changes++;
        assertTrue(changes>5000);
    }
    @Test public void opaqueLegacyHatDoesNotCoverTheFace() {
        BufferedImage legacy=new BufferedImage(64,32,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<32;y++)for(int x=0;x<64;x++)legacy.setRGB(x,y,0xff000000);
        for(int y=0;y<16;y++)for(int x=0;x<32;x++)legacy.setRGB(x,y,0xffff0000);
        BufferedImage head=SkinBusts.renderHead(legacy,208);int red=0;
        for(int y=0;y<208;y++)for(int x=0;x<208;x++) {
            int pixel=head.getRGB(x,y);
            if((pixel>>16&255)>100)red++;
            if((pixel>>>24)>64)assertTrue("Neighbouring texture regions must not bleed into the hat",(pixel>>16&255)>0);
        }
        assertTrue(red>5000);
    }
    @Test public void lookupAndHighQualityBakeAreCachedAndOfflineHeadsAreAbsent() {
        AtomicInteger requests=new AtomicInteger(),fallbacks=new AtomicInteger();
        try(var assets=new AccountAssets(name->{requests.incrementAndGet();return skin();},()->{fallbacks.incrementAndGet();return skin();})) {
            Account account=online();BufferedImage fallback=assets.head(account),head=fallback;
            long deadline=System.nanoTime()+2_000_000_000L;
            while(head==fallback&&System.nanoTime()<deadline) { Thread.yield();head=assets.head(account); }
            assertNotSame(fallback,head);assertEquals(208,head.getWidth());
            for(int i=0;i<100;i++)assertSame(head,assets.head(account));
            assertEquals(1,requests.get());assertEquals(1,fallbacks.get());
            assertNull(assets.head(Account.offline("OfflinePlayer",0)));assertEquals(1,requests.get());
        }
    }
    @Test public void failedLookupKeepsTheProvidedSteveFallbackWithoutRepeatingRequests() {
        AtomicInteger requests=new AtomicInteger();
        try(var assets=new AccountAssets(name->{requests.incrementAndGet();return null;},AccountHeadsTest::skin)) {
            Account account=online();BufferedImage fallback=assets.head(account);
            for(int i=0;i<100;i++)assertSame(fallback,assets.head(account));
            assertTrue(requests.get()<=1);
        }
    }
}
