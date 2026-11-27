package myau.render.clickgui;

import java.util.ArrayList;
import java.util.List;
import myau.config.EntityTargets;
import myau.render.ui.UiDialog;
import myau.render.ui.UiRect;
import myau.render.ui.UiMotion;
import myau.render.ui.UiSearchPicker;

/** Entity-specific draft and condition editor around the shared picker. */
public final class EntityTargetsState {
    public enum Kind { SEARCH, ROW, CONDITIONS, SAVE, CANCEL }
    public record Control(Kind kind, UiRect bounds, String type) {}
    public record Layout(UiRect panel, UiRect search, UiRect list, List<Control> controls) {}
    public static final float WIDTH=UiSearchPicker.WIDTH, HEIGHT=UiSearchPicker.HEIGHT;
    public static final int VISIBLE_ROWS=6;
    private final EntityTargets source,draft;
    private final UiSearchPicker<String> picker;
    private EntityConditionsState conditions,conditionsFading;
    private final UiMotion motion=new UiMotion();
    private long now;
    public EntityConditionsState visibleConditions() {return conditions==null?conditionsFading:conditions;}
    public UiDialog.Appearance conditionsAppearance() {return UiDialog.animate(motion,"conditions",conditions!=null,now);}
    private boolean finished,saved;
    public EntityTargetsState(EntityTargets source) {
        this.source=source;draft=source.copy();motion.setMode(UiMotion.Mode.OFF);
        picker=new UiSearchPicker<>(EntityTargets.available(),EntityTargets::label,
                type->"entity:"+type,true,draft::selected,
                type->draft.select(type,!draft.selected(type)));
        picker.secondary(type->{conditions=new EntityConditionsState(type,draft.condition(type));UiDialog.resetAnimation(motion,"conditions",false);});
    }
    public UiSearchPicker<String> picker() {return picker;}
    public void frame(long now,UiMotion.Mode mode) {this.now=now;motion.setMode(mode);picker.frame(now,mode);if(conditions!=null) conditions.frame(now,mode);if(conditionsFading!=null&&conditionsAppearance().alpha()==0) conditionsFading=null;}
    public EntityTargets draft() {return draft;}
    public boolean finished() {return finished;}
    public boolean saved() {return saved;}
    public String query() {return picker.query();}
    public boolean searching() {return true;}
    public int scroll() {return picker.first();}
    public List<String> rows() {return picker.results();}
    public EntityConditionsState conditions() {return conditions;}
    public boolean selected(String type) {return draft.selected(type);}
    public boolean hasConditions(String type) {return draft.condition(type).enabled();}
    public Layout layout(float width,float height) {
        var l=picker.layout(width,height);List<Control> controls=new ArrayList<>();
        controls.add(new Control(Kind.SEARCH,l.search(),null));
        for(int i=picker.first();i<picker.end();i++) {
            String type=rows().get(i);UiRect row=picker.row(l,i);
            controls.add(new Control(Kind.ROW,row,type));
            if(selected(type)) controls.add(new Control(Kind.CONDITIONS,new UiRect(row.x()+row.width()-50,row.y(),23,row.height()),type));
        }
        return new Layout(l.panel(),l.search(),l.list(),List.copyOf(controls));
    }
    public void pointer(float width,float height,float x,float y) {
        if(conditions==null) picker.pointer(picker.layout(width,height),x,y);
        else conditions.pointer(width,height,x,y);
    }
    public void click(float width,float height,float x,float y,int button) {
        if(finished||conditionsFading!=null) return;
        if(conditions!=null) {conditions.click(width,height,x,y,button);finishConditions();return;}
        picker.click(picker.layout(width,height),x,y,button);finish();
    }
    public void wheel(float width,float height,float x,float y,int direction) {
        if(conditions==null&&picker.layout(width,height).list().contains(x,y)) picker.wheel(direction);
    }
    public void key(char character,int code) {
        if(finished||conditionsFading!=null) return;
        if(conditions!=null) {conditions.key(character,code);finishConditions();return;}
        picker.key(character,code);finish();
    }
    public void paste(String text) {if(conditions!=null) conditions.paste(text);else picker.paste(text);}
    private void finishConditions() {
        if(conditions.closed()) {if(conditions.saved()) draft.condition(conditions.type(),conditions.value());conditionsFading=conditions;conditions=null;conditionsAppearance();if(motion.mode()==UiMotion.Mode.OFF) conditionsFading=null;}
    }
    private void finish() {
        if(picker.closed()) {saved=picker.confirmed();if(saved) source.apply(draft);finished=true;}
    }
}
