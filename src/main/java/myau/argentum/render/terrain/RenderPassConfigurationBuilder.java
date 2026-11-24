package myau.argentum.render.terrain;

import it.unimi.dsi.fastutil.objects.Reference2ReferenceOpenHashMap;
import org.embeddedt.embeddium.impl.render.chunk.RenderPassConfiguration;
import org.embeddedt.embeddium.impl.render.chunk.compile.sorting.QuadPrimitiveType;
import org.embeddedt.embeddium.impl.render.chunk.terrain.TerrainRenderPass;
import org.embeddedt.embeddium.impl.render.chunk.terrain.TerrainRenderPass.PipelineState;
import org.embeddedt.embeddium.impl.render.chunk.terrain.material.Material;
import org.embeddedt.embeddium.impl.render.chunk.terrain.material.parameters.AlphaCutoffParameter;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.ChunkVertexType;

import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureManager;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public class RenderPassConfigurationBuilder {
    public static final Object DECAL = new Object();
    public static final Object UNMIPPED_SOLID = new Object();

    private static final TerrainRenderPass.PipelineState DISABLE_BLEND_PIPELINE_STATE = new PipelineState() {
        @Override
        public void setup() {
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_ALPHA_TEST);
        }

        @Override
        public void clear() {
            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_ALPHA_TEST);
        }
    };

    private static final TerrainRenderPass.PipelineState DECAL_PIPELINE_STATE = new PipelineState() {
        @Override
        public void setup() {
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_ALPHA_TEST);
            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_POLYGON_OFFSET_FILL);
            org.lwjgl.opengl.GL11.glPolygonOffset(-1.0F,-1.0F);
        }

        @Override
        public void clear() {
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_POLYGON_OFFSET_FILL);
            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_ALPHA_TEST);
        }
    };

    private static final TerrainRenderPass.PipelineState UNMIPPED_PIPELINE_STATE = new PipelineState() {
        private int minFilter,magFilter,unit;
        @Override public void setup() {
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_ALPHA_TEST);
            unit=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
            org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
            minFilter=org.lwjgl.opengl.GL11.glGetTexParameteri(3553,10241);
            magFilter=org.lwjgl.opengl.GL11.glGetTexParameteri(3553,10240);
            org.lwjgl.opengl.GL11.glTexParameteri(3553,10241,9728);
            org.lwjgl.opengl.GL11.glTexParameteri(3553,10240,9728);
        }

        @Override
        public void clear() {
            org.lwjgl.opengl.GL11.glTexParameteri(3553,10241,minFilter);
            org.lwjgl.opengl.GL11.glTexParameteri(3553,10240,magFilter);
            org.lwjgl.opengl.GL13.glActiveTexture(unit);
            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_ALPHA_TEST);
        }
    };

    private static TerrainRenderPass.TerrainRenderPassBuilder builderForRenderType(boolean disableBlend, ChunkVertexType vertexType, Map<String, String> extraDefines) {
        var builder = TerrainRenderPass.builder();
        builder.pipelineState(disableBlend ? DISABLE_BLEND_PIPELINE_STATE : TerrainRenderPass.PipelineState.DEFAULT);
        builder.vertexType(vertexType).primitiveType(QuadPrimitiveType.TRIANGULATED).extraDefines(extraDefines);
        return builder;
    }

    public static RenderPassConfiguration<?> build(ChunkVertexType vertexType, boolean translucencySorting, int chunkFadeInDuration, boolean separateCutout) {
        Map<String, String> extraDefines = chunkFadeInDuration > 0
                ? Map.of("CHUNK_FADE_IN_DURATION_MS", Integer.toString(chunkFadeInDuration))
                : Map.of();
        TerrainRenderPass solidPass = builderForRenderType(true, vertexType, extraDefines)
                .name("solid")
                .fragmentDiscard(false)
                .useReverseOrder(false)
                .build();
        TerrainRenderPass cutoutMippedPass = builderForRenderType(true, vertexType, extraDefines)
                .name("cutout_mipped")
                .fragmentDiscard(true)
                .useReverseOrder(false)
                .build();
        TerrainRenderPass cutoutPass = !separateCutout ? cutoutMippedPass : builderForRenderType(true, vertexType, extraDefines)
                .pipelineState(UNMIPPED_PIPELINE_STATE)
                .name("cutout")
                .fragmentDiscard(true)
                .useReverseOrder(false)
                .build();
        TerrainRenderPass decalPass = builderForRenderType(true, vertexType, extraDefines)
                .pipelineState(DECAL_PIPELINE_STATE)
                .name("decal")
                .fragmentDiscard(true)
                .useReverseOrder(false)
                .build();
        TerrainRenderPass translucentPass = builderForRenderType(false, vertexType, extraDefines)
                .name("translucent")
                .fragmentDiscard(false)
                .useReverseOrder(true)
                .useTranslucencySorting(translucencySorting)
                .build();
        Material translucentMaterial = new Material(translucentPass, AlphaCutoffParameter.ZERO, true);
        Material solidMaterial = new Material(solidPass, AlphaCutoffParameter.ZERO, true);
        Material cutoutMippedMaterial = new Material(cutoutMippedPass, AlphaCutoffParameter.ONE_TENTH, true);
        Material cutoutMaterial = new Material(cutoutPass, AlphaCutoffParameter.ONE_TENTH, false);
        Material decalMaterial = new Material(decalPass, AlphaCutoffParameter.ONE_TENTH, false);

        Map<Object, Collection<TerrainRenderPass>> vanillaRenderStages = new Reference2ReferenceOpenHashMap<>();
        vanillaRenderStages.put(EnumWorldBlockLayer.SOLID, separateCutout
                ? List.of(solidPass, cutoutMippedPass, cutoutPass, decalPass)
                : List.of(solidPass, cutoutMippedPass, decalPass));
        vanillaRenderStages.put(EnumWorldBlockLayer.TRANSLUCENT, List.of(translucentPass));

        Map<Object, Material> renderTypeToMaterialMap = new Reference2ReferenceOpenHashMap<>();
        renderTypeToMaterialMap.put(EnumWorldBlockLayer.SOLID, solidMaterial);
        renderTypeToMaterialMap.put(EnumWorldBlockLayer.CUTOUT, cutoutMaterial);
        renderTypeToMaterialMap.put(EnumWorldBlockLayer.CUTOUT_MIPPED, cutoutMippedMaterial);
        renderTypeToMaterialMap.put(EnumWorldBlockLayer.TRANSLUCENT, translucentMaterial);
        renderTypeToMaterialMap.put(DECAL, decalMaterial);
        renderTypeToMaterialMap.put(UNMIPPED_SOLID, new Material(solidPass, AlphaCutoffParameter.ZERO, false));

        return new RenderPassConfiguration<>(renderTypeToMaterialMap, vanillaRenderStages, solidMaterial, cutoutMippedMaterial, translucentMaterial);
    }
}
