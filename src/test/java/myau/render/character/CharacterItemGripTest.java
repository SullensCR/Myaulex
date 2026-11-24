package myau.render.character;

import myau.platform.math.Vector3f;
import net.minecraft.client.renderer.block.model.ItemTransformVec3f;
import org.junit.Test;
import static org.junit.Assert.*;

public class CharacterItemGripTest {
    @Test public void centeredItemsFollowNativeCameraTranslation() {
        var t=new ItemTransformVec3f(new Vector3f(30,70,-25),new Vector3f(.2f,.3f,-.4f),new Vector3f(.7f,1.2f,.9f));
        float[] out=new float[3];CharacterItemGrip.offset(t,false,out);
        assertArrayEquals(new float[]{.4f,.6f,-.8f},out,1e-6f);
    }
    @Test public void vanillaSwordIncludesTheHandleAndNativePreScale() {
        var t=new ItemTransformVec3f(new Vector3f(0,90,-35),new Vector3f(0,1.25f/16,-3.5f/16),new Vector3f(.85f,.85f,.85f));
        float[] out=new float[3];CharacterItemGrip.offset(t,true,out);
        assertArrayEquals(new float[]{0,.09362822f,-.08235424f},out,2e-6f);
    }
    @Test public void resourcePackTranslationMovesGripByTwiceItsNativeCameraOffset() {
        var rotation=new Vector3f(20,-65,39);var scale=new Vector3f(-.7f,1.4f,.8f);
        float[] base=new float[3],shifted=new float[3];
        CharacterItemGrip.offset(new ItemTransformVec3f(rotation,new Vector3f(),scale),true,base);
        CharacterItemGrip.offset(new ItemTransformVec3f(rotation,new Vector3f(.2f,-.4f,.6f),scale),true,shifted);
        assertArrayEquals(new float[]{.4f,-.8f,1.2f},new float[]{shifted[0]-base[0],shifted[1]-base[1],shifted[2]-base[2]},1e-6f);
    }
    @Test public void defaultCameraKeepsModelSpaceGripCoordinates() {
        float[] out=new float[3];CharacterItemGrip.offset(ItemTransformVec3f.DEFAULT,true,out);
        assertArrayEquals(new float[]{-.3f,-.3f,0},out,1e-6f);
    }
}
