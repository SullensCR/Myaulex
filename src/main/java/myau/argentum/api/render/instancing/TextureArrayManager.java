package myau.argentum.api.render.instancing;

import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.opengl.GL13;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.EXTFramebufferObject;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL;

import java.util.Map;

public final class TextureArrayManager {
    private static final int MAX_LAYERS = 256;
    private static final int MAX_POOL_BYTES = 8 * 1024 * 1024;

    private final Map<PoolKey, Pool> pools = new Object2ObjectLinkedOpenHashMap<>();
    private final Map<ITextureObject, CachedTexture> textures = new Reference2ObjectOpenHashMap<>();
    private FboBackend fbos;
    private int framebuffer;
    private int fallbackTexture;
    private int maxLayers;
    private int boundArray;

    public boolean initialize() {
        var capabilities = GL.getCapabilities();

        if (!capabilities.OpenGL30 && !(capabilities.GL_EXT_texture_array && capabilities.GL_EXT_gpu_shader4)) {
            return false;
        }

        if (capabilities.OpenGL30 || capabilities.GL_ARB_framebuffer_object) {
            this.fbos = FboBackend.CORE;
        } else if (capabilities.GL_EXT_framebuffer_object) {
            this.fbos = FboBackend.EXT;
        } else {
            return false;
        }

        this.maxLayers = Math.min(GL11.glGetInteger(GL30C.GL_MAX_ARRAY_TEXTURE_LAYERS), MAX_LAYERS);
        if (this.maxLayers < 2) {
            return false;
        }
        int activeTexture = GL11.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        int previous = this.boundArray;
        try {
            this.fallbackTexture = GL11.glGenTextures();
            this.bindArray(this.fallbackTexture);
            GL11.glTexParameteri(GL30C.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL30C.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL30C.GL_TEXTURE_2D_ARRAY, GL12C.GL_TEXTURE_MAX_LEVEL, 0);
            GL12C.glTexImage3D(GL30C.GL_TEXTURE_2D_ARRAY, 0, GL11.GL_RGBA8, 1, 1, 1, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
        } finally {
            this.bindArray(previous);
            GL13.glActiveTexture(activeTexture);
        }
        this.framebuffer = fbos.genFramebuffers();
        return true;
    }

    public int bindFallback() {
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        int previous = this.boundArray;
        this.bindArray(this.fallbackTexture);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        return previous;
    }

    public void restore(int texture) {
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        this.bindArray(texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    private void bindArray(int texture) {
        GL11.glBindTexture(GL30C.GL_TEXTURE_2D_ARRAY, texture);
        this.boundArray = texture;
    }

    public static ITextureObject resolveTexture(ResourceLocation location) {
        Minecraft mc = Minecraft.getMinecraft();
        ITextureObject source = mc.getTextureManager().getTexture(location);
        if (source == null) {
            // Resource loading uses Minecraft's cache, unlike the raw GL pool operations.
            int cachedUnit = GlStateManager.getActiveTextureUnit();
            int cachedTexture = GlStateManager.getBoundTexture(GL13.GL_TEXTURE0);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int boundTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
            try {
                mc.getTextureManager().bindTexture(location);
                source = mc.getTextureManager().getTexture(location);
            } finally {
                GlStateManager.bindTexture(cachedTexture >= 0 ? cachedTexture : boundTexture);
                GlStateManager.setActiveTexture(cachedUnit);
            }
        }
        GL13.glActiveTexture(GL13.GL_TEXTURE0);

        return source;
    }

    public Selection select(ResourceLocation location, int frame) {
        ITextureObject source = resolveTexture(location);

        int sourceId = source.getGlTextureId();
        int generation = source instanceof AbstractTexture texture
                ? texture.argentum$getGeneration() : 0;
        CachedTexture cached = this.textures.get(source);
        if (cached != null && cached.sourceId == sourceId && cached.generation == generation) {
            Layer layer = cached.pool.getLayer(location, source, sourceId, generation, frame);
            return layer != null ? layer.selection : null;
        }

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sourceId);
        int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        int minFilter = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER);
        if (width <= 0 || height <= 0 || minFilter >= GL11.GL_NEAREST_MIPMAP_NEAREST) {
            return null;
        }

        PoolKey key = new PoolKey(width, height, minFilter,
                GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER),
                GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S),
                GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T)
        );
        Pool pool = this.pools.get(key);
        if (pool == null) {
            int capacity = Math.clamp(MAX_POOL_BYTES / Math.max(1L, (long)width * height * 4), 2, this.maxLayers);
            pool = new Pool(key, capacity);
            this.pools.put(key, pool);
        }
        this.textures.put(source, new CachedTexture(sourceId, generation, pool));
        Layer layer = pool.getLayer(location, source, sourceId, generation, frame);
        return layer != null ? layer.selection : null;
    }

    public void delete() {
        for (Pool pool : this.pools.values()) {
            GL11.glDeleteTextures(pool.texture);
        }
        this.pools.clear();
        this.textures.clear();
        this.boundArray = 0;
        if (this.fallbackTexture != 0) {
            GL11.glDeleteTextures(this.fallbackTexture);
            this.fallbackTexture = 0;
        }
        if (this.framebuffer != 0) {
            fbos.deleteFramebuffers(this.framebuffer);
            this.framebuffer = 0;
        }
        this.maxLayers = 0;
    }

    public record Selection(Pool pool, int layer) {
    }

    public final class Pool {
        private final Object2ObjectLinkedOpenHashMap<ResourceLocation, Layer> layers = new Object2ObjectLinkedOpenHashMap<>();
        private final PoolKey key;
        private final int texture;
        private final int capacity;

        private Pool(PoolKey key, int capacity) {
            this.key = key;
            this.capacity = capacity;
            int activeTexture = GL11.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            int previous = boundArray;
            try {
                this.texture = GL11.glGenTextures();
                bindArray(this.texture);
                GL11.glTexParameteri(GL30C.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, key.minFilter);
                GL11.glTexParameteri(GL30C.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, key.magFilter);
                GL11.glTexParameteri(GL30C.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_S, key.wrapS);
                GL11.glTexParameteri(GL30C.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_T, key.wrapT);
                GL11.glTexParameteri(GL30C.GL_TEXTURE_2D_ARRAY, GL12C.GL_TEXTURE_MAX_LEVEL, 0);
                GL12C.glTexImage3D(GL30C.GL_TEXTURE_2D_ARRAY, 0, GL11.GL_RGBA8,
                        key.width, key.height, capacity, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L
                );
            } finally {
                bindArray(previous);
                GL13.glActiveTexture(activeTexture);
            }
        }

        public int bind() {
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            int previous = boundArray;
            bindArray(this.texture);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            return previous;
        }

        public void restore(int texture) {
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            bindArray(texture);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
        }

        private Layer getLayer(ResourceLocation location, ITextureObject source, int sourceId, int generation, int frame) {
            Layer layer = this.layers.getAndMoveToLast(location);
            if (layer != null && layer.source == source && layer.sourceId == sourceId && layer.generation == generation) {
                layer.frame = frame;
                return layer;
            }
            if (layer == null) {
                int index = this.layers.size();
                if (index == this.capacity) {
                    ObjectIterator<Layer> iterator = this.layers.values().iterator();
                    while (iterator.hasNext()) {
                        Layer candidate = iterator.next();
                        if (candidate.frame != frame) {
                            index = candidate.index;
                            iterator.remove();
                            break;
                        }
                    }
                    if (index == this.capacity) {
                        return null;
                    }
                }
                layer = new Layer(index, new Selection(this, index));
                this.layers.put(location, layer);
            }
            if (!copy(sourceId, layer.index)) {
                return null;
            }
            layer.source = source;
            layer.sourceId = sourceId;
            layer.generation = generation;
            layer.frame = frame;
            return layer;
        }

        private boolean copy(int sourceTexture, int layer) {
            int previousFramebuffer = GL11.glGetInteger(GL30C.GL_FRAMEBUFFER_BINDING);
            int previousReadFramebuffer = fbos == FboBackend.CORE
                    ? GL11.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING) : previousFramebuffer;
            int activeTexture = GL11.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            int previousArray = boundArray;
            try {
                bindFramebuffer(framebuffer);
                attachTexture(sourceTexture);
                if (!isFramebufferComplete()) {
                    return false;
                }
                bindArray(this.texture);
                GL12C.glCopyTexSubImage3D(GL30C.GL_TEXTURE_2D_ARRAY, 0, 0, 0, layer, 0, 0, this.key.width, this.key.height);
                return true;
            } finally {
                bindArray(previousArray);
                GL13.glActiveTexture(activeTexture);
                bindFramebuffer(previousFramebuffer);
                if (fbos == FboBackend.CORE) {
                    fbos.bindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, previousReadFramebuffer);
                }
            }
        }

    }

    private void bindFramebuffer(int framebuffer) {
        fbos.bindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
    }

    private void attachTexture(int texture) {
        fbos.framebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
    }

    private boolean isFramebufferComplete() {
        return fbos.checkFramebufferStatus(GL30C.GL_FRAMEBUFFER) == GL30C.GL_FRAMEBUFFER_COMPLETE;
    }

    private interface FboBackend {
        int genFramebuffers();
        void deleteFramebuffers(int framebuffer);
        void bindFramebuffer(int target, int framebuffer);
        int checkFramebufferStatus(int target);
        void framebufferTexture2D(int target, int attachment, int textarget, int texture, int level);

        FboBackend CORE = new FboBackend() {
            @Override
            public int genFramebuffers() {
                return GL30C.glGenFramebuffers();
            }

            @Override
            public void deleteFramebuffers(int framebuffer) {
                GL30C.glDeleteFramebuffers(framebuffer);
            }

            @Override
            public int checkFramebufferStatus(int target) {
                return GL30C.glCheckFramebufferStatus(target);
            }

            @Override
            public void bindFramebuffer(int target, int framebuffer) {
                GL30C.glBindFramebuffer(target, framebuffer);
            }

            @Override
            public void framebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {
                GL30C.glFramebufferTexture2D(target, attachment, textarget, texture, level);
            }
        };

        FboBackend EXT = new FboBackend() {
            @Override
            public int genFramebuffers() {
                return EXTFramebufferObject.glGenFramebuffersEXT();
            }

            @Override
            public void deleteFramebuffers(int framebuffer) {
                EXTFramebufferObject.glDeleteFramebuffersEXT(framebuffer);
            }

            @Override
            public int checkFramebufferStatus(int target) {
                return EXTFramebufferObject.glCheckFramebufferStatusEXT(target);
            }

            @Override
            public void bindFramebuffer(int target, int framebuffer) {
                EXTFramebufferObject.glBindFramebufferEXT(target, framebuffer);
            }

            @Override
            public void framebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {
                EXTFramebufferObject.glFramebufferTexture2DEXT(target, attachment, textarget, texture, level);
            }
        };
    }

    private record PoolKey(int width, int height, int minFilter, int magFilter, int wrapS, int wrapT) {
    }

    private record CachedTexture(int sourceId, int generation, Pool pool) {
    }

    private static final class Layer {
        private final int index;
        private final Selection selection;
        private ITextureObject source;
        private int sourceId = -1;
        private int generation = -1;
        private int frame;

        private Layer(int index, Selection selection) {
            this.index = index;
            this.selection = selection;
        }
    }
}
