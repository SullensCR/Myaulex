package myau.argentum.render.terrain;
import com.google.gson.*;

/** Settings used by the terrain owner; existing client.json recovery and atomic writes own persistence. */
public record TerrainOptions(boolean compact,boolean sorting,int fade,int threads,int blendRadius,
        boolean optimizePasses,boolean safeEdges,boolean blockFaceCulling,boolean deferUpdates,boolean fogCulling,boolean rasterCulling,org.embeddedt.embeddium.impl.render.chunk.occlusion.AsyncOcclusionMode asyncOcclusion) {
    public static final TerrainOptions DEFAULT=new TerrainOptions(true,true,0,0,3,true,false,true,true,true,false,org.embeddedt.embeddium.impl.render.chunk.occlusion.AsyncOcclusionMode.EVERYTHING);
    public TerrainOptions {
        java.util.Objects.requireNonNull(asyncOcclusion);
        if(fade<0||fade>2000||threads<0||threads>64||blendRadius<0||blendRadius>14)
            throw new IllegalArgumentException("Invalid terrain settings range");
    }
    public static TerrainOptions read(JsonObject client){
        if(!client.has("terrain"))return DEFAULT;
        if(!client.get("terrain").isJsonObject())throw new IllegalArgumentException("Invalid terrain settings object");
        var j=client.getAsJsonObject("terrain");
        return new TerrainOptions(bool(j,"compact",true),bool(j,"sorting",true),number(j,"fade",0),number(j,"threads",0),number(j,"blend-radius",3),
            bool(j,"optimize-passes",true),bool(j,"safe-edges",false),bool(j,"block-face-culling",true),bool(j,"defer-updates",true),bool(j,"fog-culling",true),bool(j,"raster-culling",false),async(j));
    }
    private static org.embeddedt.embeddium.impl.render.chunk.occlusion.AsyncOcclusionMode async(JsonObject j){
        if(!j.has("async-occlusion"))return DEFAULT.asyncOcclusion;
        var value=j.get("async-occlusion");
        if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString())throw new IllegalArgumentException("async-occlusion");
        return org.embeddedt.embeddium.impl.render.chunk.occlusion.AsyncOcclusionMode.valueOf(value.getAsString());
    }
    private static boolean bool(JsonObject j,String key,boolean fallback){
        if(!j.has(key))return fallback;
        var v=j.get(key);if(!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isBoolean())throw new IllegalArgumentException(key);
        return v.getAsBoolean();
    }
    private static int number(JsonObject j,String key,int fallback){
        if(!j.has(key))return fallback;
        var v=j.get(key);if(!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isNumber()||!Double.isFinite(v.getAsDouble())||v.getAsDouble()!=v.getAsInt())throw new IllegalArgumentException(key);
        return v.getAsInt();
    }
    public void write(JsonObject client){
        var j=client.has("terrain")&&client.get("terrain").isJsonObject()?client.getAsJsonObject("terrain"):new JsonObject();
        j.addProperty("compact",compact);j.addProperty("sorting",sorting);j.addProperty("fade",fade);j.addProperty("threads",threads);j.addProperty("blend-radius",blendRadius);
        j.addProperty("optimize-passes",optimizePasses);j.addProperty("safe-edges",safeEdges);j.addProperty("block-face-culling",blockFaceCulling);j.addProperty("defer-updates",deferUpdates);j.addProperty("fog-culling",fogCulling);
        j.addProperty("raster-culling",rasterCulling);j.addProperty("async-occlusion",asyncOcclusion.name());
        client.add("terrain",j);
    }
}
