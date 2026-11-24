package myau.argentum.world.cloned;

import it.unimi.dsi.fastutil.longs.Long2ReferenceLinkedOpenHashMap;
import org.embeddedt.embeddium.impl.util.PositionUtil;

import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

public final class ClonedChunkSectionCache {
    private static final int MAX_SIZE = 2048;

    private final World world;
    private final Long2ReferenceLinkedOpenHashMap<ClonedChunkSection> sections = new Long2ReferenceLinkedOpenHashMap<>();

    public ClonedChunkSectionCache(World world) {
        this.world = world;
    }

    ClonedChunkSection acquire(int x, int y, int z) {
        long key = PositionUtil.packSection(x, y, z);
        ClonedChunkSection section = this.sections.getAndMoveToLast(key);

        if (section == null) {
            if (getLoadedChunk(this.world, x, z) == null) {
                return null;
            }
            section = new ClonedChunkSection(this.world, x, y, z);
            if (this.sections.size() >= MAX_SIZE) {
                this.sections.removeFirst();
            }
            this.sections.putAndMoveToLast(key, section);
        }

        return section;
    }

    static Chunk getLoadedChunk(World world, int x, int z) {
        if (!world.getChunkProvider().chunkExists(x, z)) {
            return null;
        }
        // Client chunkExists always returns true, but provideChunk returns an EmptyChunk for missing columns.
        Chunk chunk = world.getChunkFromChunkCoords(x, z);
        return chunk.isEmpty() ? null : chunk;
    }

    public void invalidate(int x, int y, int z) {
        this.sections.remove(PositionUtil.packSection(x, y, z));
    }
}
