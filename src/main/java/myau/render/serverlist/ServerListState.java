package myau.render.serverlist;

import java.util.ArrayList;
import java.util.List;
import myau.network.server.ConnectionOptions;
import myau.render.ui.UiDialog;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRect;
import myau.render.ui.UiScroll;

/** Screen-owned geometry, popup and capture state. Connection/module data stays in its services. */
public final class ServerListState {
    public enum Modal { NONE, DETAILS, DELETE, VERSION, BRAND }
    public enum Action { ADD,JOIN,EDIT,REFRESH,DELETE,DIRECT,SINGLEPLAYER,SETTINGS,CONFIG,STATS,ACCOUNTS,CAT,EXIT,BACK,
        VERSION,BRAND,ANTIBOT,AUTOCONFIG,DEFAULTS,ANTICHEATS,AUTODETECT,SAVE,CANCEL,CONFIRM,CLOSE,INPUT,CHOICE,ANTICHEAT,SLIDER,PING,SCROLL }
    public record Control(Action action,int index,UiRect bounds,boolean enabled) {}
    public record Layout(float width,float height,float scale,UiRect viewport) {}
    public record VersionLayout(UiRect dialog,UiRect list,UiRect slider,int visibleRows) {}
    public static final List<Action> TOOLBAR=List.of(Action.ADD,Action.JOIN,Action.EDIT,Action.REFRESH,Action.DELETE,Action.DIRECT,
            Action.SINGLEPLAYER,Action.SETTINGS,Action.CONFIG,Action.STATS,Action.ACCOUNTS,Action.CAT,Action.EXIT);
    public final UiMotion motion=new UiMotion();
    public final List<Control> controls=new ArrayList<>();
    private final java.util.Map<Integer,Float> rowWidths=new java.util.HashMap<>();
    public Modal modal=Modal.NONE,selectorParent=Modal.NONE;
    /** Modal type currently fading out (shown while {@link #modal} is already {@link Modal#NONE}). */
    public Modal fading=Modal.NONE;
    public ConnectionOptions draft=ConnectionOptions.DEFAULT;
    public boolean useDefaults=true,direct,adding,anticheatPopup,draggingSlider,draggingScroll;
    public final List<String> anticheats=new ArrayList<>();
    public int selected=-1,selectorIndex,focus=-1,inputClick=-1;
    public float inputClickX;
    public float scroll;
    public float dialogScale=1;
    public final UiScroll smoothScroll=new UiScroll();
    public String error="";
    public UiRect dialog,slider;
    public ServerListState() { motion.reset("entry",0); }
    public Layout layout(int width,int height) {
        if(width<1||height<1)throw new IllegalArgumentException("Invalid viewport");
        float scale=myau.render.ui.UiDialog.referenceScale(width,height),w=width/scale,h=height/scale;
        // Keep scrolling and hit testing above the toolbar; rendering continues behind it.
        return new Layout(w,h,scale,new UiRect(24,62,w-208,Math.max(0,h-73-24-62)));
    }
    static final float ROW_STRIDE=58;
    public UiRect row(Layout l,int index) {
        float width=Math.min(l.viewport.width(),Math.max(250,rowWidths.getOrDefault(index,250f)));
        float x=Math.max(l.viewport.x(),Math.min(l.width/2-width/2,l.viewport.x()+l.viewport.width()-width));
        return new UiRect(x,70+index*ROW_STRIDE-scroll,width,54);
    }
    public UiRect row(Layout l,int index,float width) { rowWidths.put(index,width);return row(l,index); }
    public void trimRows(int count) { rowWidths.keySet().removeIf(index->index>=count); }
    public int rowAt(Layout l,float x,float y,int count) {
        if(!l.viewport.contains(x,y))return -1;
        int i=(int)Math.floor((y-70+scroll)/ROW_STRIDE);
        return i>=0&&i<count&&row(l,i).containsRounded(x,y,5)?i:-1;
    }
    public void scroll(Layout l,float amount,int count) { scroll=Math.max(0,Math.min(maxScroll(l,count),scroll+amount));smoothScroll.snap(scroll,maxScroll(l,count)); }
    public float maxScroll(Layout l,int count) { return Math.max(0,count*ROW_STRIDE-12-l.viewport.height()+16); }
    public void reveal(Layout l,int index,int count) {
        UiRect row=row(l,index);
        if(row.y()<l.viewport.y()+8)scroll(l,row.y()-l.viewport.y()-8,count);
        else if(row.y()+54>l.viewport.y()+l.viewport.height()-8)scroll(l,row.y()+54-l.viewport.y()-l.viewport.height()+8,count);
    }
    public Control hit(float x,float y) {
        for(int i=controls.size()-1;i>=0;i--){Control c=controls.get(i);if(c.enabled&&c.bounds.contains(x,y))return c;}
        return null;
    }
    public void add(Action a,int index,UiRect r,boolean enabled) { controls.add(new Control(a,index,r,enabled)); }
    public void open(Modal next) {
        if(next==Modal.NONE&&modal!=Modal.NONE) fading=modal; // start fading out the current modal
        else {
            if (modal != Modal.NONE || next != fading) UiDialog.resetAnimation(motion, "modal", false);
            fading = Modal.NONE;
        }
        modal=next;focus=-1;anticheatPopup=false;error="";releaseInput();motion.reset("selector",selectorIndex);
    }
    public float selectorPosition(long now) { return motion.value("selector",selectorIndex,140,true,now); }
    public VersionLayout versionLayout(Layout layout,int count) {
        if(count<1)throw new IllegalArgumentException("Empty selector");
        int rows=Math.min(count,Math.max(1,(int)((layout.height()-48-76)/22)));
        float width=Math.min(420,layout.width()-48),height=76+rows*22;
        UiRect dialog=new UiRect((layout.width()-width)/2,(layout.height()-height)/2,width,height);
        return new VersionLayout(dialog,new UiRect(dialog.x()+48,dialog.y()+34,width-60,rows*22),
                new UiRect(dialog.x()+23,dialog.y()+43,16,(rows-1)*22),rows);
    }
    /** The latency callout hugs its widest measured column instead of a fixed width. */
    public static float latencyWidth(float viewport,float content) {
        return Math.min(viewport-12,Math.max(60,content+2*myau.render.ui.UiTooltip.PAD_X));
    }
    public void releaseInput() { draggingSlider=false;draggingScroll=false;inputClick=-1; }
    public static int sliderIndex(float y,UiRect track,int count) {
        if(count<1)throw new IllegalArgumentException("Empty selector");
        return Math.round(Math.max(0,Math.min(1,(y-track.y())/Math.max(1,track.height())))*(count-1));
    }
}
