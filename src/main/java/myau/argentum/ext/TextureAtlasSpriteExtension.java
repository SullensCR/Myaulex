package myau.argentum.ext;

import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevel;

public interface TextureAtlasSpriteExtension extends SpriteTransparencyLevel.Holder {
    void argentum$markActive();

    boolean argentum$shouldUpdate();

    @Override
    SpriteTransparencyLevel embeddium$getTransparencyLevel();
}
