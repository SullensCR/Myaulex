package myau.render.ui;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import myau.platform.Keyboard;

/** Shared picker input and layout; the owner supplies items and keeps its own draft. */
public final class UiSearchPicker<T> {
    public static final float WIDTH=361, HEIGHT=245, ROW=33;
    public record Layout(UiRect panel, UiRect search, UiRect list,float width,float height) {}
    private final List<T> items;
    private final Function<T,String> label, icon;
    private final Predicate<T> selected;
    private final Consumer<T> activate;
    private final boolean multiple;
    private final UiMotion motion=new UiMotion();
    private Consumer<T> secondary;
    public void secondary(Consumer<T> action) {secondary=action;}
    public boolean hasSecondary(T item) {return secondary!=null&&selected(item);}
    private String query="";
    private List<T> results;
    private int cursor;
    private final UiScroll scroll=new UiScroll();
    private float offset,pointerOffset=Float.NaN;
    private T hovered;
    private float pointerX=Float.NaN,pointerY=Float.NaN;
    private boolean keyboard, changed, closed, confirmed;
    private long now;

    public UiSearchPicker(List<T> items, Function<T,String> label, Function<T,String> icon,
                          boolean multiple, Predicate<T> selected, Consumer<T> activate) {
        this.items=List.copyOf(items);this.label=label;this.icon=icon;this.multiple=multiple;
        this.selected=selected;this.activate=activate;results=this.items;motion.setMode(UiMotion.Mode.OFF);
    }
    public void frame(long now, UiMotion.Mode mode) {this.now=now;motion.setMode(mode);offset=scroll.value(maxScroll(),mode,now);}
    public Layout layout(float width,float height) {
        UiRect p=UiDialog.centered(width,height,WIDTH,HEIGHT);
        return new Layout(p,new UiRect(p.x()+5,p.y()+5,351,37),new UiRect(p.x()+5,p.y()+46,351,194),width,height);
    }
    public List<T> results() {return results;}
    public String query() {return query;}
    public String label(T item) {return label.apply(item);}
    public String icon(T item) {return icon.apply(item);}
    public boolean multiple() {return multiple;}
    public boolean selected(T item) {return selected.test(item);}
    public boolean anySelected() {return items.stream().anyMatch(selected);}
    public boolean closed() {return closed;}
    public boolean confirmed() {return confirmed;}
    public int first() {return Math.max(0,(int)Math.floor(offset/ROW));}
    public int end() {return Math.min(results.size(),(int)Math.ceil((offset+194)/ROW));}
    public float scrollOffset() {return offset;}
    public float maxScroll() {return Math.max(0,(results.size()-6)*ROW);}
    public int cursor() {return cursor;}
    public T current() {return results.isEmpty()?null:results.get(cursor);}
    public float visual(T item,String channel,float target) {return motion.value(List.of(item,channel),target,140,false,now);}
    public boolean highlighted(T item) {return keyboard?Objects.equals(current(),item):Objects.equals(hovered,item);}
    public UiRect row(Layout l,int index) {return new UiRect(l.list().x(),l.list().y()+index*ROW-offset,351,29);}
    public void pointer(Layout l,float x,float y) {
        boolean moved=x!=pointerX||y!=pointerY;
        if(!moved&&(keyboard||pointerOffset==offset)) return;
        pointerX=x;pointerY=y;pointerOffset=offset;keyboard=false;hovered=null;
        if(l.list().contains(x,y)) for(int i=first();i<end();i++) if(row(l,i).contains(x,y)) {hovered=results.get(i);break;}
    }
    public T hit(Layout l,float x,float y) {
        if(!l.list().contains(x,y)) return null;
        for(int i=first();i<end();i++) if(row(l,i).contains(x,y)) return results.get(i);
        return null;
    }
    public void click(Layout l,float x,float y,int button) {
        if(closed) return;
        T extra=hit(l,x,y);
        if(extra!=null&&hasSecondary(extra)&&(button==1||button==0&&x>=l.list().x()+l.list().width()-50&&x<l.list().x()+l.list().width()-27)) {secondary.accept(extra);return;}
        if(button!=0) return;
        if(!l.panel().contains(x,y)) {dismiss();return;}
        T item=hit(l,x,y);if(item!=null) choose(item);
    }
    public void choose(T item) {
        if(closed) return;
        cursor=results.indexOf(item);if(cursor<0) {cursor=0;return;}
        activate.accept(item);changed=true;
        if(!multiple) {confirmed=true;closed=true;}
    }
    public void dismiss() {confirmed=multiple&&(changed||anySelected());closed=true;}
    public void key(char character,int code) {
        if(closed) return;
        if(code==Keyboard.KEY_ESCAPE) {dismiss();return;}
        if(code==Keyboard.KEY_RIGHT&&current()!=null&&hasSecondary(current())) {secondary.accept(current());return;}
        if(code==Keyboard.KEY_UP||code==Keyboard.KEY_DOWN) {
            keyboard=true;
            if(!results.isEmpty()) cursor=Math.max(0,Math.min(results.size()-1,cursor+(code==Keyboard.KEY_UP?-1:1)));
            float target=scroll.target(maxScroll()),top=cursor*ROW,bottom=top+29;
            if(top<target) scroll.seek(top,maxScroll(),motion.mode(),now);
            else if(bottom>target+194) scroll.seek(bottom-194,maxScroll(),motion.mode(),now);
            offset=scroll.value(maxScroll(),motion.mode(),now);return;
        }
        if(code==Keyboard.KEY_RETURN||code==Keyboard.KEY_SPACE) {if(current()!=null) choose(current());return;}
        if(code==Keyboard.KEY_BACK) {
            if(!query.isEmpty()) {query=query.substring(0,query.offsetByCodePoints(query.length(),-1));filter();}
        } else if(character!=0&&!Character.isISOControl(character)) paste(String.valueOf(character));
    }
    public void paste(String text) {
        if(closed||text==null) return;
        text.codePoints().filter(c->!Character.isISOControl(c)).limit(Math.max(0,64-query.codePointCount(0,query.length())))
                .forEach(c->query+=new String(Character.toChars(c)));
        filter();
    }
    private void filter() {
        String match=query.strip().toLowerCase(Locale.ROOT);
        results=items.stream().filter(i->label(i).toLowerCase(Locale.ROOT).contains(match)).toList();
        cursor=0;scroll.snap(0,0);offset=0;hovered=null;keyboard=false;pointerX=pointerY=Float.NaN;
    }
    public void wheel(int direction) {
        scroll.move(direction*ROW,maxScroll(),motion.mode(),now);
        offset=scroll.value(maxScroll(),motion.mode(),now);
        int targetFirst=(int)(scroll.target(maxScroll())/ROW);
        cursor=Math.max(targetFirst,Math.min(cursor,Math.min(results.size()-1,targetFirst+5)));
        keyboard=false;hovered=null;pointerOffset=Float.NaN;

    }
}
