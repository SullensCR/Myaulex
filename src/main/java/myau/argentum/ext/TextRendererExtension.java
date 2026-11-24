package myau.argentum.ext;

import myau.argentum.render.gui.TextBatcher;
import net.minecraft.util.ResourceLocation;

public interface TextRendererExtension {
    TextBatcher argentum$getBatcher();
    void argentum$beginBatch(Runnable beforeImmediateText);
    void argentum$endBatch();
    ResourceLocation argentum$getFontLocation();
    void argentum$invalidateTextCache();
}
