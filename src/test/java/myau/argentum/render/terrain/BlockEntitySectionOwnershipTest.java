package myau.argentum.render.terrain;

import myau.argentum.render.blockentity.BakedBlockEntitySnapshot;
import myau.argentum.render.blockentity.BakedTextureRegion;
import myau.argentum.render.blockentity.SlotSheet;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer;
import net.minecraft.util.ResourceLocation;
import org.embeddedt.embeddium.impl.render.chunk.RenderSection;
import org.embeddedt.embeddium.impl.render.chunk.data.BuiltRenderSectionData;
import org.junit.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import static org.junit.Assert.*;

public class BlockEntitySectionOwnershipTest {
    @Test public void equalIncomingReplacementRemovalAndRepeatedCloseBalanceHeadPins() throws Exception {
        net.minecraft.init.Bootstrap.register();
        Unsafe unsafe=unsafe();
        var manager=(ArgentumRenderSectionManager)unsafe.allocateInstance(ArgentumRenderSectionManager.class);
        Field global=org.embeddedt.embeddium.impl.render.chunk.RenderSectionManager.class.getDeclaredField("sectionsWithGlobalEntities");
        unsafe.putObject(manager,unsafe.objectFieldOffset(global),new it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet<RenderSection>());
        var section=new ContextSection();
        var first=entry("first");var installed=data(first);assertTrue(manager.updateSectionInfo(section,installed));
        assertSame(installed,section.getBuiltContext());installed.releaseUnlessAdopted();assertEquals(1,references(first));

        var equal=entryData(first);assertEquals(installed,equal);assertFalse(manager.updateSectionInfo(section,equal));
        assertSame(installed,section.getBuiltContext());equal.releaseUnlessAdopted();assertEquals(1,references(first));

        var replacement=entry("replacement");var next=data(replacement);assertTrue(manager.updateSectionInfo(section,next));
        assertEquals(0,references(first));assertEquals(1,references(replacement));next.releaseUnlessAdopted();
        var exceptionInstalled=entry("exception-installed");var third=data(exceptionInstalled);section.throwAfterInstall=true;
        try { manager.updateSectionInfo(section,third); fail("expected metadata installation failure"); }
        catch(IllegalStateException expected){assertEquals("setInfo failed",expected.getMessage());}
        assertSame(third,section.getBuiltContext());assertEquals(0,references(replacement));assertEquals(1,references(exceptionInstalled));
        third.releaseUnlessAdopted();
        assertTrue(manager.updateSectionInfo(section,null));assertEquals(0,references(replacement));
        assertEquals(0,references(exceptionInstalled));assertFalse(manager.updateSectionInfo(section,null));next.close();third.close();assertEquals(0,references(replacement));
    }

    @Test public void installedBannerMetadataSuppressesOnlyWhileAdopted() throws Exception {
        net.minecraft.init.Bootstrap.register();
        Unsafe unsafe=unsafe();
        var manager=(ArgentumRenderSectionManager)unsafe.allocateInstance(ArgentumRenderSectionManager.class);
        Field global=org.embeddedt.embeddium.impl.render.chunk.RenderSectionManager.class.getDeclaredField("sectionsWithGlobalEntities");
        unsafe.putObject(manager,unsafe.objectFieldOffset(global),new it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet<RenderSection>());
        var section=new ContextSection();
        var tile=new net.minecraft.tileentity.TileEntityBanner();
        var data=new PrimitiveBuiltRenderSectionData();data.retainStaticBanner(tile);data.bake();
        assertFalse("queued metadata does not suppress",inWorldPass(tile));
        assertTrue(manager.updateSectionInfo(section,data));assertSame(data,section.getBuiltContext());
        data.releaseUnlessAdopted();
        assertTrue("installed section metadata registers suppression",inWorldPass(tile));
        assertTrue(manager.updateSectionInfo(section,null));
        assertFalse("section removal retires suppression",inWorldPass(tile));
        data.close();
        assertFalse("repeated retirement stays clear",inWorldPass(tile));
    }
    private static boolean inWorldPass(net.minecraft.tileentity.TileEntity tile) {
        var previous=myau.argentum.render.blockentity.BannerBaking.enterWorldRender(tile);
        try { return myau.argentum.render.blockentity.BannerBaking.suppresses(tile); }
        finally { myau.argentum.render.blockentity.BannerBaking.leaveWorldRender(previous); }
    }
    private static PrimitiveBuiltRenderSectionData entryData(SlotSheet.Entry entry) throws Exception { return data(entry); }
    private static PrimitiveBuiltRenderSectionData data(SlotSheet.Entry entry) throws Exception {
        assertTrue(entry.acquire());
        var value=new BakedBlockEntitySnapshot.Value(new BakedBlockEntitySnapshot.Position(1,2,3),
                net.minecraft.init.Blocks.skull.getDefaultState(),TileEntitySkullRenderer.class,
                new BakedBlockEntitySnapshot.Skull(3,4,entry));
        Constructor<BakedBlockEntitySnapshot> constructor=BakedBlockEntitySnapshot.class.getDeclaredConstructor(
                BakedBlockEntitySnapshot.Value.class,Collection.class);
        constructor.setAccessible(true);
        var snapshot=constructor.newInstance(value,List.of(entry));
        var data=new PrimitiveBuiltRenderSectionData();data.retain(snapshot);data.bake();return data;
    }
    private static SlotSheet.Entry entry(String name) throws Exception {
        var region=new BakedTextureRegion(.1f,.1f,.2f,.2f,null,64,16);
        Constructor<SlotSheet.Entry> constructor=SlotSheet.Entry.class.getDeclaredConstructor(ResourceLocation.class,BakedTextureRegion.class,int.class,int.class);
        constructor.setAccessible(true);return constructor.newInstance(new ResourceLocation("test",name),region,0,0);
    }
    private static int references(SlotSheet.Entry entry) throws Exception {
        Field field=SlotSheet.Entry.class.getDeclaredField("references");field.setAccessible(true);return field.getInt(entry);
    }
    private static Unsafe unsafe() throws Exception {
        Field field=Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);return (Unsafe)field.get(null);
    }
    private static final class ContextSection extends RenderSection {
        private BuiltRenderSectionData context;
        private boolean throwAfterInstall;
        private ContextSection(){super(null,0,0,0);}
        @Override public BuiltRenderSectionData getBuiltContext(){return this.context;}
        @Override public boolean setInfo(BuiltRenderSectionData info){
            boolean changed=!Objects.equals(this.context,info);if(changed)this.context=info;
            if(throwAfterInstall){throwAfterInstall=false;throw new IllegalStateException("setInfo failed");}return changed;
        }
    }
}
