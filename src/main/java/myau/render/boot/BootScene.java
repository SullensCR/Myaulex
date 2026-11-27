package myau.render.boot;

import java.awt.image.BufferedImage;
import java.util.Map;
import myau.Myau;
import myau.render.font.TextEngine;
import myau.render.ui.UiRenderer;

/** Boot composition, sized from the supplied 690x394 reference. */
public final class BootScene {
    private static final TextEngine.Style TITLE = new TextEngine.Style("sn-pro",14,Map.of("wght",700f));
    private static final TextEngine.Style VERSION = new TextEngine.Style("fredoka",10,Map.of("wght",400f));
    private static BufferedImage cat, shadow, spinner;
    private static int catPixels, spinnerPixels;
    public record Layout(float width,float height,float scale,float centerX,float catY,float barY,float titleBaseline,float spinnerY,float footerBaseline) {}

    private BootScene() {}

    public static void release() {
        Myau.renderer().releaseImage(cat);
        Myau.renderer().releaseImage(shadow);
        Myau.renderer().releaseImage(spinner);
        cat = shadow = spinner = null;
        catPixels = spinnerPixels = 0;
    }

    public static Layout layout(int physicalWidth,int physicalHeight) {
        if(physicalWidth<=0||physicalHeight<=0) throw new IllegalArgumentException("Invalid boot viewport");
        float scale=Math.min(physicalHeight/450f,physicalWidth/320f);
        float width=physicalWidth/scale,height=physicalHeight/scale,catY=height/2-118;
        float barY=catY+160.5f;
        return new Layout(width,height,scale,width/2,catY,barY,barY+27,barY+38.5f,height-40);
    }
    public static float progressFraction(int percent) {
        return percent<0?Float.NaN:Math.min(percent,100)/100f;
    }
    private static int withOpacity(int argb,float opacity) {
        int alpha=(int)(((argb>>>24)*opacity)+.5f);
        return (alpha<<24)|(argb&0x00ffffff);
    }
    public static float spinnerAngle(long now) {
        return Math.floorMod(now,1_100_000_000L)/1_100_000_000f*(float)(Math.PI*2);
    }
    public static void render(UiRenderer ui,int physicalWidth,int physicalHeight,String message,int percent,long now) {
        render(ui,physicalWidth,physicalHeight,message,percent,now,1f);
    }
    public static void render(UiRenderer ui,int physicalWidth,int physicalHeight,String message,int percent,long now,float loadingOpacity) {
        if(!Float.isFinite(loadingOpacity)) throw new IllegalArgumentException("Invalid boot opacity");
        loadingOpacity=Math.max(0,Math.min(1,loadingOpacity));
        Layout box=layout(physicalWidth,physicalHeight);
        int pixels=Math.max(1,Math.min(1816,Math.round(150*box.scale())));
        if(cat==null||pixels!=catPixels) {
            cat=BootArtwork.cat(pixels); shadow=BootArtwork.catShadow(pixels); catPixels=pixels;
        }
        ui.beginFrame(physicalWidth,physicalHeight,box.width(),box.height());
        try {
            ui.gradient(0,0,box.width(),box.height(),0,0xff191b2a,0xff141628);
            float catWidth=91,catX=box.centerX()-catWidth/2;
            float artworkScale=150f/catPixels;
            int pad=(int)Math.ceil(3*(2.5f*catPixels/150f));
            ui.image(shadow,catX-pad*artworkScale,box.catY()-pad*artworkScale,
                    shadow.getWidth()*artworkScale,shadow.getHeight()*artworkScale,0);
            ui.image(cat,catX,box.catY(),catWidth,150,0);
            float barX=box.centerX()-75;
            float fraction=progressFraction(percent);
            if(Float.isNaN(fraction)) {
                ui.rect(barX,box.barY(),150,6,3,withOpacity(0xff4c5373,loadingOpacity));
                float position=(float)(Math.sin(now/900_000_000.0)*.5+.5);
                ui.horizontalGradient(barX+position*120,box.barY(),30,6,3,
                        withOpacity(0xff899dff,loadingOpacity),withOpacity(0xffb9c5ff,loadingOpacity));
            } else if(fraction>0) {
                if(fraction<1) ui.rect(barX,box.barY(),150,6,3,withOpacity(0xff4c5373,loadingOpacity));
                ui.horizontalGradient(barX,box.barY(),150*fraction,6,3,
                        withOpacity(0xff899dff,loadingOpacity),withOpacity(0xffb9c5ff,loadingOpacity));
            } else {
                ui.rect(barX,box.barY(),150,6,3,withOpacity(0xff4c5373,loadingOpacity));
            }
            String label=message==null||message.isBlank()?"Starting Minecraft":message;
            float maxWidth=box.width()-32;
            TextEngine.Style title=TITLE;
            float textWidth=ui.textWidth(label,title);
            if(textWidth>maxWidth) {
                title=new TextEngine.Style("sn-pro",Math.max(8,14*maxWidth/textWidth),Map.of("wght",700f));
                textWidth=ui.textWidth(label,title);
            }
            ui.text(label,box.centerX()-textWidth/2,box.titleBaseline(),title,withOpacity(0xff686e93,loadingOpacity));
            if(loadingOpacity>0) {
                int spinPixels=Math.max(1,Math.min(2046,Math.round(25*box.scale())));
                if(spinner==null||spinPixels!=spinnerPixels) {spinner=BootArtwork.throbber(spinPixels);spinnerPixels=spinPixels;}
                ui.image(spinner,box.centerX()-12.5f,box.spinnerY(),25,25,spinnerAngle(now),loadingOpacity);
            }
            String version="Myaulex "+Myau.displayVersion;
            ui.text(version,box.centerX()-ui.textWidth(version,VERSION)/2,box.footerBaseline(),VERSION,0xff5f6586);
        } finally {ui.endFrame();}
    }
}
