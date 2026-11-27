package myau.argentum.render.entity;

import it.unimi.dsi.fastutil.objects.Reference2ReferenceOpenHashMap;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.boss.EntityDragon;
import net.minecraft.entity.boss.EntityWither;
import net.minecraft.entity.monster.EntityGuardian;
import net.minecraft.util.AxisAlignedBB;
import org.embeddedt.embeddium.impl.render.chunk.ChunkRenderMatrices;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;

import java.nio.FloatBuffer;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Deferred hardware occlusion queries for ordinary entities. A frame issues queries for boxes that are proven on
 * screen and behind existing depth; a later frame may hide an entity only while the result of the previous query
 * still covers its current box and the current eye position. Queries never hide the camera entity, exempt entities
 * or entities in sections that the terrain owner no longer renders.
 */
public final class EntityOcclusionCuller {
    private static final double RENDER_MARGIN=0.5D;
    private static final double MOTION_MARGIN=0.1D;
    private static final double EYE_TOLERANCE=0.1D;
    private static final double MAX_BOX_VOLUME=64.0D*64.0D*64.0D;
    private static final int STALE_FRAMES=120;

    private final Predicate<AxisAlignedBB> sectionVisible;
    private final Map<Entity,Query> queries=new Reference2ReferenceOpenHashMap<>();
    private final Matrix4f viewProjection=new Matrix4f();
    private final FrustumIntersection frustum=new FrustumIntersection();
    private final Vector3f eye=new Vector3f();
    private final FloatBuffer boxVertices=BufferUtils.createFloatBuffer(18*3);
    private long frame;
    private int queryMode;
    private int previousProgram;
    private int previousVao;
    private int previousArrayBuffer;
    private boolean previousTexture2d;
    private boolean previousAlpha;
    private boolean previousCull;
    private boolean previousDepthMask;
    private boolean previousColorMaskRed;
    private boolean previousColorMaskGreen;
    private boolean previousColorMaskBlue;
    private boolean previousColorMaskAlpha;

    public EntityOcclusionCuller(Predicate<AxisAlignedBB> sectionVisible){
        this.sectionVisible=java.util.Objects.requireNonNull(sectionVisible);
    }

    public void prepare(List<Entity> entities,Entity camera,float tickDelta,ChunkRenderMatrices matrices,
            double cameraX,double cameraY,double cameraZ,EntityCullingOptions options){
        if(!options.enabled()||matrices==null||!graphicsAvailable()){
            clear();
            return;
        }

        frustum.set(matrices.projection().mul(matrices.modelView(),viewProjection));
        matrices.modelView().originAffine(eye);
        double eyeX=cameraX+eye.x,eyeY=cameraY+eye.y,eyeZ=cameraZ+eye.z;

        long now=System.nanoTime()/1_000_000L;
        frame++;
        if(queryMode==0)queryMode=GL.getCapabilities().OpenGL33?GL33C.GL_ANY_SAMPLES_PASSED:GL15C.GL_SAMPLES_PASSED;

        boolean queryPass=false;
        try {
            for(Entity entity:entities){
                Query query=queries.get(entity);
                if(query!=null){
                    query.lastSeenFrame=frame;
                    query.culled=false;
                    poll(query);
                }

                AxisAlignedBB shape=entity.getEntityBoundingBox();
                if(!isCullable(entity,camera,shape))continue;

                double offsetX=(entity.prevPosX-entity.posX)*(1.0D-tickDelta);
                double offsetY=(entity.prevPosY-entity.posY)*(1.0D-tickDelta);
                double offsetZ=(entity.prevPosZ-entity.posZ)*(1.0D-tickDelta);
                double minX=shape.minX+offsetX,minY=shape.minY+offsetY,minZ=shape.minZ+offsetZ;
                double maxX=shape.maxX+offsetX,maxY=shape.maxY+offsetY,maxZ=shape.maxZ+offsetZ;

                if(query!=null){
                    query.culled=query.occluded
                        &&query.result.covers(eyeX,eyeY,eyeZ,EYE_TOLERANCE,minX,minY,minZ,maxX,maxY,maxZ);
                    if(deferRefresh(query.pending,query.occluded,now-query.issuedAt,options.intervalMs(),
                            query.result.covers(eyeX,eyeY,eyeZ,EYE_TOLERANCE/2.0D,minX,minY,minZ,maxX,maxY,maxZ))){
                        continue;
                    }
                }

                double motion=MOTION_MARGIN+Math.max(Math.abs(entity.posX-entity.prevPosX),
                    Math.max(Math.abs(entity.posY-entity.prevPosY),Math.abs(entity.posZ-entity.prevPosZ)));
                minX-=motion;minY-=motion;minZ-=motion;maxX+=motion;maxY+=motion;maxZ+=motion;

                // A box partly off screen draws no samples there, so only a box fully on screen can be proven hidden.
                if(frustum.intersectAab(
                        (float)(minX-RENDER_MARGIN-cameraX),(float)(minY-RENDER_MARGIN-cameraY),(float)(minZ-RENDER_MARGIN-cameraZ),
                        (float)(maxX+RENDER_MARGIN-cameraX),(float)(maxY+RENDER_MARGIN-cameraY),(float)(maxZ+RENDER_MARGIN-cameraZ))
                        !=FrustumIntersection.INSIDE){
                    continue;
                }

                if(query==null){
                    query=new Query();
                    query.lastSeenFrame=frame;
                    queries.put(entity,query);
                }
                if(!queryPass){
                    beginQueryPass();
                    queryPass=true;
                }
                query.issued.set(eyeX,eyeY,eyeZ,minX,minY,minZ,maxX,maxY,maxZ);
                issue(query,cameraX,cameraY,cameraZ);
                query.issuedAt=now;
            }
        } finally {
            if(queryPass)endQueryPass();
        }

        if(frame%STALE_FRAMES==0)removeStaleQueries();
    }

    public boolean isVisible(Entity entity){
        Query query=queries.get(entity);
        return query==null||!query.culled;
    }

    public void clear(){
        for(Query query:queries.values())if(query.id!=0)GL15C.glDeleteQueries(query.id);
        queries.clear();
    }

    /** Whether the box may be considered for occlusion at all; exempt entities always draw. */
    static boolean isCullableBox(AxisAlignedBB box,boolean cameraEntity,boolean dead,boolean ignoreFrustumCheck,
            boolean exempt,boolean sectionVisible){
        if(cameraEntity||dead||ignoreFrustumCheck||exempt)return false;
        if(!isFinite(box))return false;
        double volume=volume(box);
        return volume>0.0D&&volume<=MAX_BOX_VOLUME&&sectionVisible;
    }

    public static boolean isFinite(AxisAlignedBB box){
        return Double.isFinite(box.minX)&&Double.isFinite(box.minY)&&Double.isFinite(box.minZ)
            &&Double.isFinite(box.maxX)&&Double.isFinite(box.maxY)&&Double.isFinite(box.maxZ);
    }

    static double volume(AxisAlignedBB box){
        return (box.maxX-box.minX)*(box.maxY-box.minY)*(box.maxZ-box.minZ);
    }

    /**
     * Keep the last result instead of starting another query while one is pending, or while the previous result is
     * still fresh and either proves the entity visible or still covers its moved box.
     */
    static boolean deferRefresh(boolean pending,boolean occluded,long elapsedMs,long intervalMs,boolean stillCovers){
        if(pending)return true;
        return elapsedMs<intervalMs&&(!occluded||stillCovers);
    }

    private boolean isCullable(Entity entity,Entity camera,AxisAlignedBB box){
        boolean exempt=entity instanceof EntityDragon||entity instanceof EntityWither
            ||(entity instanceof EntityLiving living&&living.getLeashed())
            ||(entity instanceof EntityGuardian guardian&&guardian.hasTargetedEntity())
            ||myau.argentum.render.blockentity.BakedItemFrames.fullyBaked(entity);
        return isCullableBox(box,entity==camera,entity.isDead,entity.ignoreFrustumCheck,exempt,sectionVisible.test(box));
    }

    private void poll(Query query){
        if(query.pending&&GL15C.glGetQueryObjecti(query.id,GL15C.GL_QUERY_RESULT_AVAILABLE)!=0){
            query.occluded=GL15C.glGetQueryObjecti(query.id,GL15C.GL_QUERY_RESULT)==0;
            query.pending=false;
            Snapshot result=query.result;
            query.result=query.issued;
            query.issued=result;
        }
    }

    private void issue(Query query,double cameraX,double cameraY,double cameraZ){
        if(query.id==0)query.id=GL15C.glGenQueries();

        GL15C.glBeginQuery(queryMode,query.id);
        Snapshot box=query.issued;
        writeBox(box.minX-RENDER_MARGIN-cameraX,box.minY-RENDER_MARGIN-cameraY,box.minZ-RENDER_MARGIN-cameraZ,
            box.maxX+RENDER_MARGIN-cameraX,box.maxY+RENDER_MARGIN-cameraY,box.maxZ+RENDER_MARGIN-cameraZ);
        GL11.glDrawArrays(GL11.GL_QUAD_STRIP,0,18);
        GL15C.glEndQuery(queryMode);
        query.pending=true;
    }

    private static boolean graphicsAvailable(){
        try{
            return GL.getCapabilities().OpenGL15;
        }catch(IllegalStateException noContext){
            return false;
        }
    }

    private void beginQueryPass(){
        previousProgram=GL11.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        previousVao=GL11.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
        previousArrayBuffer=GL11.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        previousTexture2d=GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        previousAlpha=GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        previousCull=GL11.glIsEnabled(GL11.GL_CULL_FACE);
        previousDepthMask=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        var colorMask=BufferUtils.createByteBuffer(4);
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK,colorMask);
        previousColorMaskRed=colorMask.get(0)!=0;
        previousColorMaskGreen=colorMask.get(1)!=0;
        previousColorMaskBlue=colorMask.get(2)!=0;
        previousColorMaskAlpha=colorMask.get(3)!=0;

        GL20C.glUseProgram(0);
        // Query geometry is submitted through client arrays, which a bound vertex array object would ignore, and a
        // bound array buffer would turn the client pointer into an offset.
        if(previousVao!=0)GL30C.glBindVertexArray(0);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,0);
        GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
        GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
        GL11.glDisableClientState(GL11.GL_INDEX_ARRAY);
        GL11.glDisableClientState(GL11.GL_EDGE_FLAG_ARRAY);
        int textureUnits=GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS);
        for(int unit=0;unit<textureUnits;unit++){
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0+unit);
            GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        }
        GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        boxVertices.clear();
        boxVertices.limit(boxVertices.capacity());
        GL11.glVertexPointer(3,GL11.GL_FLOAT,0,boxVertices);
        // Sampled visibility must depend on depth only, never on a sampler, alpha test or culling of the query box.
        GlStateManager.disableTexture2D();
        GlStateManager.disableAlpha();
        GlStateManager.disableCull();
        GlStateManager.depthMask(false);
        GlStateManager.colorMask(false,false,false,false);
    }

    private void endQueryPass(){
        GL20C.glUseProgram(previousProgram);
        GL11.glPopClientAttrib();
        if(previousVao!=0)GL30C.glBindVertexArray(previousVao);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,previousArrayBuffer);
        if(previousTexture2d)GlStateManager.enableTexture2D();else GlStateManager.disableTexture2D();
        GlStateManager.depthMask(previousDepthMask);
        GlStateManager.colorMask(previousColorMaskRed,previousColorMaskGreen,previousColorMaskBlue,previousColorMaskAlpha);
        if(previousAlpha)GlStateManager.enableAlpha();else GlStateManager.disableAlpha();
        if(previousCull)GlStateManager.enableCull();else GlStateManager.disableCull();
    }

    private void removeStaleQueries(){
        Iterator<Map.Entry<Entity,Query>> iterator=queries.entrySet().iterator();
        while(iterator.hasNext()){
            Query query=iterator.next().getValue();
            if(frame-query.lastSeenFrame>STALE_FRAMES){
                if(query.id!=0)GL15C.glDeleteQueries(query.id);
                iterator.remove();
            }
        }
    }

    private void writeBox(double minX,double minY,double minZ,double maxX,double maxY,double maxZ){
        boxVertices.clear();
        vertex(maxX,maxY,maxZ);
        vertex(maxX,maxY,minZ);
        vertex(minX,maxY,maxZ);
        vertex(minX,maxY,minZ);
        vertex(minX,minY,maxZ);
        vertex(minX,minY,minZ);
        vertex(minX,maxY,minZ);
        vertex(minX,minY,minZ);
        vertex(maxX,maxY,minZ);
        vertex(maxX,minY,minZ);
        vertex(maxX,maxY,maxZ);
        vertex(maxX,minY,maxZ);
        vertex(minX,maxY,maxZ);
        vertex(minX,minY,maxZ);
        vertex(minX,minY,maxZ);
        vertex(maxX,minY,maxZ);
        vertex(minX,minY,minZ);
        vertex(maxX,minY,minZ);
        boxVertices.flip();
    }

    private void vertex(double x,double y,double z){
        boxVertices.put((float)x).put((float)y).put((float)z);
    }

    private static final class Query {
        private int id;
        private boolean pending;
        private boolean occluded;
        private boolean culled;
        private long issuedAt;
        private long lastSeenFrame;
        private Snapshot issued=new Snapshot();
        private Snapshot result=new Snapshot();
    }

    /** The eye position and box a query result was produced for. */
    static final class Snapshot {
        private double eyeX,eyeY,eyeZ;
        private double minX,minY,minZ,maxX,maxY,maxZ;

        void set(double eyeX,double eyeY,double eyeZ,double minX,double minY,double minZ,double maxX,double maxY,double maxZ){
            this.eyeX=eyeX;this.eyeY=eyeY;this.eyeZ=eyeZ;
            this.minX=minX;this.minY=minY;this.minZ=minZ;
            this.maxX=maxX;this.maxY=maxY;this.maxZ=maxZ;
        }

        /** A result only applies to the same eye and a box it fully contains. */
        boolean covers(double eyeX,double eyeY,double eyeZ,double tolerance,
                double minX,double minY,double minZ,double maxX,double maxY,double maxZ){
            double dx=eyeX-this.eyeX,dy=eyeY-this.eyeY,dz=eyeZ-this.eyeZ;
            return dx*dx+dy*dy+dz*dz<=tolerance*tolerance
                &&minX>=this.minX&&minY>=this.minY&&minZ>=this.minZ
                &&maxX<=this.maxX&&maxY<=this.maxY&&maxZ<=this.maxZ;
        }
    }
}
