package myau.argentum.render.entity.instancing;

import java.util.Collections;
import java.util.List;
import net.minecraft.client.model.*;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.entity.layers.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.junit.*;
import org.lwjgl.opengl.GL11;
import static org.junit.Assert.*;

public class EntityCaptureTest {
    private static final ResourceLocation TEXTURE=new ResourceLocation("probe:entity");
    private ModelInstancer backend;
    private EntityInstancing owner;
    private ModelBase model;
    private EntityArmorStand entity;

    @BeforeClass public static void bootstrap(){Bootstrap.register();}
    @Before public void setup() throws Exception {
        backend=new ModelInstancer();owner=new EntityInstancing(backend);model=new ModelBase(){};
        entity=new EntityArmorStand(null);
        // Activate only the CPU queue; no test graphics context or production fake backend is needed.
        set(backend,"batchActive",true);
    }
    @After public void cleanup(){owner.discardBatch();backend.close(null);}
    private static Object field(Object object,String name) throws Exception {
        var f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
    }
    private static void set(Object object,String name,Object value) throws Exception {
        var f=object.getClass().getDeclaredField(name);f.setAccessible(true);f.set(object,value);
    }
    private EntityCapture capture(boolean preserve){
        return owner.beginEntity(entity,model,TEXTURE,false,preserve,0x220011,7,.1f,.2f,.3f,.4f);
    }
    private ModelRenderer part(){var p=new ModelRenderer(model);p.addBox(0,0,0,2,3,4);return p;}
    private Instances records(InstanceGeometry geometry,ResourceLocation texture,InstanceRenderPass pass) throws Exception {
        return geometry.instances(((InstanceBatcher)field(backend,"batcher")).texture(texture,InstanceKind.ENTITY,0,pass));
    }
    private static void matrixEquals(Matrix4f expected,Instances records){
        assertEquals(1,records.count());
        float[] values={expected.m00(),expected.m01(),expected.m02(),expected.m10(),expected.m11(),expected.m12(),
                expected.m20(),expected.m21(),expected.m22(),expected.m30(),expected.m31(),expected.m32()};
        for(int i=0;i<values.length;i++)assertEquals("matrix component "+i,values[i],Float.intBitsToFloat(records.raw()[i]),.00001f);
    }

    @Test public void nestedPartTransformsColorAndLightAreCapturedWithoutGraphics() throws Exception {
        var parent=part();var child=part();parent.addChild(child);
        parent.offsetX=.25f;parent.offsetY=.5f;parent.offsetZ=.75f;
        parent.setRotationPoint(2,3,4);parent.rotateAngleX=.2f;parent.rotateAngleY=.3f;parent.rotateAngleZ=.4f;
        parent.argentum$getScale().set(2,1,1);child.setRotationPoint(-2,1,0);
        try(var capture=capture(true)){
            assertTrue(capture.firstModelPass());assertFalse(capture.firstModelPass());capture.beginModel();
            assertFalse(capture.pushMatrix());assertFalse(capture.translate(10,20,30));
            assertFalse(capture.rotate(45,0,2,0));assertFalse(capture.scale(1.5f,1.5f,1.5f));
            capture.setColor(1,.5f,.25f,.75f);assertTrue(capture.record(parent,.25f));
            assertFalse(capture.popMatrix());capture.endModel();assertFalse(capture.record(parent,.25f));
            var expected=new Matrix4f().translation(10,20,30).rotateY((float)Math.PI/4).scale(1.5f)
                    .translate(.25f,.5f,.75f).translate(.5f,.75f,1).rotateZ(.4f).rotateY(.3f).rotateX(.2f).scale(2,1,1);
            var parentRecords=records(backend.model(model).getGeometry(parent,.25f),TEXTURE,InstanceRenderPass.NORMAL);
            matrixEquals(expected,parentRecords);
            assertEquals(0x2211,parentRecords.raw()[13]);assertEquals(0xbf4080ff,parentRecords.raw()[14]);
            assertEquals(0x664d331a,parentRecords.raw()[15]);
            matrixEquals(new Matrix4f(expected).translate(-.5f,.25f,0),
                    records(backend.model(model).getGeometry(child,.25f),TEXTURE,InstanceRenderPass.NORMAL));
        }
        assertNull(owner.activeCapture());assertEquals(1,field(owner,"entityCount"));assertFalse(backend.isInitialized());
    }

    @Test public void visibilityFallbackAndFailureRestoreTheCaptureStack() throws Exception {
        var hidden=part();hidden.isHidden=true;
        var bad=part();bad.cubeList.clear();bad.cubeList.add(null);bad.offsetX=99;
        bad.argentum$setTexture(new ResourceLocation("probe:bad"));
        var good=part();good.argentum$getScale().set(2,1,1);
        try(var capture=capture(false)){
            capture.beginModel();assertTrue(capture.translate(3,4,5));
            assertTrue(capture.record(hidden,.25f));assertEquals(0,field(backend,"instanceCount"));
            assertThrows(NullPointerException.class,()->capture.record(bad,.25f));
            assertEquals(TEXTURE,field(capture,"boundTexture"));
            assertTrue(capture.record(good,.25f));
            matrixEquals(new Matrix4f().translation(3,4,5).scale(2,1,1),
                    records(backend.model(model).getGeometry(good,.25f),TEXTURE,InstanceRenderPass.NORMAL));
        }
    }

    @Test public void nestedCapturesDiscardAndPoolReuseReleaseOwnership() throws Exception {
        var outer=capture(true);assertNotNull(outer);assertNull(capture(true));
        var inner=owner.beginBlockEntity(new TileEntityChest(),InstanceRenderPass.CULL_BACK,0);
        assertSame(inner,owner.activeCapture());assertSame(outer,inner.previous());
        inner.close();inner.close();assertSame(outer,owner.activeCapture());
        outer.finish();outer.close();outer.close();assertNull(owner.activeCapture());
        var reused=capture(false);assertSame(outer,reused);reused.beginModel();
        assertTrue(reused.translate(1,2,3));
        owner.discardBatch();reused.close();assertNull(owner.activeCapture());
        assertFalse(reused.isModelActive());assertFalse(reused.translate(1,2,3));
        assertNull(capture(true));
        var tags=owner.nameTags();tags.add(null,entity,1,2,3,0);tags.clear();
        assertEquals(0,field(tags,"count"));
        for(Object value:(Object[])field(tags,"entities"))assertNull(value);
        for(Object value:(Object[])field(tags,"renderers"))assertNull(value);
    }

    @Test public void ordinaryLayersAreSelectedAndUnknownLayersFallBack() throws Exception {
        assertNull(EntityLayerSupport.pass(new Object(),entity));
        assertEquals(InstanceRenderPass.EMISSIVE,EntityLayerSupport.pass(new LayerSpiderEyes(null),entity));
        assertEquals(InstanceRenderPass.TRANSLUCENT,EntityLayerSupport.pass(new LayerSlimeGel(null),entity));
        assertEquals(InstanceRenderPass.CULL_FRONT,EntityLayerSupport.pass(new LayerMooshroomMushroom(null),entity));
        assertNull(EntityLayerSupport.pass(new LayerHeldItem(null),entity));
        entity.setCurrentItemOrArmor(0,new ItemStack(Items.stick));
        assertEquals(InstanceRenderPass.NORMAL,EntityLayerSupport.pass(new LayerHeldItem(null),entity));
        try(var capture=capture(true)){
            assertFalse(capture.beginLayer(new LayerSpiderEyes(null),entity));
            capture.firstModelPass();capture.beginModel();capture.endModel();
            assertFalse(capture.beginLayer(new Object(),entity));
            assertTrue(capture.beginLayer(new LayerSpiderEyes(null),entity));
            var part=part();part.argentum$getScale().set(2,1,1);capture.record(part,.25f);capture.endLayer();
            assertEquals(1,records(backend.model(model).getGeometry(part,.25f),TEXTURE,InstanceRenderPass.EMISSIVE).count());
        }
    }

    private static IBakedModel itemModel(boolean builtIn){
        return new IBakedModel(){
            public List<BakedQuad> getFaceQuads(EnumFacing face){return Collections.emptyList();}
            public List<BakedQuad> getGeneralQuads(){return Collections.emptyList();}
            public boolean isAmbientOcclusion(){return false;}public boolean isGui3d(){return false;}
            public boolean isBuiltInRenderer(){return builtIn;}
            public TextureAtlasSprite getParticleTexture(){return null;}
            public ItemCameraTransforms getItemCameraTransforms(){return ItemCameraTransforms.DEFAULT;}
        };
    }
    @Test public void itemGlintRequiresCapturedBaseAndTextureMatricesAreSeparate() throws Exception {
        var item=new EntityItem(null,0,0,0,new ItemStack(Items.stick));
        assertNull(owner.beginItemEntity(item,itemModel(true),0));
        var baked=itemModel(false);
        try(var capture=owner.beginItemEntity(item,baked,0)){
            assertNotNull(capture);assertTrue(capture.translate(1,2,3));
            capture.beginGlint();assertFalse(capture.recordItem(baked,null,0xff808080));capture.endGlint();
            assertTrue(capture.recordItem(baked,item.getEntityItem(),-1));
            capture.beginGlint();capture.setTexture(new ResourceLocation("textures/misc/enchanted_item_glint.png"));
            capture.setMatrixMode(GL11.GL_TEXTURE);assertFalse(capture.pushMatrix());assertFalse(capture.translate(4,5,0));
            assertTrue(capture.recordItem(baked,null,0xff808080));
            assertTrue(capture.recordItem(baked,null,0xff808080));
            assertFalse(capture.recordItem(baked,null,0xff808080));
            assertFalse(capture.popMatrix());capture.endGlint();
            assertEquals(2,field(backend,"instanceCount"));
            matrixEquals(new Matrix4f().translation(1,2,3),
                    records(backend.item(baked,item.getEntityItem()),TextureMap.locationBlocksTexture,InstanceRenderPass.ITEM));
        }
    }

    @Test public void arrowsUseInterpolatedVanillaTransformsAndSkipUncapturedLayers() throws Exception {
        var arrow=new EntityArrow(null);arrow.prevRotationYaw=10;arrow.rotationYaw=30;
        arrow.prevRotationPitch=20;arrow.rotationPitch=40;arrow.arrowShake=3;
        owner.beginLayerRender();assertFalse(owner.recordArrow(arrow,3,4,5,.5f,TEXTURE,0));owner.endLayerRender();
        assertTrue(owner.recordArrow(arrow,3,4,5,.5f,TEXTURE,0));
        var expected=new Matrix4f().translation(3,4,5).rotateY((float)Math.toRadians(-70))
                .rotateZ((float)Math.toRadians(30)).rotateZ((float)Math.toRadians(-Math.sin(7.5)*2.5))
                .rotateX((float)Math.PI/4).scale(.05625f).translate(-4,0,0);
        matrixEquals(expected,records(backend.arrow(),TEXTURE,InstanceRenderPass.CULL_BACK));
        owner.beginDisplayEntity();assertFalse(owner.isBatchActive());owner.endDisplayEntity();assertTrue(owner.isBatchActive());
    }
}
