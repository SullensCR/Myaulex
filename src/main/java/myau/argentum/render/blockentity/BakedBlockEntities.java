package myau.argentum.render.blockentity;

import myau.argentum.ext.TextRendererExtension;
import net.minecraft.block.material.MapColor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ThreadDownloadImageData;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.tileentity.TileEntitySkull;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapData;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Atlas and CPU pixel foundation for the later block-entity baking stages. */
public final class BakedBlockEntities {
    public static final String CHEST = "entity/chest/normal", TRAPPED_CHEST = "entity/chest/trapped";
    public static final String CHRISTMAS_CHEST = "entity/chest/christmas", ENDER_CHEST = "entity/chest/ender";
    public static final String DOUBLE_CHEST = "entity/chest/normal_double", TRAPPED_DOUBLE_CHEST = "entity/chest/trapped_double";
    public static final String CHRISTMAS_DOUBLE_CHEST = "entity/chest/christmas_double";
    public static final String SKELETON_SKULL = "entity/skeleton/skeleton", WITHER_SKULL = "entity/skeleton/wither_skeleton";
    public static final String ZOMBIE_SKULL = "entity/zombie/zombie", CREEPER_SKULL = "entity/creeper/creeper";
    public static final String SIGN = "entity/sign", BANNER = "entity/banner_base";
    public static final String PLAYER_HEADS = "argentum:entity/player_heads", FONT_PAGES = "argentum:entity/font_pages", MAPS = "argentum:entity/maps";
    private static final List<String> TEXTURES = List.of(CHEST, TRAPPED_CHEST, CHRISTMAS_CHEST, ENDER_CHEST,
            DOUBLE_CHEST, TRAPPED_DOUBLE_CHEST, CHRISTMAS_DOUBLE_CHEST, SKELETON_SKULL,
            WITHER_SKULL, ZOMBIE_SKULL, CREEPER_SKULL, SIGN, BANNER);
    private static final int SKIN_WIDTH=64, HEAD_HEIGHT=16, FONT_PAGE_SIZE=256, MAP_SIZE=128;
    private BakedBlockEntities() {}

    public static boolean enabled() { return myau.config.Config.blockEntityBaking(); }

    /** Mirrors the holiday chest textures the native chest renderer switches to. */
    public static boolean christmas() {
        return new TileEntityChestRenderer().isChristmasActive();
    }

    public static void registerSprites(Map<String, TextureAtlasSprite> sprites) {
        registerSprites(sprites, fontSprite());
    }
    public static void registerSprites(Map<String, TextureAtlasSprite> sprites, String font) {
        for (String name : TEXTURES) sprites.put(name, new EntityTextureSprite(name));
        if (font != null) sprites.put(font, new EntityTextureSprite(font));
    }

    public static String fontSprite() {
        if (Minecraft.getMinecraft().fontRendererObj == null) return null;
        return fontSprite(((TextRendererExtension)Minecraft.getMinecraft().fontRendererObj).argentum$getFontLocation());
    }
    public static String fontSprite(ResourceLocation location) {
        if (location == null) return null;
        String path = location.getResourcePath();
        if (!path.endsWith(".png") || !path.startsWith("textures/")) return null;
        return new ResourceLocation(location.getResourceDomain(), path.substring(9, path.length()-4)).toString();
    }

    public static Map<String, BakedTextureRegion> findRegions(TextureMap atlas) {
        Map<String, BakedTextureRegion> regions = new LinkedHashMap<>();
        for (String name : TEXTURES) addRegion(atlas, name, regions);
        String font=fontSprite(); if(font!=null) addRegion(atlas,font,regions);
        return Map.copyOf(regions);
    }
    private static void addRegion(TextureMap atlas, String name, Map<String,BakedTextureRegion> out) {
        TextureAtlasSprite sprite=atlas.getAtlasSprite(name);
        if (sprite instanceof EntityTextureSprite && sprite != atlas.getMissingSprite() && sprite.getFrameCount()>0)
            out.put(name, BakedTextureRegion.of(sprite));
    }

    public static List<TextureAtlasSprite> slotSheets(int mip) {
        List<TextureAtlasSprite> sheets=new ArrayList<>(3);
        sheets.add(EntityTextureSprite.blank(PLAYER_HEADS,512,256,mip));
        sheets.add(EntityTextureSprite.blank(FONT_PAGES,1024,512,mip));
        sheets.add(EntityTextureSprite.blank(MAPS,1024,1024,mip));
        return sheets;
    }
    public static SlotSheet playerHeads(TextureMap a,int m){return SlotSheet.of(a,PLAYER_HEADS,m,64,16,64,BakedBlockEntities::headPixels);}
    public static SlotSheet fontPages(TextureMap a,int m){return SlotSheet.of(a,FONT_PAGES,m,256,256,256,BakedBlockEntities::fontPagePixels);}
    public static SlotSheet maps(TextureMap a,int m){return SlotSheet.of(a,MAPS,m,128,128,128,BakedBlockEntities::mapPixels);}

    public static int[] headPixels(BufferedImage image) {
        if(image==null || image.getWidth()!=SKIN_WIDTH || image.getHeight()<HEAD_HEIGHT) return null;
        int[] pixels=new int[SKIN_WIDTH*HEAD_HEIGHT]; image.getRGB(0,0,SKIN_WIDTH,HEAD_HEIGHT,pixels,0,SKIN_WIDTH); return pixels;
    }
    public static int[] fontPagePixels(BufferedImage image) throws IOException {
        if(image==null || image.getWidth()>FONT_PAGE_SIZE || image.getHeight()>FONT_PAGE_SIZE || image.getWidth()<1 || image.getHeight()<1) throw new IOException("Unsupported font page dimensions");
        int[] pixels=new int[FONT_PAGE_SIZE*FONT_PAGE_SIZE]; image.getRGB(0,0,image.getWidth(),image.getHeight(),pixels,0,FONT_PAGE_SIZE); return pixels;
    }
    public static int[] mapPixels(World world, String key) {
        if(world==null || key==null) return null;
        MapData data=(MapData)world.loadItemData(MapData.class,key);
        if(data==null || data.colors==null || data.colors.length!=MAP_SIZE*MAP_SIZE) return null;
        return mapPixels(data.colors);
    }
    public static int[] mapPixels(byte[] colors) {
        if (colors == null || colors.length != MAP_SIZE*MAP_SIZE) return null;
        int[] pixels=new int[colors.length];
        for(int i=0;i<pixels.length;i++) { int color=colors[i]&255; if(color/4==0) pixels[i]=(((i+i/MAP_SIZE)&1)*8+16)<<24; else { MapColor base=MapColor.mapColorArray[color/4]; pixels[i]=base==null?0:base.getMapColor(color&3); } }
        return pixels;
    }
    private static int[] headPixels(ResourceLocation key) throws IOException {
        Object texture=Minecraft.getMinecraft().getTextureManager().getTexture(key);
        if(texture instanceof ThreadDownloadImageData downloaded) {
            int[] pixels=downloaded.argentum$getHeadPixels();
            if(pixels!=null && pixels.length==0) throw new IOException("Unsupported downloaded skin size: "+key);
            return pixels;
        }
        if(!(texture instanceof SimpleTexture)) return null;
        try(InputStream stream=Minecraft.getMinecraft().getResourceManager().getResource(key).getInputStream()) {
            int[] pixels=headPixels(ImageIO.read(stream)); if(pixels==null) throw new IOException("Unsupported skin size: "+key); return pixels;
        }
    }
    private static int[] fontPagePixels(ResourceLocation key) throws IOException {
        try(InputStream stream=Minecraft.getMinecraft().getResourceManager().getResource(key).getInputStream()) { return fontPagePixels(ImageIO.read(stream)); }
    }
    private static int[] mapPixels(ResourceLocation key) {
        Minecraft mc=Minecraft.getMinecraft(); return mc.theWorld==null?null:mapPixels(mc.theWorld,key.getResourcePath());
    }

    public static void prepare(List<TileEntity> tiles) {
        if (!enabled() || tiles == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || !mc.isCallingFromMinecraftThread() || mc.getTextureMapBlocks() == null || mc.fontRendererObj == null) return;
        TextureMap atlas = mc.getTextureMapBlocks();
        for (TileEntity tile : tiles) {
            if (tile instanceof TileEntitySkull skull && skull.getSkullType() == 3) prepareHead(atlas, skull);
            else if (tile instanceof TileEntitySign sign) prepareText(atlas, sign);
        }
    }

    private static void prepareHead(TextureMap atlas, TileEntitySkull skull) {
        SlotSheet sheet = atlas.argentum$getPlayerHeads();
        ResourceLocation skin = skin(skull);
        SlotSheet.Entry next = sheet == null || skin == null ? null : sheet.upload(skin);
        myau.argentum.ext.SkullBlockEntityExtension state = (myau.argentum.ext.SkullBlockEntityExtension) skull;
        SlotSheet.Entry previous = state.argentum$getBakedHead();
        if (previous != next) {
            state.argentum$setBakedHead(next);
            if (previous != null || next != null) rebuild(skull.getWorld(), skull.getPos());
        }
    }

    private static ResourceLocation skin(TileEntitySkull skull) {
        com.mojang.authlib.GameProfile profile = skull.getPlayerProfile();
        Minecraft mc = Minecraft.getMinecraft();
        ResourceLocation location = profile == null ? DefaultPlayerSkin.getDefaultSkinLegacy() : null;
        if (profile != null) {
            try {
                var cached = mc.getSkinManager().loadSkinFromCache(profile);
                var texture = cached.get(com.mojang.authlib.minecraft.MinecraftProfileTexture.Type.SKIN);
                if (texture != null) location = new ResourceLocation("skins/" + texture.getHash());
                else if (profile.getId() != null || profile.getName() != null)
                    location = DefaultPlayerSkin.getDefaultSkin(EntityPlayer.getUUID(profile));
            } catch (RuntimeException pending) { return null; }
        }
        return location;
    }

    private static void prepareText(TextureMap atlas, TileEntitySign sign) {
        String font = fontSprite();
        BakedTextureRegion region = font == null ? null : atlas.argentum$getEntityTextureRegions().get(font);
        myau.argentum.ext.SignBlockEntityExtension state = (myau.argentum.ext.SignBlockEntityExtension) sign;
        SignText previous = state.argentum$getBakedText();
        if (previous != null && previous.current(sign.signText, Minecraft.getMinecraft().fontRendererObj, region)) return;
        SignText next = SignText.of(sign.signText, Minecraft.getMinecraft().fontRendererObj, region, atlas.argentum$getFontPages());
        state.argentum$setBakedText(next);
        if ((previous != null && previous.bakeable()) || next.bakeable()) rebuild(sign.getWorld(), sign.getPos());
    }

    public static boolean hasText(TileEntitySign sign) {
        if (sign == null) return false;
        for (IChatComponent line : sign.signText) if (line != null && !line.getUnformattedText().isEmpty()) return true;
        return false;
    }

    public static boolean isOpen(float animation, float lastAnimation, int viewers) {
        return viewers > 0 || animation > 0.0F || lastAnimation > 0.0F;
    }

    public static void rebuild(World world, net.minecraft.util.BlockPos pos) {
        if (world != null && world.isRemote && pos != null && enabled()) world.markBlockRangeForRenderUpdate(pos, pos);
    }

    public static void clearSlotSheets() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) return;
        TextureMap atlas = mc.getTextureMapBlocks();
        if (atlas == null) return;
        SlotSheet heads = atlas.argentum$getPlayerHeads(), fonts = atlas.argentum$getFontPages(), map = atlas.argentum$getMaps();
        if (heads != null) heads.clear();
        if (fonts != null) fonts.clear();
        if (map != null) map.clear();
    }
}
