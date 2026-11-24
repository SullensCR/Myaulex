package myau.render.character;

import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.block.model.ItemTransformVec3f;

/** Grip location after Minecraft's native item centering, camera transform and pre-scale. */
final class CharacterItemGrip {
    private CharacterItemGrip() { }
    static void offset(ItemTransformVec3f t, boolean handle, float[] out) {
        boolean custom=t!=ItemTransformVec3f.DEFAULT;
        double rx=Math.toRadians(t.rotation.x+(custom?ItemCameraTransforms.field_181693_e:0));
        double ry=Math.toRadians(t.rotation.y+(custom?ItemCameraTransforms.field_181694_f:0));
        double rz=Math.toRadians(t.rotation.z+(custom?ItemCameraTransforms.field_181695_g:0));
        double x=(handle?-.3:0)*(t.scale.x+(custom?ItemCameraTransforms.field_181696_h:0));
        double y=(handle?-.3:0)*(t.scale.y+(custom?ItemCameraTransforms.field_181697_i:0));
        double z=0;
        double u=x*Math.cos(rz)-y*Math.sin(rz),v=x*Math.sin(rz)+y*Math.cos(rz);x=u;y=v;
        v=y*Math.cos(rx)-z*Math.sin(rx);z=y*Math.sin(rx)+z*Math.cos(rx);y=v;
        u=x*Math.cos(ry)+z*Math.sin(ry);z=-x*Math.sin(ry)+z*Math.cos(ry);x=u;
        // Both flat and 3D held items have an outer 2x scale and inner 0.5x centering scale.
        out[0]=(float)(2*(t.translation.x+(custom?ItemCameraTransforms.field_181690_b:0))+x);
        out[1]=(float)(2*(t.translation.y+(custom?ItemCameraTransforms.field_181691_c:0))+y);
        out[2]=(float)(2*(t.translation.z+(custom?ItemCameraTransforms.field_181692_d:0))+z);
    }
}
