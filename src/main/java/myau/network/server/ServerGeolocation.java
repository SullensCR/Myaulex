package myau.network.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bounded, screen-owned IPinfo cache. Lookups never run on the render/client thread. */
public final class ServerGeolocation implements AutoCloseable {
    public record Location(String ip,String countryCode,String country,String city) {
        public static final Location UNKNOWN=new Location("","","Unknown location","");
        public String label() { return city.isBlank()?country:city; }
    }
    private record Cached(Location value,long expires) {}
    private final LinkedHashMap<String,Cached> cache=new LinkedHashMap<>(16,.75f,true);
    private final Set<String> pending=new HashSet<>();
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(32),r->{Thread t=new Thread(r,"Myaulex-Geolocation");t.setDaemon(true);return t;});
    private boolean closed;
    public synchronized Location get(String literalIp) {
        String key=literalIp==null?"":literalIp;
        if (!key.isEmpty() && !literal(key)) return Location.UNKNOWN;
        Cached result=cache.get(key);
        if(!closed && (result==null||result.expires<System.nanoTime()) && pending.add(key)) {
            try { workers.execute(()->lookup(key)); }
            catch(java.util.concurrent.RejectedExecutionException busy) { pending.remove(key); }
        }
        return result==null?Location.UNKNOWN:result.value;
    }
    private void lookup(String ip) {
        Location value=Location.UNKNOWN;
        try {
            if(!ip.isEmpty()) {
                InetAddress address=InetAddress.getByName(ip);
                if(address.isAnyLocalAddress()||address.isLoopbackAddress()||address.isLinkLocalAddress()||address.isSiteLocalAddress()||address.isMulticastAddress()||(address.getAddress().length==16&&(address.getAddress()[0]&0xfe)==0xfc)) {
                    value=new Location(ip,"","Local network",""); store(ip,value);return;
                }
            }
            HttpURLConnection c=(HttpURLConnection)URI.create("https://ipinfo.io/"+(ip.isEmpty()?"json":ip+"/json")).toURL().openConnection();
            c.setConnectTimeout(2500);c.setReadTimeout(3000);c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept","application/json");c.setRequestProperty("User-Agent","Myaulex/2");
            try {
                if(c.getResponseCode()==200) try(InputStream input=c.getInputStream()) {
                    byte[] bytes=input.readNBytes(16385);if(bytes.length>16384)throw new java.io.IOException("Oversized geolocation response");
                    value=parse(new String(bytes,StandardCharsets.UTF_8));
                }
            } finally { c.disconnect(); }
        } catch(Exception unavailable) { /* Failed lookups are cached briefly; no address or identity is logged. */ }
        store(ip,value);
    }
    private synchronized void store(String ip,Location value) {
        pending.remove(ip);if(closed)return;
        cache.put(ip,new Cached(value,System.nanoTime()+TimeUnit.MINUTES.toNanos(value==Location.UNKNOWN||ip.isEmpty()?5:1440)));
        while(cache.size()>128)cache.remove(cache.keySet().iterator().next());
    }
    public static Location parse(String json) {
        JsonObject v=new JsonParser().parse(json).getAsJsonObject();
        String code=string(v,"country",2).toUpperCase(Locale.ROOT);
        if(!code.matches("[A-Z]{2}"))return Location.UNKNOWN;
        String ip=string(v,"ip",64),city=string(v,"city",100);
        if(!literal(ip))return Location.UNKNOWN;
        return new Location(ip,code,new Locale("",code).getDisplayCountry(Locale.ENGLISH),city);
    }
    private static boolean literal(String value) { return (value.contains(".")||value.contains(":"))&&value.matches("[0-9a-fA-F:.]{2,64}"); }
    private static String string(JsonObject v,String key,int max) {
        if(!v.has(key)||!v.get(key).isJsonPrimitive()||!v.getAsJsonPrimitive(key).isString())return "";
        String s=v.get(key).getAsString();return s.length()<=max && s.codePoints().noneMatch(Character::isISOControl)?s:"";
    }
    @Override public synchronized void close() { closed=true;cache.clear();pending.clear();workers.shutdownNow(); }
}
