package myau.argentum.render.particle;
import com.google.gson.*;

/** Particle culling preference; Config owns client.json recovery, merging and atomic writes. */
public record ParticleCullingOptions(boolean enabled) {
    public static final ParticleCullingOptions DEFAULT=new ParticleCullingOptions(true);
    public static ParticleCullingOptions read(JsonObject client){
        if(!client.has("particle-culling"))return DEFAULT;
        if(!client.get("particle-culling").isJsonObject())throw new IllegalArgumentException("Invalid particle culling object");
        var j=client.getAsJsonObject("particle-culling");
        if(!j.has("enabled"))return DEFAULT;
        var v=j.get("enabled");
        if(!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isBoolean())throw new IllegalArgumentException("enabled");
        return new ParticleCullingOptions(v.getAsBoolean());
    }
    public void write(JsonObject client){
        var j=client.has("particle-culling")&&client.get("particle-culling").isJsonObject()?client.getAsJsonObject("particle-culling"):new JsonObject();
        j.addProperty("enabled",enabled);
        client.add("particle-culling",j);
    }
}
