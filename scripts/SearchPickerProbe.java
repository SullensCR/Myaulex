package myau;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import myau.platform.GlfwProbeContext;
import myau.platform.Keyboard;
import myau.render.clickgui.EntityPickerTextures;
import myau.render.ui.*;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Hidden GL render of real shared picker states, without client services or credentials. */
public final class SearchPickerProbe {
    public static void main(String[] args) throws Exception {
        Path out=Path.of(args.length==0?"target/search-picker":args[0]);Files.createDirectories(out);
        Set<String> selected=new HashSet<>();
        var picker=new UiSearchPicker<>(List.of("Player","Zombie","Creeper","Skeleton","Wolf","Rabbit","Cow"),s->s,s->"entity:"+s,true,selected::contains,s->{if(!selected.add(s))selected.remove(s);});
        var scene=new UiSearchPickerScene();
        try(var context=new GlfwProbeContext(900,650);var ui=new UiRenderer()) {
            var textures=new HashMap<String,Integer>();
            for(String type:myau.config.EntityTargets.available()) {
                var face=EntityPickerTextures.face(type);
                try(var stream=SearchPickerProbe.class.getResourceAsStream("/assets/minecraft/"+face.texture().getResourcePath())) {
                    var image=ImageIO.read(stream);var pixels=BufferUtils.createByteBuffer(image.getWidth()*image.getHeight()*4);
                    for(int y=0;y<image.getHeight();y++) for(int x=0;x<image.getWidth();x++) {int argb=image.getRGB(x,y);pixels.put((byte)(argb>>16)).put((byte)(argb>>8)).put((byte)argb).put((byte)(argb>>24));}
                    pixels.flip();int id=GL11.glGenTextures();GL11.glBindTexture(GL11.GL_TEXTURE_2D,id);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
                    GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,image.getWidth(),image.getHeight(),0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
                    textures.put(type,id);
                }
            }
            try {
            for(int state=0;state<14;state++) {
                if(state==1) {picker.key('\0',Keyboard.KEY_RETURN);picker.key('\0',Keyboard.KEY_DOWN);picker.key('\0',Keyboard.KEY_DOWN);}
                if(state==2) picker.paste("no match");
                if(state==3) {for(int i=0;i<8;i++) picker.key('\0',Keyboard.KEY_BACK);}
                if(state>=4 && !picker.query().isEmpty()) throw new AssertionError("Expected empty query: "+picker.query());
                if(state==7||state==9) {
                    var l=picker.layout(450,325);var row=picker.row(l,state==7?0:2);
                    picker.pointer(l,row.x()+row.width()/2,row.y()+row.height()/2);
                }
                ui.enterSurface(UiRenderer.Surface.SCREEN,picker);
                try {
                    picker.frame(state==10?2_850_000_000L:1_000_000_000L+state*200_000_000L,state<4?UiMotion.Mode.OFF:UiMotion.Mode.FULL);
                    ui.beginFrame(900,650,450,325);
                    for(int x=0;x<450;x+=9) for(int y=0;y<325;y+=9)
                        ui.rect(x,y,9,9,0,((x+y)/9%2==0)?0xffe8e5d4:0xff262a32);
                    var layout=picker.layout(450,325);
                    UiDialog.backdrop(ui,450,325,1,UiDialog.Overlay.DIM);
                    scene.renderContent(ui,picker,layout,"entities",(key,x,y,w,h)->{
                        String type=key.substring(7);var face=EntityPickerTextures.face(type);
                        float scale=Math.min(w/face.width(),h/face.height()),dw=face.width()*scale,dh=face.height()*scale;
                        ui.texture(textures.get(type),x+(w-dw)/2,y+(h-dh)/2,dw,dh,face.u0(),face.v0(),face.u1(),face.v1());
                    },state>=11?(state==11?.8f:state==12?.5f:.2f):state<4||state>=7?1:(state==4?.05f:state==5?.10f:.20f),state<11);
                    ui.endFrame();
                } finally {ui.leaveSurface();}
                if(GL11.glGetError()!=GL11.GL_NO_ERROR) throw new AssertionError("Picker GL error");
                ByteBuffer bytes=BufferUtils.createByteBuffer(900*650*4);GL11.glReadPixels(0,0,900,650,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,bytes);
                var image=new BufferedImage(900,650,BufferedImage.TYPE_INT_ARGB);
                for(int y=0;y<650;y++) for(int x=0;x<900;x++) {int i=((649-y)*900+x)*4;image.setRGB(x,y,0xff000000|((bytes.get(i)&255)<<16)|((bytes.get(i+1)&255)<<8)|(bytes.get(i+2)&255));}
                if(((image.getRGB(0,0)>>16)&255)>180) throw new AssertionError("Search backdrop did not dim the screen");
                ImageIO.write(image,"png",out.resolve("picker-"+state+".png").toFile());
                if(ui.stats().contains("blur passes 0")) throw new AssertionError("Missing backdrop blur");
            }
            System.out.println("Search picker render passed: "+ui.stats());
            } finally {textures.values().forEach(GL11::glDeleteTextures);}
        }
    }
}
