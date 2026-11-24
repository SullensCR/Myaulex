package myau.argentum.render.terrain;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
/** Keeps vanilla utility callers valid without allocating or scheduling vanilla terrain. */
public final class NoopRenderChunkStorage extends ViewFrustum {
    public NoopRenderChunkStorage(World world,int distance,RenderGlobal renderer,IRenderChunkFactory factory){super(world,distance,renderer,factory);}
    @Override protected void createRenderChunks(IRenderChunkFactory factory){renderChunks=new RenderChunk[0];}
    @Override public void updateChunkPositions(double x,double z){}
    @Override public void markBlocksForUpdate(int a,int b,int c,int d,int e,int f){}
    @Override public RenderChunk getRenderChunk(BlockPos pos){return null;}
}
