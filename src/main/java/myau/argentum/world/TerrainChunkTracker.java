package myau.argentum.world;
import org.embeddedt.embeddium.impl.render.chunk.map.ChunkTracker;
import org.embeddedt.embeddium.impl.util.PositionUtil;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
/** Data events include columns that are not yet ready for traversal. Client thread only. */
public final class TerrainChunkTracker extends ChunkTracker {
    private final LongOpenHashSet changed=new LongOpenHashSet();
    public void dataChanged(int x,int z){changed.add(PositionUtil.packChunk(x,z));}
    public void drainDataChanges(ChunkEventHandler consumer){forEachChunk(changed,consumer);changed.clear();}
}
