package myau.argentum.ext;

import myau.argentum.render.blockentity.BakedTextureRegion;
import myau.argentum.render.blockentity.SlotSheet;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import java.util.Map;

public interface TextureAtlasExtension {
    TextureAtlasSprite argentum$findFromUV(float u, float v);
    Map<String, BakedTextureRegion> argentum$getEntityTextureRegions();
    SlotSheet argentum$getPlayerHeads();
    SlotSheet argentum$getFontPages();
    SlotSheet argentum$getMaps();
}
