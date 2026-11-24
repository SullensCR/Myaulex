package myau.render.model;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Model calibration resolved once when an asset is loaded. */
public final class AnimationRigProfile {
    public static final class Hinge {
        public final String role;
        public final float[] axis;
        public final float min, max;
        Hinge(String role, float[] axis, float min, float max) {
            this.role=role; this.axis=axis; this.min=min; this.max=max;
        }
    }
    /** One baked clip entry from the profile's {@code clips} map. */
    public static final class ClipSpec {
        public final String file;
        public final String drive;
        public final boolean loop;
        public final String category;
        ClipSpec(String file, String drive, boolean loop, String category) {
            this.file=file; this.drive=drive; this.loop=loop; this.category=category;
        }
    }
    public final float scale;
    public final String walkClip;
    private final Map<String,String> roles=new LinkedHashMap<>();
    private final Map<String,Hinge> hinges=new LinkedHashMap<>();
    private final Map<String,GlaceonPose.NodePose> neutral=new LinkedHashMap<>(), grip=new LinkedHashMap<>();
    private final Map<String,ClipSpec> clips=new LinkedHashMap<>();
    private final List<String> clipNames, roleNames;

    public static AnimationRigProfile load(Path file, JsonArray nodes) throws IOException {
        try {
            if (Files.size(file)>262144) throw new IllegalArgumentException("Rig profile too large");
            return new AnimationRigProfile(new JsonParser().parse(new String(Files.readAllBytes(file),StandardCharsets.UTF_8)).getAsJsonObject(),nodes);
        } catch (RuntimeException e) { throw new IOException("Invalid animation rig profile: "+e.getMessage(),e); }
    }
    private AnimationRigProfile(JsonObject d, JsonArray nodes) {
        require(d.get("schema").getAsInt()==1,"Unsupported schema");
        walkClip=d.has("walkClip")?d.get("walkClip").getAsString():null;
        scale=d.get("scale").getAsFloat(); require(Float.isFinite(scale)&&scale>=.25f&&scale<=3,"Invalid scale");
        Map<String,Integer> names=new HashMap<>(); int[] parents=new int[nodes.size()]; Arrays.fill(parents,-1);
        for(int i=0;i<nodes.size();i++) {
            JsonObject n=nodes.get(i).getAsJsonObject();
            if(n.has("name")) require(names.put(n.get("name").getAsString(),i)==null,"Ambiguous bone name");
            if(n.has("children")) for(JsonElement c:n.getAsJsonArray("children")) {
                int child=c.getAsInt(); require(child>=0&&child<nodes.size()&&parents[child]==-1,"Invalid hierarchy"); parents[child]=i;
            }
        }
        for(int i=0;i<parents.length;i++) { int p=i,steps=0; while(p>=0) { require(++steps<=parents.length,"Cyclic hierarchy"); p=parents[p]; } }
        for(Map.Entry<String,JsonElement> e:d.getAsJsonObject("roles").entrySet()) {
            String name=e.getValue().getAsString(); require(names.containsKey(name),"Missing role bone: "+name); roles.put(e.getKey(),name);
        }
        for(String role:Arrays.asList("pelvis","spine","neck","head","upperArm.R","upperArm.L","forearm.R","forearm.L","hand.R","hand.L","thigh.R","thigh.L","shin.R","shin.L","foot.R","foot.L")) require(roles.containsKey(role),"Missing role: "+role);
        require(new HashSet<>(roles.values()).size()==roles.size(),"Duplicate role bone");
        if(d.has("clips")) clips.putAll(parseClips(d.getAsJsonObject("clips")));
        clipNames=List.copyOf(clips.keySet());
        roleNames=List.copyOf(roles.keySet());
        JsonObject basis=d.getAsJsonObject("basis"); float[] f=vector(basis.get("forward"),3),u=vector(basis.get("up"),3),r=vector(basis.get("right"),3);
        require(unit(f)&&unit(u)&&unit(r)&&Math.abs(dot(f,u))<1e-4&&Math.abs(dot(f,r))<1e-4&&Math.abs(dot(u,r))<1e-4,"Invalid character basis");
        Set<String> secondary=new HashSet<>();
        for(JsonElement chain:d.getAsJsonArray("secondaryChains")) {
            int previous=-1; require(chain.getAsJsonArray().size()>=2,"Short secondary chain");
            for(JsonElement item:chain.getAsJsonArray()) {
                String name=item.getAsString(); require(names.containsKey(name)&&secondary.add(name),"Invalid/duplicate chain bone: "+name);
                int index=names.get(name); require(previous<0||parents[index]==previous,"Disconnected secondary chain"); previous=index;
            }
        }
        JsonObject stance=d.getAsJsonObject("stance"); poses(stance.getAsJsonObject("neutral"),neutral,names); grip.putAll(neutral); poses(stance.getAsJsonObject("grip"),grip,names);
        for(Map.Entry<String,JsonElement> e:d.getAsJsonObject("hinges").entrySet()) {
            JsonObject h=e.getValue().getAsJsonObject(); String role=h.get("jointRole").getAsString(); float[] axis=vector(h.get("axis"),3),limits=vector(h.get("limitDegrees"),2);
            require(roles.containsKey(role)&&"character".equals(h.get("axisSpace").getAsString())&&unit(axis),"Invalid hinge: "+e.getKey());
            float sign=h.get("sign").getAsFloat(); require(sign==1||sign==-1,"Invalid hinge sign"); for(int i=0;i<3;i++) axis[i]*=sign;
            require(limits[0]<=0&&limits[1]>=35&&limits[0]<limits[1]&&limits[0]>=-180&&limits[1]<=180,"Invalid hinge limits");
            hinges.put(e.getKey(),new Hinge(role,axis,limits[0],limits[1]));
        }
        for(String h:Arrays.asList("elbow.R","elbow.L","knee.R","knee.L")) require(hinges.containsKey(h),"Missing hinge: "+h);
    }
    /**
     * Parse only the {@code clips} map of a rig profile. The rig nodes are not
     * needed, so command surfaces can validate a clip name without loading the
     * model or a graphics context.
     */
    public static Map<String,ClipSpec> loadClips(Path file) throws IOException {
        try {
            if (Files.size(file)>262144) throw new IllegalArgumentException("Rig profile too large");
            JsonObject d=new JsonParser().parse(new String(Files.readAllBytes(file),StandardCharsets.UTF_8)).getAsJsonObject();
            return d.has("clips")?parseClips(d.getAsJsonObject("clips")):Map.of();
        } catch (RuntimeException e) { throw new IOException("Invalid animation rig profile: "+e.getMessage(),e); }
    }

    private static Map<String,ClipSpec> parseClips(JsonObject clipsObj) {
        Map<String,ClipSpec> parsed=new LinkedHashMap<>();
        for(Map.Entry<String,JsonElement> e:clipsObj.entrySet()) {
            String name=e.getKey();
            require(!name.isEmpty(),"Clip name must not be empty");
            JsonObject c=e.getValue().getAsJsonObject();
            String drive=c.get("drive").getAsString();
            require("distance".equals(drive)||"time".equals(drive),"Invalid clip drive: "+name);
            boolean loop=c.get("loop").getAsBoolean();
            String file=c.get("file").getAsString();
            require(!file.isEmpty(),"Clip file must not be empty: "+name);
            String category=c.get("category").getAsString();
            require(!category.isEmpty(),"Clip category must not be empty: "+name);
            parsed.put(name,new ClipSpec(file,drive,loop,category));
        }
        return parsed;
    }

    private static void poses(JsonObject data, Map<String,GlaceonPose.NodePose> dest,Map<String,Integer> names) {
        for(Map.Entry<String,JsonElement> e:data.entrySet()) {
            require(names.containsKey(e.getKey()),"Unknown stance bone: "+e.getKey()); JsonObject v=e.getValue().getAsJsonObject();
            dest.put(e.getKey(),new GlaceonPose.NodePose(vector(v.get("translation"),3),vector(v.get("rotation"),4)));
        }
    }
    private static float[] vector(JsonElement e,int n) {
        JsonArray a=e.getAsJsonArray(); require(a.size()==n,"Bad vector length"); float[] v=new float[n];
        for(int i=0;i<n;i++) { v[i]=a.get(i).getAsFloat(); require(Float.isFinite(v[i]),"Nonfinite vector"); } return v;
    }
    private static float dot(float[] a,float[] b) { return a[0]*b[0]+a[1]*b[1]+a[2]*b[2]; }
    private static boolean unit(float[] a) { return Math.abs(dot(a,a)-1)<1e-4; }
    private static void require(boolean condition,String message) { if(!condition) throw new IllegalArgumentException(message); }
    public String bone(String role) { String name=roles.get(role); if(name==null) throw new IllegalArgumentException("Unknown role: "+role); return name; }
    public Hinge hinge(String name) { Hinge h=hinges.get(name); if(h==null) throw new IllegalArgumentException("Unknown hinge: "+name); return h; }
    public Map<String,GlaceonPose.NodePose> pose(boolean holding) { return Collections.unmodifiableMap(holding?grip:neutral); }
    /** Baked clip names in declaration order. */
    public List<String> clipNames() { return clipNames; }
    /** Baked clip specs by name, unmodifiable. */
    public Map<String,ClipSpec> clips() { return Collections.unmodifiableMap(clips); }
    /** The profile's {@code roles} key order, which every baked clip shares. */
    public List<String> roleNames() { return roleNames; }
}
