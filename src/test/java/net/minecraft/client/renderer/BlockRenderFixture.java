package net.minecraft.client.renderer;

import java.util.*;
import java.nio.*;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.init.*;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.world.*;
import net.minecraft.world.biome.BiomeGenBase;

/** Deterministic world/model fixture exercising the production quad writers without OpenGL. */
public final class BlockRenderFixture {
    public static final EnumFacing[] FACES=EnumFacing.values();
    public static final IBlockAccess WORLD;
    public static final Block OFFSET;
    public static final IBakedModel[] MODELS=new IBakedModel[4];
    static {
        Bootstrap.register();
        OFFSET=new Block(Material.plants) {
            @Override public EnumOffsetType getOffsetType() {return EnumOffsetType.XYZ;}
            @Override public int colorMultiplier(IBlockAccess world,BlockPos pos,int tint) {return 0x58b4dc;}
        };
        WORLD=new IBlockAccess() {
            public TileEntity getTileEntity(BlockPos p){return null;}
            public int getCombinedLight(BlockPos p,int value) {int h=p.getX()*17+p.getY()*31+p.getZ()*7;return (h&15)*16<<16 | ((h>>>4)&15)*16;}
            public IBlockState getBlockState(BlockPos p) {int h=Math.floorMod(p.getX()+p.getY()*3+p.getZ()*5,4);return (h==0?Blocks.stone:h==1?Blocks.glass:h==2?Blocks.air:Blocks.water).getDefaultState();}
            public boolean isAirBlock(BlockPos p){return getBlockState(p).getBlock()==Blocks.air;}
            public BiomeGenBase getBiomeGenForCoords(BlockPos p){return BiomeGenBase.plains;}
            public boolean extendedLevelsInChunkCache(){return false;}
            public int getStrongPower(BlockPos p,EnumFacing f){return 0;}
            public WorldType getWorldType(){return WorldType.DEFAULT;}
        };
        for(int m=0;m<MODELS.length;m++) {
            final int kind=m;
            List<List<BakedQuad>> faces=new ArrayList<>();
            for(EnumFacing face:FACES) faces.add(kind==3||kind==2&&face.ordinal()%2==0?Collections.emptyList():Collections.singletonList(quad(face,kind==1)));
            List<BakedQuad> general=kind==3?Collections.emptyList():Collections.singletonList(quad(EnumFacing.NORTH,true));
            MODELS[m]=new IBakedModel() {
                public List<BakedQuad> getFaceQuads(EnumFacing face){return faces.get(face.ordinal());}
                public List<BakedQuad> getGeneralQuads(){return general;}
                public boolean isAmbientOcclusion(){return true;}
                public boolean isGui3d(){return true;}
                public boolean isBuiltInRenderer(){return false;}
                public TextureAtlasSprite getParticleTexture(){return null;}
                public ItemCameraTransforms getItemCameraTransforms(){return ItemCameraTransforms.DEFAULT;}
            };
        }
    }
    private static BakedQuad quad(EnumFacing face,boolean inset) {
        int[] data=new int[28];float lo=inset?.25f:0, hi=inset?.75f:1;
        for(int v=0;v<4;v++) {
            float a=v==0||v==3?lo:hi, b=v<2?lo:hi;
            float plane=face.getAxisDirection()==EnumFacing.AxisDirection.POSITIVE?hi:lo;
            float x=face.getAxis()==EnumFacing.Axis.X?plane:a;
            float y=face.getAxis()==EnumFacing.Axis.Y?plane:(face.getAxis()==EnumFacing.Axis.X?a:b);
            float z=face.getAxis()==EnumFacing.Axis.Z?plane:b;
            data[v*7]=Float.floatToRawIntBits(x);data[v*7+1]=Float.floatToRawIntBits(y);data[v*7+2]=Float.floatToRawIntBits(z);
            data[v*7+3]=-1;data[v*7+4]=Float.floatToRawIntBits(a);data[v*7+5]=Float.floatToRawIntBits(b);
        }
        return new BakedQuad(data,face.ordinal()%2==0?0:-1,face);
    }
    public static boolean render(BlockModelRenderer renderer,WorldRenderer buffer,int scenario) {
        Block block=(scenario&4)==0?Blocks.stone:OFFSET;
        BlockPos pos=new BlockPos((scenario%3)*7-8,63+scenario%2,scenario%5-4);
        IBakedModel model=MODELS[scenario%4];
        return (scenario&8)==0?renderer.renderModelAmbientOcclusion(WORLD,model,block,pos,buffer,(scenario&16)!=0):renderer.renderModelStandard(WORLD,model,block,pos,buffer,(scenario&16)!=0);
    }
    public static byte[] output(BlockModelRenderer renderer,WorldRenderer buffer,int scenario) {
        buffer.begin(7,DefaultVertexFormats.BLOCK);
        boolean rendered=render(renderer,buffer,scenario);
        buffer.finishDrawing();
        ByteBuffer raw=buffer.getByteBuffer().duplicate();
        byte[] bytes=new byte[raw.remaining()+1];bytes[0]=(byte)(rendered?1:0);raw.get(bytes,1,bytes.length-1);return bytes;
    }
}
