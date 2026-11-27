package myau.render.ui;

import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.function.Function;
import javax.imageio.ImageIO;
import myau.render.font.TextEngine;

/** Figma Page 2, frames 280:295 / 280:306 / 280:501. */
public final class UiSearchPickerScene {
    public static final TextEngine.Style LABEL=new TextEngine.Style("sn-pro",20,Map.of("wght",400f));
    private static final TextEngine.Style EMPTY=new TextEngine.Style("sn-pro",20,Map.of("wght",300f));
    private static final TextEngine.Style HINT=new TextEngine.Style("varela",13,Map.of());
    private final BufferedImage search=image("search.png"),check=image("check.png");
    private static BufferedImage image(String name) {
        try(var stream=UiSearchPickerScene.class.getResourceAsStream("/assets/myau/clickgui/"+name)) {
            if(stream==null) throw new IllegalStateException("Missing picker asset "+name);
            return ImageIO.read(stream);
        } catch(java.io.IOException e) {throw new IllegalStateException(e);}
    }
    public <T> void render(UiRenderer ui,UiSearchPicker<T> picker,UiSearchPicker.Layout layout,
                          String subject,Function<String,BufferedImage> icons) {
        render(ui,picker,layout,subject,(key,x,y,w,h)->{
            BufferedImage icon=icons.apply(key);if(icon!=null) ui.image(icon,x,y,w,h,0);
        });
    }
    @FunctionalInterface public interface IconPainter {void draw(String key,float x,float y,float width,float height);}
    public <T> void render(UiRenderer ui,UiSearchPicker<T> picker,UiSearchPicker.Layout layout,
                          String subject,IconPainter icons) {
        UiDialog.backdrop(ui,layout.width(),layout.height(),1,UiDialog.Overlay.DIM);
        renderContent(ui,picker,layout,subject,icons);
    }
    public <T> void renderContent(UiRenderer ui,UiSearchPicker<T> picker,UiSearchPicker.Layout layout,
                                 String subject,IconPainter icons) {
        float smoothing=ui.cornerSmoothing(0);
        try {
        UiRect p=layout.panel(),field=layout.search();
        // Two overlapping clips preserve the design's 19 px top and 15 px bottom corners.
        ui.pushRoundedClip(p.x(),p.y(),p.width(),p.height()+4,19);
        ui.pushRoundedClip(p.x(),p.y()-4,p.width(),p.height()+4,15);
        ui.blurPoints(p,0,40);
        ui.rect(p.x(),p.y(),p.width(),p.height(),0,0x59c8caf8);
        ui.popClip();ui.popClip();
        ui.gradient(field.x(),field.y(),field.width(),field.height(),15,0xb326273c,0xb30e0f1a);
        ui.image(search,field.x()+12,field.y()+6.5f,24,24,0);
        String text=picker.query().isEmpty()?"Search "+subject+"...":picker.query();
        ui.pushClip(field.x()+48,field.y(),field.width()-60,field.height());
        float textWidth=ui.textWidth(text,LABEL);
        float tx=field.x()+48-(picker.query().isEmpty()?0:Math.max(0,textWidth-(field.width()-65)));
        ui.text(text,tx,field.y()+25,LABEL,picker.query().isEmpty()?0x66ffffff:0xffffffff);
        ui.popClip();
        UiRect list=layout.list();ui.pushClip(list.x(),list.y(),list.width(),list.height());
        boolean any=picker.anySelected();
        for(int i=picker.first();i<picker.end();i++) {
            T item=picker.results().get(i);UiRect row=picker.row(layout,i);
            boolean active=picker.highlighted(item),selected=picker.selected(item);
            float hover=picker.visual(item,"hover",active?1:0),chosen=picker.visual(item,"chosen",selected?1:0);
            float bright=picker.visual(item,"bright",!any||selected||active?1:.5f);
            ui.rect(row.x(),row.y(),row.width(),row.height(),10,UiMotion.alpha(0x400b0b24,hover));
            if(hover>0) {
                ui.pushRoundedClip(row.x(),row.y(),row.width(),row.height(),10);
                ui.shadow(row.x()-4,row.y()-12,row.width()+8,12,0,0,1,0,2,UiMotion.alpha(0x4d000000,hover));
                ui.popClip();
            }
            icons.draw(picker.icon(item),row.x()+12,row.y()+2.5f,24,24);
            float max=picker.multiple()?(picker.hasSecondary(item)?240:264):291;
            ui.text(fit(ui,picker.label(item),max),row.x()+48,row.y()+21,LABEL,UiMotion.alpha(0xffffffff,bright));
            if(picker.hasSecondary(item)) {
                icons.draw("settings-2",row.x()+row.width()-49,row.y()+6.5f,16,16);
            }
            if(picker.multiple()) {
                float bx=row.x()+row.width()-24,by=row.y()+4.5f;
                ui.shadow(bx,by,20,20,5.43f,0,2.715f,0,0,0x66000000);
                ui.rect(bx,by,20,20,5.43f,0xff29293c);
                if(chosen>0) ui.image(check,bx+2.857f,by+2.714f,14.2857f,14.2857f,0,chosen);
            }
        }
        ui.popClip();
        if(picker.results().isEmpty()) {
            UiDialog.centeredText(ui,"No results found",p.x()+p.width()/2,p.y()+82,EMPTY,0xffffffff);
            UiDialog.centeredText(ui,"Try rewording it",p.x()+p.width()/2,p.y()+101,HINT,0xb3ffffff);
        }
        if(picker.results().size()>6) {
            float content=picker.results().size()*UiSearchPicker.ROW-4;
            float h=list.height()*list.height()/content;
            float y=list.y()+(list.height()-h)*picker.scrollOffset()/picker.maxScroll();
            ui.rect(p.x()+p.width()-3,y,2,h,1,0x80ffffff);
        }
        } finally {ui.cornerSmoothing(smoothing);}
    }
    private static String fit(UiRenderer ui,String text,float max) {
        int end=text.length();
        if(ui.textWidth(text,LABEL)<=max) return text;
        while(end>0&&ui.textWidth(text.substring(0,end)+"…",LABEL)>max) end=text.offsetByCodePoints(end,-1);
        return text.substring(0,end)+"…";
    }
}
