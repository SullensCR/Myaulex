package myau.argentum.render.entity;
import com.google.gson.*;

/** Entity-culling preferences; Config owns client.json recovery, merging and atomic writes. */
public record EntityCullingOptions(boolean enabled,int intervalMs) {
    public static final EntityCullingOptions DEFAULT=new EntityCullingOptions(true,50);
    public EntityCullingOptions {
        if(intervalMs<0||intervalMs>60000)throw new IllegalArgumentException("Invalid entity culling interval");
    }
    public static EntityCullingOptions read(JsonObject client){
        if(!client.has("entity-culling"))return DEFAULT;
        if(!client.get("entity-culling").isJsonObject())throw new IllegalArgumentException("Invalid entity culling object");
        var j=client.getAsJsonObject("entity-culling");
        return new EntityCullingOptions(bool(j,"enabled",true),number(j,"interval-ms",50));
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
        var j=client.has("entity-culling")&&client.get("entity-culling").isJsonObject()?client.getAsJsonObject("entity-culling"):new JsonObject();
        j.addProperty("enabled",enabled);j.addProperty("interval-ms",intervalMs);
        client.add("entity-culling",j);
    }
}
