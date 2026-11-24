package myau.argentum.render.entity.instancing;

import myau.argentum.api.render.instancing.BoxTemplate;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.util.EnumFacing;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.Test;
import java.util.*;
import java.nio.FloatBuffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.junit.Assert.*;

public class RemainingGeometryTest {
    private static class Model implements IBakedModel {
        boolean builtIn;
        final List<BakedQuad> general = new ArrayList<>(), face = new ArrayList<>();
        public List<BakedQuad> getFaceQuads(EnumFacing f) { return f == EnumFacing.UP ? face : Collections.emptyList(); }
        public List<BakedQuad> getGeneralQuads() { return general; }
        public boolean isAmbientOcclusion() { return false; }
        public boolean isGui3d() { return false; }
        public boolean isBuiltInRenderer() { return builtIn; }
        public TextureAtlasSprite getParticleTexture() { return null; }
        public ItemCameraTransforms getItemCameraTransforms() { return null; }
    }
    private static BakedQuad quad(int tint) {
        return quad(tint, EnumFacing.UP);
    }
    private static BakedQuad quad(int tint, EnumFacing face) {
        int[] data = new int[28];
        for (int i = 0; i < 4; i++) { data[i*7] = Float.floatToIntBits(i); data[i*7+4] = Float.floatToIntBits(.25f); }
        return new BakedQuad(data, tint, face);
    }
    @Test public void cacheSeparatesModelsAndColorsAndRetires() {
        Model model = new Model(); model.face.add(quad(1)); model.general.add(quad(-1));
        BakedItemGeometryCache cache = new BakedItemGeometryCache();
        assertTrue(cache.isLayered(model));
        InstanceGeometry fixed = cache.getFixed(model, 0x80402010);
        assertSame(fixed, cache.getFixed(model, 0x80402010));
        assertNotSame(fixed, cache.getFixed(model, 0xff402010));
        assertNotSame(fixed, cache.getFixed(new Model(), 0x80402010));
        FloatBuffer v = fixed.buffers().vertices();
        assertEquals(8*12, v.remaining());
        assertEquals(1f, v.get(6), 0); assertEquals(64/255f, v.get(8), 0); assertEquals(128/255f, v.get(11), 0);
        InstanceGeometry block = cache.getBlock(model, .5f, .2f, .4f, .6f);
        assertSame(block, cache.getBlock(model, .5f, .2f, .4f, .6f));
        assertEquals(.1f, block.buffers().vertices().get(8), .00001f);
        assertEquals(.5f, block.buffers().vertices().get(4*12+8), 0);
        cache.delete(null); assertNotSame(fixed, cache.getFixed(model, 0x80402010));
        model.builtIn = true; assertNull(cache.getFixed(model, -1)); assertNull(cache.getBlock(model, 1,1,1,1));
    }
    @Test public void arrowAndBoxAreCpuOnly() {
        FloatBuffer a = new ArrowGeometry().buffers().vertices();
        assertEquals(24*12, a.remaining()); assertEquals(-7f, a.get(0), 0); assertEquals(.05625f, a.get(5), 0);
        BoxGeometry normal = new BoxGeometry(false), mirror = new BoxGeometry(true);
        assertTrue(normal.usesBoxInstancing()); assertEquals(24*12, normal.buffers().vertices().remaining());
        for (int i=0;i<6;i++) for (int j=0;j<4;j++) for (int k=0;k<12;k++)
            assertEquals(normal.buffers().vertices().get((i*4+3-j)*12+k), mirror.buffers().vertices().get((i*4+j)*12+k), 0);
    }

    @Test public void reconstructsEveryVanillaBoxVertexAndUv() throws Exception {
        for (boolean mirror : new boolean[]{false, true})
            for (float inflation : new float[]{0, .5f})
                for (float scale : new float[]{.0625f, .15f}) {
                    ModelRenderer part = new ModelRenderer(new ModelBase() {});
                    ModelBox box = new ModelBox(part, 3, 7, -2, 4, 9, 5, 6, 3, inflation, mirror);
                    BoxTemplate template = BoxTemplate.of(part, box);
                    assertNotNull(template);
                    Instances instances = new Instances();
                    instances.add(new Matrix4f().translation(template.originX()*scale, template.minY()*scale,
                                    template.minZ()*scale).scale(template.spanX()*scale, template.spanY()*scale,
                                    template.spanZ()*scale), 17, 34, 0, new Vector4f(1), 0, new Vector4f(0), template);
                    StandardVertexStream stream = new StandardVertexStream();
                    stream.put(new BoxGeometry(template.flipped()).buffers(), true, instances,
                            InstanceRenderPass.NORMAL, 0, null);
                    var field = StandardVertexStream.class.getDeclaredField("data");
                    field.setAccessible(true);
                    ByteBuffer data = ((ByteBuffer)field.get(stream)).duplicate().order(ByteOrder.nativeOrder());
                    assertEquals(24, stream.count());
                    int offset = 0;
                    for (var face : box.argentum$getFaces()) for (var vertex : face.vertexPositions) {
                        assertEquals(vertex.vector3D.xCoord*scale, data.getFloat(offset), .00001);
                        assertEquals(vertex.vector3D.yCoord*scale, data.getFloat(offset+4), .00001);
                        assertEquals(vertex.vector3D.zCoord*scale, data.getFloat(offset+8), .00001);
                        assertEquals(vertex.texturePositionX, data.getFloat(offset+12), .000001);
                        assertEquals(vertex.texturePositionY, data.getFloat(offset+16), .000001);
                        assertEquals(17, data.getFloat(offset+20), 0);
                        assertEquals(34, data.getFloat(offset+24), 0);
                        assertEquals(-1, data.getInt(offset+28));
                        offset += 36;
                    }
                }
    }

    @Test public void arrowMatchesVanillaHeadAndRotatedShaftQuads() {
        FloatBuffer data = new ArrowGeometry().buffers().vertices();
        // RenderArrow's two head quads precede four successive 90-degree shaft rotations.
        float[][] heads = {{-7,-2,-2, -7,-2,2, -7,2,2, -7,2,-2},
                {-7,2,-2, -7,2,2, -7,-2,2, -7,-2,-2}};
        float[][] headUv = {{0,.15625f}, {.15625f,.15625f}, {.15625f,.3125f}, {0,.3125f}};
        for (int face=0;face<2;face++) for (int v=0;v<4;v++)
            arrowVertex(data, new Vector3f(heads[face][v*3], heads[face][v*3+1], heads[face][v*3+2]),
                    headUv[v][0], headUv[v][1], new Vector3f(face==0 ? .05625f : -.05625f,0,0));
        float[][] shaft = {{-8,-2,0}, {8,-2,0}, {8,2,0}, {-8,2,0}};
        float[][] shaftUv = {{0,0}, {.5f,0}, {.5f,.15625f}, {0,.15625f}};
        Matrix4f rotation = new Matrix4f();
        for (int face=0;face<4;face++) {
            rotation.rotateX((float)Math.PI/2);
            Vector3f normal = rotation.transformDirection(new Vector3f(0,0,.05625f));
            for (int v=0;v<4;v++)
                arrowVertex(data, rotation.transformPosition(new Vector3f(shaft[v])),
                        shaftUv[v][0], shaftUv[v][1], normal);
        }
        assertFalse(data.hasRemaining());
    }

    private static void arrowVertex(FloatBuffer data, Vector3f position, float u, float v, Vector3f normal) {
        for (float value : new float[]{position.x,position.y,position.z,u,v,normal.x,normal.y,normal.z,1,1,1,1})
            assertEquals(value, data.get(), .00001f);
    }

    @Test public void itemCacheUsesEveryTintAndPreservesUntintedQuads() {
        int[][] palettes = {{0x01123456,0xabcdef}, {0x123456,0x010203}, {0xaa123456,0xabcdef}, {0xfedcba,0xabcdef}};
        List<Integer> tintCalls = new ArrayList<>();
        Item item = new Item() {
            @Override public int getColorFromItemStack(ItemStack stack, int pass) {
                tintCalls.add(pass);
                return palettes[stack.getMetadata()][pass];
            }
        };
        Model model = new Model();
        model.face.add(quad(0)); model.general.add(quad(1)); model.general.add(quad(-1));
        BakedItemGeometryCache cache = new BakedItemGeometryCache();
        InstanceGeometry original = cache.getItem(model, new ItemStack(item,1,0));
        assertEquals(List.of(0,1), tintCalls);
        assertTrue(cache.supportsItem(model, new ItemStack(item,1,0)));
        assertSame(original, cache.getItem(model, new ItemStack(item,1,2)));
        InstanceGeometry second = cache.getItem(model, new ItemStack(item,1,1));
        assertNotSame(original, second);
        assertNotSame(original, cache.getItem(model, new ItemStack(item,1,3)));
        assertSame(original, cache.getItem(model, new ItemStack(item,1,0)));
        FloatBuffer data = original.buffers().vertices();
        assertEquals(12*12, data.remaining());
        for (int q=0;q<3;q++) for (int v=0;v<4;v++) {
            int offset = (q*4+v)*12;
            int color = q==2 ? -1 : palettes[0][q];
            assertEquals(v, data.get(offset), 0);
            assertEquals(.25f, data.get(offset+3), 0);
            assertEquals(1, data.get(offset+6), 0);
            assertEquals((color>>>16&255)/255f, data.get(offset+8), 0);
            assertEquals((color>>>8&255)/255f, data.get(offset+9), 0);
            assertEquals((color&255)/255f, data.get(offset+10), 0);
            assertEquals(1, data.get(offset+11), 0);
        }
        assertEquals(1/255f, second.buffers().vertices().get(4*12+8), 0);
        Model other = new Model(); other.face.addAll(model.face); other.general.addAll(model.general);
        assertNotSame(original, cache.getItem(other, new ItemStack(item,1,0)));
        assertTrue(cache.isLayered(model));
        cache.delete(null); cache.delete(null);
        assertNotSame(original, cache.getItem(model, new ItemStack(item,1,0)));
        model.general.clear();
        assertFalse(cache.isLayered(model));
        model.builtIn = true;
        assertNull(cache.getItem(model, null)); assertFalse(cache.supportsItem(model, null));
    }

    @Test public void includesAllDirectionalQuadsAndRetiresBlockAndLayerCaches() {
        Model model = new Model() {
            @Override public List<BakedQuad> getFaceQuads(EnumFacing face) {
                return List.of(quad(0,face));
            }
        };
        model.general.add(quad(-1));
        BakedItemGeometryCache cache = new BakedItemGeometryCache();
        InstanceGeometry geometry = cache.getBlock(model,.5f,.2f,.4f,.6f);
        FloatBuffer data = geometry.buffers().vertices();
        assertEquals(7*4*12, data.remaining());
        for (int q=0;q<6;q++) for (int v=0;v<4;v++) {
            int offset=(q*4+v)*12;
            var normal=EnumFacing.values()[q].getDirectionVec();
            assertEquals(normal.getX(),data.get(offset+5),0);
            assertEquals(normal.getY(),data.get(offset+6),0);
            assertEquals(normal.getZ(),data.get(offset+7),0);
            assertEquals(.1f,data.get(offset+8),.00001f);
            assertEquals(.2f,data.get(offset+9),.00001f);
            assertEquals(.3f,data.get(offset+10),.00001f);
            assertEquals(1,data.get(offset+11),0);
        }
        assertEquals(.5f,data.get(6*4*12+8),0);
        assertNotSame(geometry,cache.getBlock(model,.6f,.2f,.4f,.6f));
        assertNotSame(geometry,cache.getBlock(model,.5f,.3f,.4f,.6f));
        assertFalse(cache.isLayered(model));
        model.general.add(quad(1));
        assertFalse(cache.isLayered(model));
        cache.delete(null);
        assertNotSame(geometry,cache.getBlock(model,.5f,.2f,.4f,.6f));
        assertTrue(cache.isLayered(model));
    }
}
