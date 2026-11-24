package net.minecraft.client.renderer.chunk;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.concurrent.locks.ReentrantLock;
import net.minecraft.client.renderer.RegionRenderCacheBuilder;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumWorldBlockLayer;
import org.junit.Test;

public class ChunkTransparencyTaskTest {
    @Test public void startedButEmptyLayerDoesNotCreateAnUploadTask() throws Exception {
        CompiledChunk compiled = new CompiledChunk();
        compiled.setLayerStarted(EnumWorldBlockLayer.TRANSLUCENT);
        assertNull(chunk(compiled).makeCompileTaskTransparency());
    }

    @Test public void missingSnapshotAndDummyChunksDoNotCreateTasks() throws Exception {
        CompiledChunk compiled = new CompiledChunk();
        compiled.setLayerUsed(EnumWorldBlockLayer.TRANSLUCENT);
        assertNull(chunk(compiled).makeCompileTaskTransparency());
        assertNull(chunk(CompiledChunk.DUMMY).makeCompileTaskTransparency());
    }

    @Test public void emptySortRequestDoesNotCancelAnUploadingRebuild() throws Exception {
        RenderChunk chunk = chunk(new CompiledChunk());
        ChunkCompileTaskGenerator rebuilding = chunk.makeCompileTaskChunk();
        rebuilding.setStatus(ChunkCompileTaskGenerator.Status.UPLOADING);
        assertNull(chunk.makeCompileTaskTransparency());
        assertFalse(rebuilding.isFinished());
        assertEquals(ChunkCompileTaskGenerator.Status.UPLOADING, rebuilding.getStatus());
    }

    @Test public void validSnapshotResortsIntoFreshAndReusedBuildersWithoutChangingCpuPositions() throws Exception {
        for (boolean reused : new boolean[]{false, true}) {
            CompiledChunk compiled = populated();
            int[] original = compiled.getState().getRawBuffer().clone();
            RenderChunk chunk = chunk(compiled);
            ChunkCompileTaskGenerator task = chunk.makeCompileTaskTransparency();
            assertNotNull(task);
            assertSame(compiled, task.getCompiledChunk());
            RegionRenderCacheBuilder builders = new RegionRenderCacheBuilder();
            WorldRenderer renderer = builders.getWorldRendererByLayer(EnumWorldBlockLayer.TRANSLUCENT);
            if (reused) {
                renderer.begin(7, DefaultVertexFormats.BLOCK);
                renderer.addVertexData(original);
                renderer.finishDrawing();
                renderer.getByteBuffer().position(24);
                renderer.reset();
            }
            task.setRegionRenderCacheBuilder(builders);
            chunk.resortTransparency(8, 65, 8, task);
            ByteBuffer data = renderer.getByteBuffer();
            assertEquals(0, data.position());
            assertEquals(4 * 28, data.remaining());
            assertArrayEquals(original, compiled.getState().getRawBuffer());
        }
    }

    @Test public void skippedResortLeavesAnInvalidRawBufferThatIsNeverUploaded() throws Exception {
        RenderChunk chunk = chunk(new CompiledChunk());
        RegionRenderCacheBuilder builders = new RegionRenderCacheBuilder();
        ChunkCompileTaskGenerator task = new ChunkCompileTaskGenerator(chunk,
                ChunkCompileTaskGenerator.Type.RESORT_TRANSPARENCY);
        task.setCompiledChunk(chunk.compiledChunk);
        task.setRegionRenderCacheBuilder(builders);
        chunk.resortTransparency(0, 0, 0, task);
        ByteBuffer untouched = builders.getWorldRendererByLayer(EnumWorldBlockLayer.TRANSLUCENT).getByteBuffer();
        assertNotEquals(0, untouched.remaining() % 28);
        assertNull(chunk.makeCompileTaskTransparency());
    }

    @Test public void taskUsesTheSameSnapshotThatWasValidated() throws Exception {
        WorldRenderer.State validState = populated().getState();
        RenderChunk[] owner = new RenderChunk[1];
        CompiledChunk validated = new CompiledChunk() {
            @Override public WorldRenderer.State getState() {
                owner[0].compiledChunk = new CompiledChunk();
                return validState;
            }
        };
        validated.setLayerUsed(EnumWorldBlockLayer.TRANSLUCENT);
        owner[0] = chunk(validated);
        ChunkCompileTaskGenerator task = owner[0].makeCompileTaskTransparency();
        assertNotNull(task);
        assertSame(validated, task.getCompiledChunk());
        assertNotSame(owner[0].compiledChunk, task.getCompiledChunk());
    }

    private static CompiledChunk populated() {
        WorldRenderer renderer = new WorldRenderer(64);
        renderer.begin(7, DefaultVertexFormats.BLOCK);
        renderer.addVertexData(new int[28]);
        CompiledChunk compiled = new CompiledChunk();
        compiled.setLayerStarted(EnumWorldBlockLayer.TRANSLUCENT);
        compiled.setLayerUsed(EnumWorldBlockLayer.TRANSLUCENT);
        compiled.setState(renderer.getVertexState());
        renderer.finishDrawing();
        return compiled;
    }

    private static RenderChunk chunk(CompiledChunk compiled) throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        RenderChunk chunk = (RenderChunk)((sun.misc.Unsafe)field.get(null)).allocateInstance(RenderChunk.class);
        Field lock = RenderChunk.class.getDeclaredField("lockCompileTask");
        lock.setAccessible(true);
        lock.set(chunk, new ReentrantLock());
        Field position = RenderChunk.class.getDeclaredField("position");
        position.setAccessible(true);
        position.set(chunk, new BlockPos(8, 64, 8));
        chunk.compiledChunk = compiled;
        return chunk;
    }
}
