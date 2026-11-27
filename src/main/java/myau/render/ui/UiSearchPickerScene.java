package myau.render.ui;

import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.function.Function;
import javax.imageio.ImageIO;
import myau.render.font.TextEngine;

/** Shared search picker presentation. */
public final class UiSearchPickerScene {
    public static final TextEngine.Style LABEL=new TextEngine.Style("sn-pro",20,Map.of("wght",400f));
    private static final TextEngine.Style EMPTY=new TextEngine.Style("sn-pro",20,Map.of("wght",300f));
    private static final TextEngine.Style HINT=new TextEngine.Style("varela",13,Map.of());
    private final BufferedImage search=image("search.png"),check=image("check.png");
    private static final BufferedImage TOP_FADE=edgeFade(true), BOTTOM_FADE=edgeFade(false);
    private static BufferedImage edgeFade(boolean top) {
        BufferedImage mask=new BufferedImage(2,64,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<64;y++) {
            float t=top?1-y/63f:y/63f;
            int alpha=Math.round(t*t*(3-2*t)*255);
            for(int x=0;x<2;x++) mask.setRGB(x,y,(alpha<<24)|0xffffff);
        }
        return mask;
    }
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
        renderContent(ui,picker,layout,subject,icons,1,true);
    }
    static float spring(float progress, float decay, float frequency) {
        float t=Math.max(0,Math.min(1,progress));
        return (float)(1-Math.exp(-decay*t)*Math.cos(frequency*t)+t*Math.exp(-decay)*Math.cos(frequency));
    }
    static float dimension(float progress, boolean opening, boolean height) {
        float response=opening?spring(progress,height?5.5f:7f,height?8f:9f)
                :(float)(progress-(height?.38:.45)*Math.sin(Math.PI*progress)*(1-progress));
        return Math.max(-.02f,Math.min(1.06f,response));
    }
    public <T> void renderContent(UiRenderer ui,UiSearchPicker<T> picker,UiSearchPicker.Layout layout,
                                 String subject,IconPainter icons,float progress,boolean opening) {
        float smoothing=ui.cornerSmoothing(0);
        try {
        UiRect p=layout.panel(),field=layout.search();
        boolean animate=UiMotion.clientPolicy()==UiMotion.Mode.FULL;
        float w=animate?dimension(progress,opening,false):1, vertical=animate?dimension(progress,opening,true):1;
        float width=Math.max(1,150+(p.width()-150)*w), height=Math.max(1,40+(p.height()-40)*vertical);
        float x=p.x()+(p.width()-width)/2;
        float radius=Math.min(22,Math.min(width,height)/2);
        ui.shadow(x,p.y(),width,height,radius,0,12,0,4,0x55000000);
        ui.pushRoundedClip(x,p.y(),width,height,radius);
        ui.blurPoints(new UiRect(x,p.y(),width,height),0,40);
        ui.rect(x,p.y(),width,height,0,0x59c8caf8);
        UiRect list=layout.list();ui.pushClip(list.x(),field.y(),list.width(),list.y()+list.height()-field.y());
        boolean any=picker.anySelected();
        int highlighted=-1;
        for(int i=picker.first();i<picker.end();i++) if(picker.highlighted(picker.results().get(i))) {highlighted=i;break;}
        float visible=picker.highlightVisibility(highlighted>=0);
        float position=picker.highlightPosition(highlighted*UiSearchPicker.ROW,highlighted>=0,visible);
        float highlightAlpha=visible*(animate?Math.max(0,Math.min(1,(width/p.width()-.9f)/.1f)):1);
        if(highlightAlpha>0) {
            float y=list.y()+position-picker.scrollOffset(), glow=picker.highlightGlow(layout);
            ui.pushRoundedClip(list.x(),y,list.width(),UiSearchPicker.ROW_HEIGHT,14);
            ui.rect(list.x(),y,list.width(),UiSearchPicker.ROW_HEIGHT,0,UiMotion.alpha(0x400b0b24,highlightAlpha));
            if(glow>0) ui.horizontalGradient(list.x(),y,glow,UiSearchPicker.ROW_HEIGHT,0,0x00ffffff,UiMotion.alpha(0x2dffffff,highlightAlpha));
            if(glow<list.width()) ui.horizontalGradient(list.x()+glow,y,list.width()-glow,UiSearchPicker.ROW_HEIGHT,0,UiMotion.alpha(0x2dffffff,highlightAlpha),0x00ffffff);
            ui.popClip();
        }
        for(int i=picker.first();i<picker.end();i++) {
            T item=picker.results().get(i);UiRect base=picker.row(layout,i);
            float reveal=UiMotion.clientPolicy()==UiMotion.Mode.FULL
                    ?Math.max(0,Math.min(1,progress*1.6f-Math.min(i,6)*.09f))*Math.max(0,Math.min(1,(width/p.width()-.9f)/.1f)):1;
            UiRect row=new UiRect(base.x(),base.y()-(1-reveal)*10,base.width(),base.height());
            boolean active=picker.highlighted(item),selected=picker.selected(item);
            float chosen=picker.visual(item,"chosen",selected?1:0);
            float bright=picker.visual(item,"bright",!any||selected||active?1:.5f);
            if(reveal>0.5f) icons.draw(picker.icon(item),row.x()+12,row.y()+5,24,24);
            float max=row.width()-(picker.multiple()?(picker.hasSecondary(item)?111:87):60);
            ui.text(fit(ui,picker.label(item),max),row.x()+48,row.y()+24,LABEL,UiMotion.alpha(0xffffffff,bright*reveal));
            if(reveal>0.5f && picker.hasSecondary(item)) {
                icons.draw("settings-2",row.x()+row.width()-49,row.y()+9,16,16);
            }
            if(picker.multiple()) {
                float bx=row.x()+row.width()-24,by=row.y()+7;
                ui.shadow(bx,by,20,20,5.43f,0,2.715f,0,0,UiMotion.alpha(0x66000000,reveal));
                ui.rect(bx,by,20,20,5.43f,UiMotion.alpha(0xff29293c,reveal));
                if(chosen>0) ui.image(check,bx+2.857f,by+2.714f,14.2857f,14.2857f,0,chosen*reveal);
            }
        }
        if(picker.scrollOffset()>0) ui.blurMaskPoints(TOP_FADE,new UiRect(list.x(),field.y(),list.width(),list.y()-field.y()+24),8);
        if(picker.scrollOffset()<picker.maxScroll()) ui.blurMaskPoints(BOTTOM_FADE,new UiRect(list.x(),list.y()+list.height()-24,list.width(),24),8);
        ui.popClip();
        float fieldReveal=UiMotion.clientPolicy()==UiMotion.Mode.FULL
                ?Math.max(0,Math.min(1,(Math.min(width/p.width(),height/(field.height()+20))-0.7f)/0.3f))*Math.min(1,progress*3):1;
        if(fieldReveal>0) {
            float fieldWidth=Math.min(field.width(),Math.max(0,width-20));
            float fieldX=p.x()+(p.width()-fieldWidth)/2;
            ui.gradient(fieldX,field.y(),fieldWidth,field.height(),Math.min(22,fieldWidth/2),
                    UiMotion.alpha(0xb326273c,fieldReveal),UiMotion.alpha(0xb30e0f1a,fieldReveal));
            ui.image(search,fieldX+12,field.y()+10,24,24,0,fieldReveal);
            String text=picker.query().isEmpty()?"Search "+subject+"...":picker.query();
            float textSpace=Math.max(0,fieldWidth-60);
            if(picker.query().isEmpty()) text=fit(ui,text,textSpace);
            else while(!text.isEmpty() && ui.textWidth(text,LABEL)>textSpace) text=text.substring(text.offsetByCodePoints(0,1));
            ui.text(text,fieldX+48,field.y()+29,LABEL,UiMotion.alpha(picker.query().isEmpty()?0x66ffffff:0xffffffff,fieldReveal));
        }
        if(picker.results().isEmpty()) {
            UiDialog.centeredText(ui,"No results found",p.x()+p.width()/2,p.y()+101,EMPTY,0xffffffff);
            UiDialog.centeredText(ui,"Try rewording it",p.x()+p.width()/2,p.y()+120,HINT,0xb3ffffff);
        }
        if(picker.maxScroll()>0) {
            float content=picker.results().size()*UiSearchPicker.ROW-4;
            float h=list.height()*list.height()/content;
            float y=list.y()+(list.height()-h)*picker.scrollOffset()/picker.maxScroll();
            ui.rect(p.x()+p.width()-3,y,2,h,1,0x80ffffff);
        }
        ui.popClip();
        } finally {ui.cornerSmoothing(smoothing);}
    }
    private static String fit(UiRenderer ui,String text,float max) {
        int end=text.length();
        if(ui.textWidth(text,LABEL)<=max) return text;
        while(end>0&&ui.textWidth(text.substring(0,end)+"…",LABEL)>max) end=text.offsetByCodePoints(end,-1);
        return text.substring(0,end)+"…";
    }
}
