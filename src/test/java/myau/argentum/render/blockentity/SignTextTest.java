package myau.argentum.render.blockentity;

import myau.argentum.render.gui.TextBatcher;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;
import sun.misc.Unsafe;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class SignTextTest {
    private static class PreparationWorld extends net.minecraft.client.multiplayer.WorldClient {
        int rebuilds,observedRotation;net.minecraft.tileentity.TileEntitySkull skull;
        PreparationWorld(){super(null,null,0,null,null);}
        @Override public void markBlockRangeForRenderUpdate(net.minecraft.util.BlockPos from,net.minecraft.util.BlockPos to){rebuilds++;if(skull!=null)observedRotation=skull.getSkullRotation();}
    }
    @SuppressWarnings("unchecked") @Test public void publicPreparationReusesPublishedRegionsAndInvalidatesTransitions() throws Exception {
        try(Fixture fixture=new Fixture()) {
            Minecraft mc=Minecraft.getMinecraft();mc.fontRendererObj=fixture.renderer();
            var atlas=new net.minecraft.client.renderer.texture.TextureMap("textures"){@Override public int getGlTextureId(){return 42;}};
            EntityTextureSprite sprite=new EntityTextureSprite("minecraft:font/ascii");sprite.setIconWidth(256);sprite.setIconHeight(256);sprite.initSprite(512,512,0,0,false);
            sprite.setFramesTextureData(java.util.Collections.singletonList(new int[][]{new int[256*256]}));
            ((Map<String,net.minecraft.client.renderer.texture.TextureAtlasSprite>)field(net.minecraft.client.renderer.texture.TextureMap.class,"mapUploadedSprites").get(atlas)).put("minecraft:font/ascii",sprite);
            BakedTextureRegion region=BakedTextureRegion.of(sprite);field(net.minecraft.client.renderer.texture.TextureMap.class,"argentum$entityTextureRegions").set(atlas,Map.of("minecraft:font/ascii",region));
            field(Minecraft.class,"textureMapBlocks").set(mc,atlas);
            PreparationWorld world=(PreparationWorld)unsafe().allocateInstance(PreparationWorld.class);field(net.minecraft.world.World.class,"isRemote").setBoolean(world,true);
            var sign=new net.minecraft.tileentity.TileEntitySign();sign.setWorldObj(world);sign.signText[0]=new ChatComponentText("A");
            BakedBlockEntities.prepare(List.of(sign));SignText first=sign.argentum$getBakedText();assertTrue(first.bakeable());assertEquals(1,world.rebuilds);
            BakedBlockEntities.prepare(List.of(sign));assertSame(first,sign.argentum$getBakedText());assertEquals(1,world.rebuilds);
            sign.signText[0]=new ChatComponentText("§kA");BakedBlockEntities.prepare(List.of(sign));assertFalse(sign.argentum$getBakedText().bakeable());assertEquals(2,world.rebuilds);
            first=sign.argentum$getBakedText();BakedBlockEntities.prepare(List.of(sign));assertSame(first,sign.argentum$getBakedText());assertEquals(2,world.rebuilds);
            sign.signText[0]=new ChatComponentText("A");BakedBlockEntities.prepare(List.of(sign));assertEquals(3,world.rebuilds);
            mc.fontRendererObj.argentum$getBatcher().setCharWidth('A',9);BakedBlockEntities.prepare(List.of(sign));assertEquals(4,world.rebuilds);
            field(net.minecraft.client.renderer.texture.TextureMap.class,"argentum$entityTextureRegions").set(atlas,Map.of("minecraft:font/ascii",BakedTextureRegion.of(sprite)));
            BakedBlockEntities.prepare(List.of(sign));assertEquals(5,world.rebuilds);
            SignText current=sign.argentum$getBakedText();sign.signText[0]=new ChatComponentText("B");
            Thread worker=new Thread(()->BakedBlockEntities.prepare(List.of(sign)));worker.start();worker.join(5000);assertFalse(worker.isAlive());assertSame(current,sign.argentum$getBakedText());assertEquals(5,world.rebuilds);
        }
    }

    @Test public void skullRebuildsObserveUpdatedClientMetadataOnly() throws Exception {
        PreparationWorld world=(PreparationWorld)unsafe().allocateInstance(PreparationWorld.class);field(net.minecraft.world.World.class,"isRemote").setBoolean(world,true);
        var skull=new net.minecraft.tileentity.TileEntitySkull();world.skull=skull;skull.setWorldObj(world);
        skull.setType(2);assertEquals(1,world.rebuilds);skull.setSkullRotation(7);assertEquals(2,world.rebuilds);assertEquals(7,world.observedRotation);
        skull.setSkullRotation(7);assertEquals(2,world.rebuilds);
        field(net.minecraft.world.World.class,"isRemote").setBoolean(world,false);skull.setType(1);assertEquals(2,world.rebuilds);
    }
    static final ResourceLocation ASCII = new ResourceLocation("minecraft", "textures/font/ascii.png");
    static final ResourceLocation SIZES = new ResourceLocation("minecraft", "font/glyph_sizes.bin");
    static final ResourceLocation UNICODE_PAGE = new ResourceLocation("minecraft", "textures/font/unicode_page_01.png");

    @Test public void emitsCenteredFourLineGeometryAndSnapshotsMutableFormattedText() throws Exception {
        try (Fixture fixture = new Fixture()) {
            FontRenderer renderer = fixture.renderer();
            IChatComponent[] lines = {new ChatComponentText("A\nB"), new ChatComponentText("A"), null, new ChatComponentText("A")};
            BakedTextureRegion atlas = region();
            SignText baked = SignText.of(lines, renderer, atlas, null);
            assertTrue(baked.bakeable());
            float[] vertices = baked.vertices();
            int[] colors = baked.colors();
            assertEquals(3, colors.length); // only the first wrapped line of each populated sign row
            assertEquals(48, vertices.length);
            assertEquals(-renderer.getStringWidth("A") / 2, vertices[0], 0.001F);
            assertEquals(-20.0F, vertices[1], 0.001F);
            float[] glyphTexels = renderer.argentum$getBatcher().fonts().glyph('A', false).texels();
            assertEquals(glyphTexels[0] / 256.0F, vertices[2], 0.0001F);
            assertEquals(glyphTexels[1] / 256.0F, vertices[3], 0.0001F);
            assertEquals(glyphTexels[2] / 256.0F, vertices[10], 0.0001F);
            assertEquals(glyphTexels[3] / 256.0F, vertices[11], 0.0001F);
            assertEquals(-10.0F, vertices[16 + 1], 0.001F);
            assertEquals(10.0F, vertices[32 + 1], 0.001F);
            assertTrue(baked.current(lines, renderer, atlas));
            lines[1].getChatStyle().setBold(true);
            assertFalse(baked.current(lines, renderer, atlas));
            lines[1].getChatStyle().setBold(false);
            renderer.setUnicodeFlag(true);
            assertFalse(baked.current(lines, renderer, atlas));
            renderer.setUnicodeFlag(false);
            assertFalse(baked.current(lines, renderer, region()));
            renderer.argentum$getBatcher().setCharWidth('A', 9.0F);
            assertFalse(baked.current(lines, renderer, atlas));
            ((ChatComponentText) lines[1]).appendText("B");
            assertFalse(baked.current(lines, renderer, region()));
        }
    }

    @Test public void formatsColorResetBoldItalicAndWhitespaceAndRejectsUnsafeStyles() throws Exception {
        try (Fixture fixture = new Fixture()) {
            FontRenderer renderer = fixture.renderer();
            SignText formatted = SignText.of(lines("§cA§r§lA§oA"), renderer, region(), null);
            assertTrue(formatted.bakeable());
            int[] colors = formatted.colors();
            assertEquals(renderer.getColorCode('c'), colors[0]);
            for (int i = 1; i < colors.length; i++) assertEquals(0, colors[i]);
            assertTrue(colors.length >= 4); // bold contributes its duplicate glyph quad
            float[] geometry = formatted.vertices();
            assertEquals(colors.length * 16, geometry.length);
            assertNotEquals(geometry[0], geometry[(colors.length - 1) * 16], 0.001F); // italic slant

            SignText whitespace = SignText.of(lines("  A"), renderer, region(), null);
            assertTrue(whitespace.bakeable());
            assertTrue(whitespace.vertices()[0] > formatted.vertices()[0]);
            assertFalse(SignText.of(lines("§kA"), renderer, region(), null).bakeable());
            assertFalse(SignText.of(lines("§nA"), renderer, region(), null).bakeable());
            assertFalse(SignText.of(lines("§#FF0000A"), renderer, region(), null).bakeable());
            renderer.setBidiFlag(true);
            assertFalse(SignText.of(lines("A"), renderer, region(), null).bakeable());
            renderer.setBidiFlag(false);
            field(TextBatcher.class, "blend").setBoolean(renderer.argentum$getBatcher(), true);
            assertFalse(SignText.of(lines("A"), renderer, region(), null).bakeable());
            field(TextBatcher.class, "blend").setBoolean(renderer.argentum$getBatcher(), false);
            renderer.setUnicodeFlag(true);
            byte[] unicodeSize = new byte[65536]; unicodeSize[0x0100] = 1;
            fixture.resources.values.put(SIZES, new Resource(SIZES, unicodeSize));
            BufferedImage unicodePage = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
            unicodePage.setRGB(0, 0, -1);
            fixture.resources.values.put(UNICODE_PAGE, new Resource(UNICODE_PAGE, png(unicodePage)));
            renderer.argentum$getBatcher().clearCaches();
            assertFalse(SignText.of(lines("\u0100"), renderer, region(), null).bakeable()); // unavailable slot sheet falls back without GL
        }
    }

    @Test public void signNbtReplacementInvalidatesCachedLayout() throws Exception {
        try (Fixture fixture = new Fixture()) {
            FontRenderer renderer = fixture.renderer();
            var sign = new net.minecraft.tileentity.TileEntitySign();
            SignText cache = SignText.of(lines("§kA"), renderer, region(), null);
            sign.argentum$setBakedText(cache);
            assertSame(cache, sign.argentum$getBakedText());
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            for (int i = 1; i <= 4; i++) nbt.setString("Text" + i, "{\"text\":\"updated\"}");
            sign.readFromNBT(nbt);
            assertNull(sign.argentum$getBakedText());
        }
    }

    @Test public void oddWidthsRetainNativeCentering() throws Exception {
        try(Fixture fixture=new Fixture()) {
            FontRenderer renderer=fixture.renderer();renderer.argentum$getBatcher().setCharWidth('A',5);
            assertEquals(-2,SignText.of(lines("A"),renderer,region(),null).vertices()[0],0);
        }
    }

    @Test public void everyRgbSpellingAndUnknownFormattingRetainNativeFallback() throws Exception {
        try(Fixture fixture=new Fixture()) {
            FontRenderer renderer=fixture.renderer();
            for(String text:List.of("§#12AB34A","§x§1§2§A§B§3§4A","&#12AB34A","§zA"))
                assertFalse(text,SignText.of(lines(text),renderer,region(),null).bakeable());
        }
    }

    @SuppressWarnings("unchecked") static SlotSheet cachedPage(BakedTextureRegion page) throws Exception {
        var atlas=new net.minecraft.client.renderer.texture.TextureMap("textures"){@Override public int getGlTextureId(){return 42;}};
        EntityTextureSprite sprite=new EntityTextureSprite("pages");sprite.setIconWidth(256);sprite.setIconHeight(256);sprite.initSprite(512,512,0,0,false);
        ((Map<String,net.minecraft.client.renderer.texture.TextureAtlasSprite>)field(atlas.getClass().getSuperclass(),"mapUploadedSprites").get(atlas)).put("pages",sprite);
        SlotSheet sheet=SlotSheet.of(atlas,"pages",0,256,256,256,key->null);
        var constructor=SlotSheet.Entry.class.getDeclaredConstructor(ResourceLocation.class,BakedTextureRegion.class,int.class,int.class);constructor.setAccessible(true);
        var entry=constructor.newInstance(UNICODE_PAGE,page,0,0);
        ((Map<ResourceLocation,SlotSheet.Entry>)field(SlotSheet.class,"entries").get(sheet)).put(UNICODE_PAGE,entry);
        ((SlotSheet.Entry[])field(SlotSheet.class,"slots").get(sheet))[0]=entry;
        return sheet;
    }

    @Test public void cachedPagesReuseTextureIndicesAndEvictionInvalidatesLayout() throws Exception {
        try(Fixture fixture=new Fixture()) {
            byte[] sizes=new byte[65536];sizes[0x0100]=5;
            fixture.resources.values.put(SIZES,new Resource(SIZES,sizes));
            BufferedImage image=new BufferedImage(256,256,BufferedImage.TYPE_INT_ARGB);image.setRGB(0,0,-1);
            fixture.resources.values.put(UNICODE_PAGE,new Resource(UNICODE_PAGE,png(image)));
            FontRenderer renderer=fixture.renderer();BakedTextureRegion page=region(),main=region();SlotSheet sheet=cachedPage(page);
            IChatComponent[] text=lines("§l\u0100\u0100");SignText layout=SignText.of(text,renderer,main,sheet);
            assertTrue(layout.bakeable());assertEquals(1,layout.pageCount());
            assertArrayEquals(new byte[]{1,1,1,1},layout.textures());assertSame(page,layout.texture(0));
            assertEquals(1,layout.vertices()[16]-layout.vertices()[0],0);
            assertTrue(layout.current(text,renderer,main));
            renderer.setUnicodeFlag(true);layout=SignText.of(text,renderer,main,sheet);
            assertEquals(.5f,layout.vertices()[16]-layout.vertices()[0],0);
            sheet.clear();assertFalse(layout.current(text,renderer,main));
            assertFalse(SignText.of(text,renderer,main,sheet).bakeable());
        }
    }

    @Test public void supplementaryBitmapAndStableFallbackCurrentness() throws Exception {
        try(Fixture fixture=new Fixture()) {
            ResourceLocation definition=new ResourceLocation("font/default.json");
            fixture.resources.values.put(definition,new Resource(definition,"{\"providers\":[{\"type\":\"bitmap\",\"file\":\"minecraft:font/ascii.png\",\"height\":8,\"ascent\":7,\"chars\":[\"😀\"]}]}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            FontRenderer renderer=fixture.renderer();BakedTextureRegion main=region();
            SignText layout=SignText.of(lines("😀"),renderer,main,null);
            assertTrue(layout.bakeable());assertEquals(1,layout.colors().length);assertEquals(16,layout.vertices().length);
            renderer.setBidiFlag(true);IChatComponent[] text=lines("A");layout=SignText.of(text,renderer,main,null);
            assertFalse(layout.bakeable());assertTrue(layout.current(text,renderer,main));
            renderer.setBidiFlag(false);assertFalse(layout.current(text,renderer,main));
        }
    }

    static IChatComponent[] lines(String text) { return new IChatComponent[] {new ChatComponentText(text), null, null, null}; }
    static BakedTextureRegion region() { return new BakedTextureRegion(0, 0, 1, 1, new int[256*256], 256, 256); }
    static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream(); ImageIO.write(image,"png",out); return out.toByteArray();
    }

    static final class Resource implements IResource {
        final ResourceLocation id; final byte[] data;
        Resource(ResourceLocation id, byte[] data) { this.id=id; this.data=data; }
        public ResourceLocation getResourceLocation() { return id; }
        public InputStream getInputStream() { return new ByteArrayInputStream(data); }
        public boolean hasMetadata() { return false; }
        public <T extends IMetadataSection> T getMetadata(String name) { return null; }
        public String getResourcePackName() { return "sign-test"; }
    }
    static final class Resources implements IReloadableResourceManager {
        final Map<ResourceLocation, Resource> values = new HashMap<>();
        public Set<String> getResourceDomains() { return Set.of("minecraft"); }
        public IResource getResource(ResourceLocation id) throws IOException {
            Resource result=values.get(id); if(result==null) throw new IOException("missing " + id); return result;
        }
        public List<IResource> getAllResources(ResourceLocation id) { return values.containsKey(id)?List.of(values.get(id)):List.of(); }
        public void reloadResources(List<IResourcePack> packs) { }
        public void registerReloadListener(IResourceManagerReloadListener listener) { }
    }
    static final class Fixture implements AutoCloseable {
        final Field singleton = field(Minecraft.class, "theMinecraft");
        final Object previous;
        final Resources resources = new Resources();
        Fixture() throws Exception {
            BufferedImage image=new BufferedImage(256,256,BufferedImage.TYPE_INT_ARGB);
            int index=myau.argentum.render.gui.font.FontSet.CHARACTERS.indexOf('A');
            image.setRGB(index%16*16+5,index/16*16+4,-1);
            resources.values.put(ASCII,new Resource(ASCII,png(image)));
            resources.values.put(SIZES,new Resource(SIZES,new byte[65536]));
            previous=singleton.get(null);
            Unsafe unsafe=unsafe(); Minecraft mc=(Minecraft)unsafe.allocateInstance(Minecraft.class);
            unsafe.putObject(mc,unsafe.objectFieldOffset(field(Minecraft.class,"mcResourceManager")),resources);
            unsafe.putObject(mc,unsafe.objectFieldOffset(field(Minecraft.class,"mcThread")),Thread.currentThread());
            GameSettings settings=(GameSettings)unsafe.allocateInstance(GameSettings.class); settings.chatColours=true;
            unsafe.putObject(mc,unsafe.objectFieldOffset(field(Minecraft.class,"gameSettings")),settings);
            singleton.set(null,mc);
        }
        FontRenderer renderer() throws Exception {
            Unsafe unsafe=unsafe(); FontRenderer renderer=(FontRenderer)unsafe.allocateInstance(FontRenderer.class);
            TextBatcher batcher=new TextBatcher(); int[] widths=new int[256];
            batcher.readWidths(ASCII,widths);
            unsafe.putObject(renderer,unsafe.objectFieldOffset(field(FontRenderer.class,"locationFontTexture")),ASCII);
            unsafe.putObject(renderer,unsafe.objectFieldOffset(field(FontRenderer.class,"charWidth")),widths);
            unsafe.putObject(renderer,unsafe.objectFieldOffset(field(FontRenderer.class,"glyphWidth")),new byte[65536]);
            int[] colorCode=new int[32]; for(int i=0;i<16;i++) { int r=(i>>2&1)*170,g=(i>>1&1)*170,b=(i&1)*170; if(i==6)r+=85; colorCode[i]=r<<16|g<<8|b; }
            unsafe.putObject(renderer,unsafe.objectFieldOffset(field(FontRenderer.class,"colorCode")),colorCode);
            unsafe.putObject(renderer,unsafe.objectFieldOffset(field(FontRenderer.class,"argentum$batcher")),batcher);
            return renderer;
        }
        public void close() throws Exception { singleton.set(null,previous); }
    }
    private static Field field(Class<?> owner,String name) throws Exception { Field f=owner.getDeclaredField(name); f.setAccessible(true); return f; }
    private static Unsafe unsafe() throws Exception { Field f=Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); return (Unsafe)f.get(null); }
}
