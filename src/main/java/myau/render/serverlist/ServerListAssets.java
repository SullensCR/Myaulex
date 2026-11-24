package myau.render.serverlist;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.multiplayer.ServerData;

/** Local assets and a bounded decoded-favicon cache; never contacts a design/CDN at runtime. */
public final class ServerListAssets {
    private final Map<String,BufferedImage> icons=new HashMap<>(),flags=new HashMap<>();
    private final LinkedHashMap<String,BufferedImage> favicons=new LinkedHashMap<>(16,.75f,true);
    public BufferedImage icon(String name) { return icons.computeIfAbsent(name,k->{
        BufferedImage image=load(k+".png");
        if(image!=null&&k.equals("error"))for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)
            image.setRGB(x,y,(image.getRGB(x,y)&0xff000000)|0xff4242);
        return image;
    }); }
    public BufferedImage flag(String country) {
        if(country==null||!country.matches("[A-Z]{2}"))return null;
        return flags.computeIfAbsent(country,k->load("flags/"+k+".png"));
    }
    public BufferedImage favicon(ServerData server) {
        String raw=server.getBase64EncodedIconData();
        if(raw==null||raw.length()>65536)return null;
        if(favicons.containsKey(raw))return favicons.get(raw);
        BufferedImage value=null;
        try {
            byte[] bytes=java.util.Base64.getDecoder().decode(raw);
            try(var input=ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
                var readers=ImageIO.getImageReaders(input);
                if(readers.hasNext()) { var reader=readers.next();try {reader.setInput(input);if(reader.getWidth(0)==64&&reader.getHeight(0)==64)value=reader.read(0);}finally{reader.dispose();} }
            }
        } catch(java.io.IOException|IllegalArgumentException malformed) { /* Vanilla also rejects malformed server icons. */ }
        favicons.put(raw,value);while(favicons.size()>128)favicons.remove(favicons.keySet().iterator().next());
        return value;
    }
    private static BufferedImage load(String name) {
        try(var in=ServerListAssets.class.getResourceAsStream("/assets/myau/serverlist/"+name)) {
            return in==null?null:ImageIO.read(in);
        }catch(java.io.IOException invalid){throw new IllegalStateException("Invalid server-list asset "+name,invalid);}
    }
}
