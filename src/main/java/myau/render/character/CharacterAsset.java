package myau.render.character;

import com.google.gson.*;
import myau.platform.math.Matrix4f;
import myau.render.model.WalkClip;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Immutable, validated glTF data. Parsing and image decoding occur only at load. */
public final class CharacterAsset {
    public record Node(String name, int parent, float[] translation, float[] rotation, float[] scale) { }
    public record Skin(int[] joints, Matrix4f[] inverse) { }
    public record Material(BufferedImage image, String alpha, float cutoff, boolean doubleSided, float[] color) { }
    public record Primitive(int node, int skin, float[] positions, float[] normals, float[] uv,
                            float[] joints, float[] weights, int[] indices, Material material) { }
    public record Channel(int node, String path, float[] times, float[] values, int width, boolean step) { }
    public record Clip(String name, float duration, List<Channel> channels, boolean loop, String drive, float stride) { }
    public final Node[] nodes;
    public final int[] nodeOrder;
    public final Skin[] skins;
    public final List<Primitive> primitives;
    public final Map<String, Integer> roles;
    public final Map<String, Clip> clips;
    public final Map<String, int[][]> secondaryChains;
    public final Map<Integer,float[]> gripPose;
    public final int socket;
    public final float[] socketTranslation, socketRotation;
    public final float feetY, displayHeight, bodyHeight;

    private CharacterAsset(Node[] n, int[] order, Skin[] s, List<Primitive> p, Map<String,Integer> r, Map<String,Clip> c,
                           Map<String,int[][]> chains, Map<Integer,float[]> grip, int socket, float[] st, float[] sr, float fy, float dh, float bh) {
        nodes=n; nodeOrder=order; skins=s; primitives=List.copyOf(p); roles=Map.copyOf(r); clips=Map.copyOf(c);
        secondaryChains=Map.copyOf(chains);gripPose=Map.copyOf(grip); this.socket=socket; socketTranslation=st; socketRotation=sr;
        feetY=fy; displayHeight=dh; bodyHeight=bh;
    }

    public static CharacterAsset load(Path directory) throws IOException {
        try { return new Loader(directory).load(); }
        catch (IOException e) { throw e; }
        catch (RuntimeException e) { throw new IOException("Invalid character asset: " + e.getMessage(), e); }
    }

    private static final class Loader {
        final Path root;
        JsonObject doc, profile;
        ByteBuffer buffer;
        Node[] nodes;
        Map<String,Integer> names=new HashMap<>();
        Map<Integer, BufferedImage> images=new HashMap<>();
        Loader(Path root) throws IOException { this.root=root.toRealPath(); }
        Path file(String uri) throws IOException {
            if (uri.contains(":") || uri.contains("\\") || uri.startsWith("/")) throw new IOException("Invalid asset URI");
            Path p=root.resolve(uri).normalize();
            if (!p.startsWith(root) || !p.toRealPath().startsWith(root)) throw new IOException("Asset path escapes directory");
            return p;
        }
        JsonObject json(String name, long max) throws IOException {
            Path p=file(name); if(Files.size(p)>max) throw new IOException(name+" too large");
            return new JsonParser().parse(Files.readString(p)).getAsJsonObject();
        }
        CharacterAsset load() throws IOException {
            profile=json("character.json",1_000_000); doc=json("scene.gltf",16_000_000);
            require(profile.get("version").getAsInt()==1,"Unsupported character profile");
            JsonArray buffers=arr(doc,"buffers"); require(buffers.size()==1,"Expected one glTF buffer");
            JsonObject b=buffers.get(0).getAsJsonObject(); Path bin=file(b.get("uri").getAsString());
            require(Files.size(bin)<=256_000_000 && Files.size(bin)>=b.get("byteLength").getAsLong(),"Invalid buffer size");
            buffer=ByteBuffer.wrap(Files.readAllBytes(bin)).order(ByteOrder.LITTLE_ENDIAN);
            JsonArray ns=arr(doc,"nodes"); require(ns.size()>0 && ns.size()<=4096,"Invalid node count");
            int[] parents=new int[ns.size()]; Arrays.fill(parents,-1);
            for(int i=0;i<ns.size();i++) {
                JsonObject n=ns.get(i).getAsJsonObject();
                if(n.has("children")) for(JsonElement e:n.getAsJsonArray("children")) {
                    int child=e.getAsInt(); require(child>=0 && child<ns.size() && child!=i && parents[child]==-1,"Invalid node hierarchy"); parents[child]=i;
                }
            }
            nodes=new Node[ns.size()]; int[] depthByNode=new int[ns.size()];
            for(int i=0;i<nodes.length;i++) {
                int j=i, depth=0; while(j!=-1) { require(++depth<=nodes.length,"Cyclic node hierarchy"); j=parents[j]; }
                depthByNode[i]=depth;
                JsonObject n=ns.get(i).getAsJsonObject(); require(!n.has("matrix"),"Matrix nodes are unsupported; export TRS");
                String name=n.has("name")?n.get("name").getAsString():"";
                if(!name.isEmpty()) require(names.put(name,i)==null,"Duplicate node name: "+name);
                float[] t=vec(n,"translation",new float[]{0,0,0}), q=vec(n,"rotation",new float[]{0,0,0,1}), s=vec(n,"scale",new float[]{1,1,1});
                unitQuaternion(q); require(s[0]!=0 && s[1]!=0 && s[2]!=0,"Zero node scale"); nodes[i]=new Node(name,parents[i],t,q,s);
            }
            Map<String,Integer> roles=new HashMap<>();
            Set<Integer> roleNodes=new HashSet<>();
            for(var e:profile.getAsJsonObject("roles").entrySet()) {int node=index(e.getValue().getAsString());require(roleNodes.add(node),"Duplicate role node: "+e.getKey());roles.put(e.getKey(),node);}
            for(String key:new String[]{"pelvis","neck","head","rightHand","leftHand"}) require(roles.containsKey(key),"Missing required role: "+key);
            JsonObject so=profile.getAsJsonObject("itemSocket"); int socket=index(so.get("node").getAsString());
            float[] st=vec(so,"translation",new float[]{0,0,0}), sr=vec(so,"rotation",new float[]{0,0,0,1}); unitQuaternion(sr);
            float height=positive(profile,"bodyHeight"), display=positive(profile,"displayHeight"), feet=finite(profile.get("feetY").getAsFloat());
            Skin[] skins=skins(); List<Primitive> primitives=primitives(skins);
            Map<String,Clip> clips=clips(); require(clips.containsKey("idle"),"Missing idle clip");
            Map<String,int[][]> chains=new HashMap<>(); JsonObject cs=profile.getAsJsonObject("secondaryChains");
            if(cs!=null) for(var e:cs.entrySet()) { JsonArray a=e.getValue().getAsJsonArray(); int[][] list=new int[a.size()][];
                for(int i=0;i<a.size();i++) {JsonArray chain=a.get(i).getAsJsonArray();require(chain.size()>0,"Empty secondary chain");list[i]=new int[chain.size()];Set<Integer> unique=new HashSet<>();
                    for(int k=0;k<chain.size();k++){int node=index(chain.get(k).getAsString());require(unique.add(node),"Duplicate joint in secondary chain");if(k>0){int parent=nodes[node].parent();while(parent>=0&&parent!=list[i][k-1])parent=nodes[parent].parent();require(parent==list[i][k-1],"Secondary chain is not parent ordered");}list[i][k]=node;}}
                chains.put(e.getKey(),list); }
            Map<Integer,float[]> grip=new HashMap<>(); JsonObject gripJson=profile.getAsJsonObject("gripPose");
            if(gripJson!=null) for(var e:gripJson.entrySet()) {int node=index(e.getKey());JsonArray values=e.getValue().getAsJsonArray();require(values.size()==4,"Invalid grip quaternion");float[] q=new float[4];for(int i=0;i<4;i++)q[i]=finite(values.get(i).getAsFloat());unitQuaternion(q);grip.put(node,q);}
            Integer[] sorted=new Integer[nodes.length];for(int i=0;i<sorted.length;i++)sorted[i]=i;
            Arrays.sort(sorted,Comparator.comparingInt(i->depthByNode[i]));int[] order=new int[sorted.length];for(int i=0;i<order.length;i++)order[i]=sorted[i];
            return new CharacterAsset(nodes,order,skins,primitives,roles,clips,chains,grip,socket,st,sr,feet,display,height);
        }
        int index(String name) throws IOException { Integer i=names.get(name); if(i==null) throw new IOException("Missing node: "+name); return i; }
        Skin[] skins() throws IOException {
            JsonArray a=doc.has("skins")?doc.getAsJsonArray("skins"):new JsonArray(); Skin[] result=new Skin[a.size()];
            for(int i=0;i<a.size();i++) { JsonObject s=a.get(i).getAsJsonObject(); JsonArray js=arr(s,"joints");
                require(js.size()>0 && js.size()<=4096,"Invalid skin joints"); int[] joints=new int[js.size()];
                float[] inv=accessor(s.get("inverseBindMatrices").getAsInt(),"MAT4",5126); require(inv.length==joints.length*16,"Invalid inverse binds");
                Matrix4f[] matrices=new Matrix4f[joints.length];
                for(int j=0;j<joints.length;j++) {joints[j]=js.get(j).getAsInt(); require(joints[j]>=0&&joints[j]<nodes.length,"Invalid joint"); matrices[j]=new Matrix4f(); matrices[j].load(FloatBuffer.wrap(inv,j*16,16));}
                result[i]=new Skin(joints,matrices);
            } return result;
        }
        List<Primitive> primitives(Skin[] skins) throws IOException {
            List<Primitive> out=new ArrayList<>(); JsonArray ns=arr(doc,"nodes"), meshes=arr(doc,"meshes");
            for(int node=0;node<ns.size();node++) {JsonObject n=ns.get(node).getAsJsonObject(); if(!n.has("mesh")) continue;
                int si=n.has("skin")?n.get("skin").getAsInt():-1; require(si>=0&&si<skins.length,"Mesh must have skin");
                JsonObject mesh=meshes.get(n.get("mesh").getAsInt()).getAsJsonObject();
                for(JsonElement pe:arr(mesh,"primitives")) { JsonObject p=pe.getAsJsonObject(); require(integer(p,"mode",4)==4,"Only triangles supported"); JsonObject a=p.getAsJsonObject("attributes");
                    float[] pos=attribute(a,"POSITION","VEC3",5126), nor=attribute(a,"NORMAL","VEC3",5126), uv=attribute(a,"TEXCOORD_0","VEC2",5126), joints=attribute(a,"JOINTS_0","VEC4",5121,5123), weights=attribute(a,"WEIGHTS_0","VEC4",5126);
                    int count=pos.length/3; require(nor.length==count*3&&uv.length==count*2&&joints.length==count*4&&weights.length==count*4,"Mismatched vertex attributes");
                    float[] raw=accessor(p.get("indices").getAsInt(),"SCALAR",5121,5123,5125); int[] idx=new int[raw.length];
                    require(idx.length%3==0,"Invalid triangles"); for(int k=0;k<idx.length;k++){idx[k]=(int)raw[k]; require(idx[k]>=0&&idx[k]<count,"Invalid index");}
                    for(int k=0;k<joints.length;k++) require(joints[k]>=0&&joints[k]<skins[si].joints.length&&joints[k]==Math.floor(joints[k])&&weights[k]>=0,"Invalid skin weight");
                    for(int v=0;v<count;v++) {int o=v*4;float sum=weights[o]+weights[o+1]+weights[o+2]+weights[o+3];require(Math.abs(sum-1f)<=.01f,"Invalid skin weight sum");for(int k=0;k<4;k++)weights[o+k]/=sum;}
                    out.add(new Primitive(node,si,pos,nor,uv,joints,weights,idx,material(p.has("material")?p.get("material").getAsInt():-1)));
                }
            } require(!out.isEmpty()&&out.size()<=4096,"Invalid mesh count"); return out;
        }
        Material material(int index) throws IOException {
            if(index<0) return new Material(null,"OPAQUE",.5f,false,new float[]{1,1,1,1});
            JsonObject m=arr(doc,"materials").get(index).getAsJsonObject(); String alpha=m.has("alphaMode")?m.get("alphaMode").getAsString():"OPAQUE";
            require(alpha.equals("OPAQUE")||alpha.equals("MASK")||alpha.equals("BLEND"),"Invalid alpha mode");
            float cutoff=m.has("alphaCutoff")?finite(m.get("alphaCutoff").getAsFloat()):.5f; boolean ds=m.has("doubleSided")&&m.get("doubleSided").getAsBoolean();
            JsonObject p=m.has("pbrMetallicRoughness")?m.getAsJsonObject("pbrMetallicRoughness"):new JsonObject(); float[] color=vec(p,"baseColorFactor",new float[]{1,1,1,1}); BufferedImage image=null;
            if(p.has("baseColorTexture")) {int ti=p.getAsJsonObject("baseColorTexture").get("index").getAsInt(); int source=arr(doc,"textures").get(ti).getAsJsonObject().get("source").getAsInt(); image=images.get(source);
                if(image==null) {String uri=arr(doc,"images").get(source).getAsJsonObject().get("uri").getAsString(); Path path=file(uri); require(Files.size(path)<=32_000_000,"Texture too large"); image=ImageIO.read(path.toFile()); require(image!=null&&image.getWidth()<=4096&&image.getHeight()<=4096,"Invalid texture"); images.put(source,image);}}
            return new Material(image,alpha,cutoff,ds,color);
        }
        Map<String,Clip> clips() throws IOException {
            Map<String,JsonObject> animations=new HashMap<>(); if(doc.has("animations")) for(JsonElement e:doc.getAsJsonArray("animations")) {JsonObject a=e.getAsJsonObject(); require(animations.put(a.get("name").getAsString(),a)==null,"Duplicate animation");}
            Map<String,Clip> result=new HashMap<>();
            for(var entry:profile.getAsJsonObject("clips").entrySet()) {JsonObject spec=entry.getValue().getAsJsonObject(), a=animations.get(spec.get("animation").getAsString()); require(a!=null,"Missing animation: "+entry.getKey());
                List<Channel> channels=new ArrayList<>(); float duration=0;
                for(JsonElement ce:arr(a,"channels")) {JsonObject c=ce.getAsJsonObject(), target=c.getAsJsonObject("target"), sampler=arr(a,"samplers").get(c.get("sampler").getAsInt()).getAsJsonObject();
                    int node=target.get("node").getAsInt(); require(node>=0&&node<nodes.length,"Invalid animation target"); String path=target.get("path").getAsString(); require(path.equals("rotation")||path.equals("translation")||path.equals("scale"),"Unsupported animation path");
                    String interpolation=sampler.has("interpolation")?sampler.get("interpolation").getAsString():"LINEAR"; require(interpolation.equals("LINEAR")||interpolation.equals("STEP"),"Unsupported interpolation");
                    int width=path.equals("rotation")?4:3; float[] times=accessor(sampler.get("input").getAsInt(),"SCALAR",5126), values=accessor(sampler.get("output").getAsInt(),width==4?"VEC4":"VEC3",5126); require(values.length==times.length*width,"Invalid animation sampler");
                    for(int i=0;i<times.length;i++) {require(times[i]>=0&&(i==0||times[i]>times[i-1]),"Invalid animation time"); if(width==4){float[] q=Arrays.copyOfRange(values,i*4,i*4+4); unitQuaternion(q); System.arraycopy(q,0,values,i*4,4);}}
                    duration=Math.max(duration,times[times.length-1]); channels.add(new Channel(node,path,times,values,width,interpolation.equals("STEP")));
                }
                boolean loop=spec.has("loop")&&spec.get("loop").getAsBoolean(); String drive=spec.has("drive")?spec.get("drive").getAsString():"time"; float stride=spec.has("stride")?finite(spec.get("stride").getAsFloat()):0;
                require(drive.equals("time")||drive.equals("distance"),"Invalid clip drive"); if(drive.equals("distance")) require(stride>0,"Invalid clip stride");
                result.put(entry.getKey(),new Clip(entry.getKey(),duration,List.copyOf(channels),loop,drive,stride));
            } return result;
        }
        float[] attribute(JsonObject a,String name,String type,int... types) throws IOException {require(a.has(name),"Missing attribute: "+name); return accessor(a.get(name).getAsInt(),type,types);}
        float[] accessor(int index,String type,int... types) throws IOException {
            JsonObject a=arr(doc,"accessors").get(index).getAsJsonObject(); int component=a.get("componentType").getAsInt(); boolean supported=false; for(int t:types) if(t==component) supported=true;
            require(supported&&type.equals(a.get("type").getAsString())&&!a.has("sparse")&&(!a.has("normalized")||!a.get("normalized").getAsBoolean()),"Unsupported accessor");
            int width=switch(type){case "SCALAR"->1;case "VEC2"->2;case "VEC3"->3;case "VEC4"->4;case "MAT4"->16;default->throw new IOException("Bad accessor type");};
            int count=a.get("count").getAsInt(), size=component==5121?1:component==5123?2:4; require(count>0&&count<=2_000_000,"Invalid accessor count");
            JsonObject view=arr(doc,"bufferViews").get(a.get("bufferView").getAsInt()).getAsJsonObject(); int offset=integer(view,"byteOffset",0), length=view.get("byteLength").getAsInt(), start=integer(a,"byteOffset",0), stride=integer(view,"byteStride",width*size);
            require(view.get("buffer").getAsInt()==0&&offset>=0&&length>=0&&start>=0&&stride>=width*size&&(long)offset+length<=buffer.limit()&&(long)start+(long)(count-1)*stride+width*size<=length,"Accessor outside buffer");
            float[] result=new float[count*width]; for(int i=0;i<count;i++) for(int j=0;j<width;j++){int at=offset+start+i*stride+j*size; result[i*width+j]=finite(component==5126?buffer.getFloat(at):component==5121?Byte.toUnsignedInt(buffer.get(at)):component==5123?Short.toUnsignedInt(buffer.getShort(at)):(float)Integer.toUnsignedLong(buffer.getInt(at)));} return result;
        }
    }
    static JsonArray arr(JsonObject o,String name) throws IOException { JsonArray a=o.getAsJsonArray(name); if(a==null) throw new IOException("Missing "+name); return a; }
    static int integer(JsonObject o,String key,int fallback){return o.has(key)?o.get(key).getAsInt():fallback;}
    static float finite(float v) throws IOException {require(Float.isFinite(v),"Nonfinite value"); return v;}
    static float positive(JsonObject o,String key) throws IOException {float v=finite(o.get(key).getAsFloat()); require(v>0,"Invalid "+key);return v;}
    static float[] vec(JsonObject o,String key,float[] fallback) throws IOException {if(!o.has(key))return fallback; JsonArray a=o.getAsJsonArray(key);require(a.size()==fallback.length,"Invalid "+key);float[] r=new float[a.size()];for(int i=0;i<r.length;i++)r[i]=finite(a.get(i).getAsFloat());return r;}
    static void unitQuaternion(float[] q) throws IOException {double n=0;for(float v:q)n+=v*v;require(Math.abs(n-1)<1e-3,"Invalid unit quaternion");n=Math.sqrt(n);for(int i=0;i<4;i++)q[i]/=(float)n;}
    static void require(boolean condition,String message) throws IOException {if(!condition)throw new IOException(message);}
}
