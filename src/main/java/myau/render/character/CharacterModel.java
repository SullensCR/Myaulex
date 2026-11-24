package myau.render.character;

import myau.platform.math.Matrix4f;
import myau.render.model.PlayerModelScale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemTool;
import net.minecraft.item.ItemHoe;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.client.resources.model.IBakedModel;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL14;

import java.awt.image.BufferedImage;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.*;

/** Skinned glTF character body. Pose evaluation is CPU-only; GL is touched only while drawing. */
public final class CharacterModel extends ModelPlayer implements AutoCloseable {
    private static final float ROOT_Y=1.5078125f;
    private final CharacterAsset asset;
    private final CharacterController controller;
    private final Matrix4f[] world;
    private final Matrix4f[][] skin;
    private final float[] itemGripOffset=new float[3];
    private final FloatBuffer socketBuffer=GLAllocation.createDirectFloatBuffer(16);
    private final Matrix4f local=new Matrix4f(), tmp=new Matrix4f(), tmp2=new Matrix4f(), socketMatrix=new Matrix4f(), outputBasis=new Matrix4f();
    private final Matrix4f blended=new Matrix4f(), normalMatrix=new Matrix4f();
    private final float[][] vertices;
    private final boolean[][] soleVertices;
    private final FloatBuffer[] vertexBuffers;
    private final IntBuffer[] indexBuffers;
    private final List<DynamicTexture> textures=new ArrayList<>();
    private final int[] textureIds;
    private final int[] drawOrder;
    private float previewYaw,previewPitch;
    private boolean closed;

    CharacterModel(CharacterAsset asset,CharacterController controller) {
        super(0.0f,false);
        this.asset=asset; this.controller=controller;
        world=new Matrix4f[asset.nodes.length]; for(int i=0;i<world.length;i++)world[i]=new Matrix4f();
        skin=new Matrix4f[asset.skins.length][];
        for(int i=0;i<skin.length;i++){skin[i]=new Matrix4f[asset.skins[i].joints().length];for(int j=0;j<skin[i].length;j++)skin[i][j]=new Matrix4f();}
        vertices=new float[asset.primitives.size()][];soleVertices=new boolean[vertices.length][];vertexBuffers=new FloatBuffer[vertices.length];indexBuffers=new IntBuffer[vertices.length];textureIds=new int[vertices.length];drawOrder=new int[vertices.length];
        try {
        IdentityHashMap<BufferedImage,Integer> imageIds=new IdentityHashMap<>();
        int incomingTexture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try { for(int i=0;i<vertices.length;i++) {
            CharacterAsset.Primitive p=asset.primitives.get(i); vertices[i]=new float[p.positions().length/3*8];
            soleVertices[i]=soleMask(p);
            drawOrder[i]=i;
            vertexBuffers[i]=GLAllocation.createDirectFloatBuffer(vertices[i].length);
            indexBuffers[i]=GLAllocation.createDirectIntBuffer(p.indices().length);indexBuffers[i].put(p.indices()).flip();
            BufferedImage image=p.material().image(); Integer texture=image==null?null:imageIds.get(image);
            if(texture==null) {
                DynamicTexture dynamic=image==null?new DynamicTexture(1,1):new DynamicTexture(image);
                if(image==null) { dynamic.getTextureData()[0]=0xffffffff; dynamic.updateDynamicTexture(); }
                textures.add(dynamic); texture=dynamic.getGlTextureId(); if(image!=null)imageIds.put(image,texture);
            }
            textureIds[i]=texture;
        }} finally { GlStateManager.bindTexture(incomingTexture); }
        Integer[] sorted=new Integer[drawOrder.length];for(int i=0;i<sorted.length;i++)sorted[i]=i;
        Arrays.sort(sorted,Comparator.comparingInt(i->asset.primitives.get(i).material().alpha().equals("BLEND")?1:0));
        for(int i=0;i<drawOrder.length;i++)drawOrder[i]=sorted[i];
        computeWorld(controller.currentPose());
        } catch(RuntimeException | LinkageError failure) { close(); throw failure; }
    }

    /** Preview sets this at an explicit timestamp, then uses the same production skin/draw path. */
    public void setPreview(double timeSeconds,String movementClip,String actionClip,float actionProgress,
                           float lookYawDeg,float lookPitchDeg,boolean holding) {
        controller.setPreview(timeSeconds,movementClip,actionClip,actionProgress,lookYawDeg,lookPitchDeg,holding);
        previewYaw=lookYawDeg; previewPitch=lookPitchDeg;
    }

    @Override public void render(Entity entity,float limbSwing,float limbSwingAmount,float age,float yaw,float pitch,float scale) {
        if(closed) return;
        float lookYaw=entity==null?previewYaw:(float)Math.toDegrees(bipedHead.rotateAngleY);
        float lookPitch=entity==null?previewPitch:(float)Math.toDegrees(bipedHead.rotateAngleX);
        CharacterController.Pose pose=controller.renderPose(lookYaw,lookPitch);
        skin(pose);
        int previousTexture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), previousShade=GL11.glGetInteger(GL11.GL_SHADE_MODEL);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
            float multiplier=PlayerModelScale.get()/PlayerModelScale.DEFAULT;
            GlStateManager.translate(0,ROOT_Y,0); GlStateManager.scale(multiplier,multiplier,multiplier); GlStateManager.translate(0,-ROOT_Y,0);
            for(int i:drawOrder) draw(i,asset.primitives.get(i));
        } finally {
            GlStateManager.bindTexture(previousTexture); GlStateManager.shadeModel(previousShade); GlStateManager.popMatrix();
        }
    }

    public void renderHeldItem(AbstractClientPlayer player) {
        if(player==null) return;
        ItemStack stack=player.getHeldItem(); if(stack==null) return;
        GlStateManager.pushMatrix();
        try {
            RenderItem items=Minecraft.getMinecraft().getRenderItem();
            applySocket(stack,items.getItemModelForEntity(stack,player));
            Minecraft.getMinecraft().getItemRenderer().renderItem(player,stack,ItemCameraTransforms.TransformType.THIRD_PERSON);
        }
        finally { GlStateManager.popMatrix(); }
    }

    public void renderPreviewItem(ItemStack stack,RenderItem renderItem) {
        if(stack==null||renderItem==null) return;
        GlStateManager.pushMatrix();
        try {
            applySocket(stack,renderItem.getItemModelForEntity(stack,null));
            if(renderItem.shouldRenderItemIn3D(stack)) GlStateManager.scale(2,2,2);
            renderItem.renderItem(stack,ItemCameraTransforms.TransformType.THIRD_PERSON);
        } finally { GlStateManager.popMatrix(); }
    }

    private void applySocket(ItemStack stack,IBakedModel itemModel) {
        normalizeSocket();
        socketBuffer.clear(); socketMatrix.store(socketBuffer); socketBuffer.flip(); GL11.glMultMatrixf(socketBuffer);
        boolean handle=stack.getItem() instanceof ItemSword||stack.getItem() instanceof ItemTool
                ||stack.getItem() instanceof ItemHoe||stack.getItem() instanceof ItemFishingRod;
        CharacterItemGrip.offset(itemModel.getItemCameraTransforms().getTransform(ItemCameraTransforms.TransformType.THIRD_PERSON),handle,itemGripOffset);
        GlStateManager.translate(-itemGripOffset[0],-itemGripOffset[1],-itemGripOffset[2]);
    }

    private void skin(CharacterController.Pose pose) {
        computeWorld(pose);
        for(int s=0;s<asset.skins.length;s++) for(int j=0;j<skin[s].length;j++)
            Matrix4f.mul(world[asset.skins[s].joints()[j]],asset.skins[s].inverse()[j],skin[s][j]);
        for(int p=0;p<asset.primitives.size();p++) {
            CharacterAsset.Primitive primitive=asset.primitives.get(p);
            Matrix4f[] joints=skin[primitive.skin()]; float[] pos=primitive.positions(),norm=primitive.normals(),uv=primitive.uv(),ji=primitive.joints(),we=primitive.weights(),out=vertices[p];
            for(int v=0;v<pos.length/3;v++) {
                blended.setZero();
                for(int k=0;k<4;k++) {int j=(int)ji[v*4+k];float w=we[v*4+k];if(w==0)continue;
                    Matrix4f m=joints[j];
                    blended.m00+=m.m00*w;blended.m01+=m.m01*w;blended.m02+=m.m02*w;blended.m03+=m.m03*w;
                    blended.m10+=m.m10*w;blended.m11+=m.m11*w;blended.m12+=m.m12*w;blended.m13+=m.m13*w;
                    blended.m20+=m.m20*w;blended.m21+=m.m21*w;blended.m22+=m.m22*w;blended.m23+=m.m23*w;
                    blended.m30+=m.m30*w;blended.m31+=m.m31*w;blended.m32+=m.m32*w;blended.m33+=m.m33*w;
                }
                float px=pos[v*3],py=pos[v*3+1],pz=pos[v*3+2];
                float x=blended.m00*px+blended.m10*py+blended.m20*pz+blended.m30;
                float y=blended.m01*px+blended.m11*py+blended.m21*pz+blended.m31;
                float z=blended.m02*px+blended.m12*py+blended.m22*pz+blended.m32;
                if(Matrix4f.invert(blended,normalMatrix)==null)throw new IllegalStateException("Singular skin transform");
                normalMatrix.transpose();float nx=normalMatrix.m00*norm[v*3]+normalMatrix.m10*norm[v*3+1]+normalMatrix.m20*norm[v*3+2];
                float ny=normalMatrix.m01*norm[v*3]+normalMatrix.m11*norm[v*3+1]+normalMatrix.m21*norm[v*3+2];
                float nz=normalMatrix.m02*norm[v*3]+normalMatrix.m12*norm[v*3+1]+normalMatrix.m22*norm[v*3+2];
                float unit=asset.displayHeight/asset.bodyHeight/.9375f;
                int o=v*8; out[o]=x*unit;out[o+1]=ROOT_Y-(y-asset.feetY)*unit;out[o+2]=-z*unit;
                out[o+3]=uv[v*2];out[o+4]=uv[v*2+1];float n=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
                if(!(n>1e-8f)||!Float.isFinite(n)) throw new IllegalStateException("Invalid skinned normal");
                out[o+5]=nx/n;out[o+6]=-ny/n;out[o+7]=-nz/n;
                if(!Float.isFinite(out[o])||!Float.isFinite(out[o+1])||!Float.isFinite(out[o+2]))throw new IllegalStateException("Nonfinite skinned vertex");
            }
        }
        float groundShift=0;
        if(controller.groundedPose()) {
            float highest=Float.NEGATIVE_INFINITY;
            for(int p=0;p<vertices.length;p++)for(int v=0;v<soleVertices[p].length;v++)if(soleVertices[p][v])highest=Math.max(highest,vertices[p][v*8+1]);
            if(Float.isFinite(highest))groundShift=ROOT_Y-highest;
            if(groundShift!=0)for(float[] part:vertices)for(int i=1;i<part.length;i+=8)part[i]+=groundShift;
        }
        updateSocket();
        socketMatrix.m31+=groundShift*PlayerModelScale.get()/PlayerModelScale.DEFAULT;
    }

    private void computeWorld(CharacterController.Pose pose) {
        for(int i:asset.nodeOrder) {
            CharacterAsset.Node n=asset.nodes[i]; float[] t=pose.translation[i],q=pose.rotation[i],s=pose.scale[i];
            float x=q[0],y=q[1],z=q[2],w=q[3];
            local.m00=(1-2*(y*y+z*z))*s[0];local.m01=2*(x*y+z*w)*s[0];local.m02=2*(x*z-y*w)*s[0];
            local.m10=2*(x*y-z*w)*s[1];local.m11=(1-2*(x*x+z*z))*s[1];local.m12=2*(y*z+x*w)*s[1];
            local.m20=2*(x*z+y*w)*s[2];local.m21=2*(y*z-x*w)*s[2];local.m22=(1-2*(x*x+y*y))*s[2];
            local.m03=local.m13=local.m23=0;local.m30=t[0];local.m31=t[1];local.m32=t[2];local.m33=1;
            if(n.parent()<0) world[i].load(local); else Matrix4f.mul(world[n.parent()],local,world[i]);
        }
    }

    private boolean[] soleMask(CharacterAsset.Primitive primitive) {
        boolean[] mask=new boolean[primitive.positions().length/3];
        boolean[] footNode=new boolean[asset.nodes.length];
        for(var role:asset.roles.entrySet()) {
            String key=role.getKey();
            if(key.contains("Foot")||key.contains("foot")||key.contains("Toe")||key.contains("toe")) {
                int node=role.getValue();
                for(int i=0;i<footNode.length;i++)for(int p=i;p>=0;p=asset.nodes[p].parent())if(p==node){footNode[i]=true;break;}
            }
        }
        CharacterAsset.Skin skin=asset.skins[primitive.skin()];
        float[] joints=primitive.joints(),weights=primitive.weights();
        for(int v=0;v<mask.length;v++) {
            float sum=0;
            for(int k=0;k<4;k++)if(footNode[skin.joints()[(int)joints[v*4+k]]])sum+=weights[v*4+k];
            mask[v]=sum>=.15f;
        }
        return mask;
    }

    private void updateSocket() {
        Matrix4f socketLocal=local;
        float[] t=asset.socketTranslation,q=asset.socketRotation;float x=q[0],y=q[1],z=q[2],w=q[3];
        socketLocal.m00=1-2*(y*y+z*z);socketLocal.m01=2*(x*y+z*w);socketLocal.m02=2*(x*z-y*w);
        socketLocal.m10=2*(x*y-z*w);socketLocal.m11=1-2*(x*x+z*z);socketLocal.m12=2*(y*z+x*w);
        socketLocal.m20=2*(x*z+y*w);socketLocal.m21=2*(y*z-x*w);socketLocal.m22=1-2*(x*x+y*y);
        socketLocal.m03=socketLocal.m13=socketLocal.m23=0;socketLocal.m30=t[0];socketLocal.m31=t[1];socketLocal.m32=t[2];socketLocal.m33=1;
        Matrix4f.mul(world[asset.socket],socketLocal,tmp);
        float u=asset.displayHeight/asset.bodyHeight/.9375f*PlayerModelScale.get()/PlayerModelScale.DEFAULT;
        outputBasis.setIdentity();outputBasis.m00=u;outputBasis.m11=-u;outputBasis.m22=-u;outputBasis.m31=ROOT_Y+asset.feetY*u;
        Matrix4f.mul(outputBasis,tmp,socketMatrix);
    }
    private void normalizeSocket() {
        float x=(float)Math.sqrt(socketMatrix.m00*socketMatrix.m00+socketMatrix.m01*socketMatrix.m01+socketMatrix.m02*socketMatrix.m02);
        float y=(float)Math.sqrt(socketMatrix.m10*socketMatrix.m10+socketMatrix.m11*socketMatrix.m11+socketMatrix.m12*socketMatrix.m12);
        float z=(float)Math.sqrt(socketMatrix.m20*socketMatrix.m20+socketMatrix.m21*socketMatrix.m21+socketMatrix.m22*socketMatrix.m22);
        if(x>1e-8f){socketMatrix.m00/=x;socketMatrix.m01/=x;socketMatrix.m02/=x;}
        if(y>1e-8f){socketMatrix.m10/=y;socketMatrix.m11/=y;socketMatrix.m12/=y;}
        if(z>1e-8f){socketMatrix.m20/=z;socketMatrix.m21/=z;socketMatrix.m22/=z;}
    }

    private void draw(int index,CharacterAsset.Primitive primitive) {
        CharacterAsset.Material m=primitive.material(); boolean pushed=false;
        int previousTexture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_CURRENT_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_POLYGON_BIT);pushed=true;
        try {
            GlStateManager.bindTexture(textureIds[index]);
            float[] c=m.color();GL11.glColor4f(c[0],c[1],c[2],c[3]);
            if(m.alpha().equals("MASK")){GL11.glEnable(GL11.GL_ALPHA_TEST);GL11.glAlphaFunc(GL11.GL_GREATER,m.cutoff());}
            if(m.alpha().equals("BLEND")||c[3]<1){GL11.glEnable(GL11.GL_BLEND);GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ZERO);GL11.glDepthMask(false);}
            if(m.doubleSided())GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glFrontFace(GL11.GL_CCW);
            FloatBuffer vb=vertexBuffers[index];vb.clear();vb.put(vertices[index]).flip();IntBuffer ib=indexBuffers[index];ib.position(0);
            int client=GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE);
            int array=OpenGlHelper.vboSupported?GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING):0;
            int element=OpenGlHelper.vboSupported?GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING):0;
            GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
            try {
                if(OpenGlHelper.vboSupported){OpenGlHelper.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);OpenGlHelper.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,0);}
                GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
                int units=GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS);
                for(int unit=0;unit<units;unit++){GL13.glClientActiveTexture(GL13.GL_TEXTURE0+unit);GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);}
                GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
                GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);vb.position(0);GL11.glVertexPointer(3,GL11.GL_FLOAT,32,vb);
                GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);vb.position(3);GL11.glTexCoordPointer(2,GL11.GL_FLOAT,32,vb);
                GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);vb.position(5);GL11.glNormalPointer(GL11.GL_FLOAT,32,vb);
                GL11.glDrawElements(GL11.GL_TRIANGLES,ib);
            } finally { GL11.glPopClientAttrib();GL13.glClientActiveTexture(client);if(OpenGlHelper.vboSupported){OpenGlHelper.glBindBuffer(GL15.GL_ARRAY_BUFFER,array);OpenGlHelper.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,element);} }
        } finally { if(pushed)GL11.glPopAttrib();GlStateManager.bindTexture(previousTexture); }
    }

    void resetPoseState() { controller.reset(); }
    @Override public void close() { if(closed)return;closed=true;for(DynamicTexture texture:textures)texture.deleteGlTexture();textures.clear(); }
}
