package myau.render.model;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Offline-retargeted local rotations; runtime sampling never parses asset data. */
public final class WalkClip {
    public final String[] roles;
    public final float cycleDistance;
    public final float fps;
    public final float referenceScale;
    private final float[][] rotations, offsets;
    public static final class Pose {
        public final float[] rotations;
        public final float[] offset = new float[3];
        public float weight;
        public Pose(int roleCount) { rotations=new float[roleCount*4]; }
    }
    public static WalkClip load(Path file) throws IOException {
        try {
            if(Files.size(file)>2_000_000) throw new IllegalArgumentException("Walk clip too large");
            return new WalkClip(new JsonParser().parse(Files.readString(file)).getAsJsonObject());
        } catch(RuntimeException e) { throw new IOException("Invalid prepared walk clip: "+e.getMessage(),e); }
    }
    WalkClip(JsonObject d) {
        if(d.get("schema").getAsInt()!=1) throw new IllegalArgumentException("Unsupported walk schema");
        if(!"absolute target-local glTF xyzw".equals(d.get("rotationSpace").getAsString())
                ||!"player coordinates x right, y down, z back; before model scale".equals(d.get("pelvisOffsetSpace").getAsString())) throw new IllegalArgumentException("Unsupported walk coordinate convention");
        referenceScale=d.get("referenceScale").getAsFloat();
        if(!Float.isFinite(referenceScale)||referenceScale<=0) throw new IllegalArgumentException("Invalid clip reference scale");
        cycleDistance=d.get("cycleDistance").getAsFloat(); fps=d.get("fps").getAsFloat();
        if(!Float.isFinite(cycleDistance)||cycleDistance<=0||!Float.isFinite(fps)||fps<=0) throw new IllegalArgumentException("Invalid walk timing");
        JsonObject names=d.getAsJsonObject("roles"); JsonArray frames=d.getAsJsonArray("frames");
        if(names.entrySet().size()<1||names.entrySet().size()>64||frames.size()<2||frames.size()>300) throw new IllegalArgumentException("Invalid clip bounds");
        roles=names.entrySet().stream().map(Map.Entry::getKey).toArray(String[]::new);
        rotations=new float[frames.size()][roles.length*4]; offsets=new float[frames.size()][3];
        for(int i=0;i<frames.size();i++) {
            JsonObject frame=frames.get(i).getAsJsonObject();JsonObject q=frame.getAsJsonObject("rotations");
            for(int r=0;r<roles.length;r++) {
                JsonArray a=q.getAsJsonArray(roles[r]);float norm=0;
                if(a==null||a.size()!=4) throw new IllegalArgumentException("Missing role quaternion");
                for(int j=0;j<4;j++) {float v=finite(a.get(j));rotations[i][r*4+j]=v;norm+=v*v;}
                if(Math.abs(norm-1)>1e-3) throw new IllegalArgumentException("Non-unit walk quaternion");
            }
            JsonArray off=frame.getAsJsonArray("pelvisOffset");if(off.size()!=3) throw new IllegalArgumentException("Bad pelvis offset");
            for(int j=0;j<3;j++) {offsets[i][j]=finite(off.get(j));if(Math.abs(offsets[i][j])>1)throw new IllegalArgumentException("Unbounded walk offset");}
        }
    }
    private static float finite(JsonElement e) {float f=e.getAsFloat();if(!Float.isFinite(f)) throw new IllegalArgumentException("Nonfinite clip value");return f;}
    public Pose newPose() {return new Pose(roles.length);}
    /** Seconds of animation: frames / fps. */
    public float durationSeconds() {return (float) rotations.length / fps;}
    public void sample(double cycles,float weight,Pose out) {
        if(!Double.isFinite(cycles)||!Float.isFinite(weight)||out.rotations.length!=roles.length*4) throw new IllegalArgumentException("Bad walk sample");
        double t=(cycles-Math.floor(cycles))*rotations.length;
        int a=(int)t,b=(a+1)%rotations.length;float f=(float)(t-a);
        for(int r=0;r<roles.length;r++) slerp(rotations[a],r*4,rotations[b],r*4,f,out.rotations,r*4);
        for(int i=0;i<3;i++) out.offset[i]=offsets[a][i]+(offsets[b][i]-offsets[a][i])*f;
        out.weight=Math.max(0,Math.min(1,weight));
    }
    /** Identical to {@link #sample} except the phase is clamped to the final
     *  frame instead of wrapping; one-shot clips hold their last frame. */
    public void sampleClamped(double cycles,float weight,Pose out) {
        if(!Double.isFinite(cycles)||!Float.isFinite(weight)||out.rotations.length!=roles.length*4) throw new IllegalArgumentException("Bad walk sample");
        double phase=Math.max(0,Math.min(1,cycles));
        double t=phase*rotations.length;
        int a=(int)t;
        if(a>=rotations.length) a=rotations.length-1;
        int b=Math.min(a+1,rotations.length-1);
        float f=(float)(t-a);
        for(int r=0;r<roles.length;r++) slerp(rotations[a],r*4,rotations[b],r*4,f,out.rotations,r*4);
        for(int i=0;i<3;i++) out.offset[i]=offsets[a][i]+(offsets[b][i]-offsets[a][i])*f;
        out.weight=Math.max(0,Math.min(1,weight));
    }
    /** Whether this clip uses the same ordered role layout as another clip. */
    public boolean hasSameRoles(WalkClip other) {
        if(other==null) return false;
        if(roles.length!=other.roles.length) return false;
        for(int i=0;i<roles.length;i++) if(!roles[i].equals(other.roles[i])) return false;
        return true;
    }
    public static void rotation(myau.platform.math.Matrix4f m,float[] out,int o) {
        double sx=Math.sqrt(m.m00*m.m00+m.m01*m.m01+m.m02*m.m02),sy=Math.sqrt(m.m10*m.m10+m.m11*m.m11+m.m12*m.m12),sz=Math.sqrt(m.m20*m.m20+m.m21*m.m21+m.m22*m.m22);
        double a=m.m00/sx,b=m.m10/sy,c=m.m20/sz,d=m.m01/sx,e=m.m11/sy,f=m.m21/sz,g=m.m02/sx,h=m.m12/sy,i=m.m22/sz;
        double x,y,z,w,t=a+e+i;
        if(t>0) {double v=Math.sqrt(1+t)*2;w=v/4;x=(h-f)/v;y=(c-g)/v;z=(d-b)/v;}
        else if(a>e&&a>i) {double v=Math.sqrt(1+a-e-i)*2;x=v/4;y=(b+d)/v;z=(c+g)/v;w=(h-f)/v;}
        else if(e>i) {double v=Math.sqrt(1+e-a-i)*2;x=(b+d)/v;y=v/4;z=(f+h)/v;w=(c-g)/v;}
        else {double v=Math.sqrt(1+i-a-e)*2;x=(c+g)/v;y=(f+h)/v;z=v/4;w=(d-b)/v;}
        out[o]=(float)x;out[o+1]=(float)y;out[o+2]=(float)z;out[o+3]=(float)w;
    }
    public static void applyRotation(myau.platform.math.Matrix4f m,float[] q,int o) {
        float sx=(float)Math.sqrt(m.m00*m.m00+m.m01*m.m01+m.m02*m.m02),sy=(float)Math.sqrt(m.m10*m.m10+m.m11*m.m11+m.m12*m.m12),sz=(float)Math.sqrt(m.m20*m.m20+m.m21*m.m21+m.m22*m.m22);
        float x=q[o],y=q[o+1],z=q[o+2],w=q[o+3];
        m.m00=(1-2*(y*y+z*z))*sx;m.m01=2*(x*y+z*w)*sx;m.m02=2*(x*z-y*w)*sx;
        m.m10=2*(x*y-z*w)*sy;m.m11=(1-2*(x*x+z*z))*sy;m.m12=2*(y*z+x*w)*sy;
        m.m20=2*(x*z+y*w)*sz;m.m21=2*(y*z-x*w)*sz;m.m22=(1-2*(x*x+y*y))*sz;
    }

    public static void slerp(float[] a,int ai,float[] b,int bi,float t,float[] out,int oi) {
        double dot=0;for(int j=0;j<4;j++) dot+=a[ai+j]*b[bi+j];
        double sign=dot<0?-1:1;dot=Math.max(0,Math.min(1,Math.abs(dot)));
        double u=1-t,v=t;
        if(dot<.9995) {double angle=Math.acos(dot),sin=Math.sin(angle);u=Math.sin((1-t)*angle)/sin;v=Math.sin(t*angle)/sin;}
        double norm=0;
        for(int j=0;j<4;j++) {float x=(float)(a[ai+j]*u+b[bi+j]*v*sign);out[oi+j]=x;norm+=x*x;}
        float inv=(float)(1/Math.sqrt(norm));for(int j=0;j<4;j++) out[oi+j]*=inv;
    }
}
