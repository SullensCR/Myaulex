package myau.argentum.render.terrain;

import org.embeddedt.embeddium.impl.render.chunk.compile.*;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** One generation owns every native output until upload or terminal discard. */
public final class TerrainBuildOwnership {
    private final Set<ChunkTaskOutput> pending=ConcurrentHashMap.newKeySet();
    private volatile boolean retired;
    public boolean retired(){return retired;}
    public int pendingCount(){return pending.size();}
    public synchronized ChunkBuildOutput own(ChunkBuildOutput output){
        if(output==null)return null;
        if(retired){output.delete();return null;}
        var owned=new ChunkBuildOutput(output.render,output.info,output.meshes,output.buildTime){
            private boolean deleted;
            @Override public synchronized void delete(){if(!deleted){deleted=true;try{output.delete();}finally{pending.remove(this);}}}
        };
        pending.add(owned);return owned;
    }
    public synchronized ChunkSortOutput own(ChunkSortOutput output){
        if(output==null)return null;
        if(retired){output.delete();return null;}
        var owned=new ChunkSortOutput(output.render,output.buildTime,output.meshes){
            private boolean deleted;
            @Override public synchronized void delete(){if(!deleted){deleted=true;try{output.delete();}finally{pending.remove(this);}}}
        };
        pending.add(owned);return owned;
    }
    public synchronized void retire(){retired=true;}
    /** Only after the builder has joined workers. Also releases outputs lost by a failed upload. */
    public synchronized void discard(){
        Throwable failure=null;
        for(var output:pending.toArray(ChunkTaskOutput[]::new))try{output.delete();}
        catch(RuntimeException|Error exception){if(failure==null)failure=exception;else if(failure!=exception)failure.addSuppressed(exception);}
        if(failure instanceof RuntimeException exception)throw exception;
        if(failure instanceof Error error)throw error;
    }
}
