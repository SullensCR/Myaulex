package myau.render.clickgui;

import java.util.List;
import myau.config.EntityTargets;
import myau.platform.Keyboard;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRect;
import myau.render.ui.UiSearchPicker;

/** Conditions use the shared picker; the name condition retains its text value editor. */
public final class EntityConditionsState {
    public enum Kind { NAME, OUTSIDE, ATTACKED, SAVE, CANCEL }
    public record Control(Kind kind,UiRect bounds) {}
    public record Layout(UiRect panel,UiRect name,List<Control> controls) {}
    public static final float WIDTH=UiSearchPicker.WIDTH,HEIGHT=UiSearchPicker.HEIGHT;
    private final String type;
    private String name;
    private boolean outside,attacked,nameEnabled,focusName;
    private final UiSearchPicker<Kind> picker;
    public EntityConditionsState(String type,EntityTargets.Condition condition) {
        this.type=type;name=condition.name();outside=condition.outside();attacked=condition.attacked();nameEnabled=!name.isBlank();
        picker=new UiSearchPicker<>(List.of(Kind.NAME,Kind.OUTSIDE,Kind.ATTACKED),
                kind->switch(kind) {case NAME->"Name contains";case OUTSIDE->"Associated name tag";default->"Attacked you";},
                kind->switch(kind) {case NAME->"user-round";case OUTSIDE->"eye";default->"swords";},true,
                kind->switch(kind) {case NAME->nameEnabled;case OUTSIDE->outside;default->attacked;},
                kind->{switch(kind) {case NAME->{nameEnabled=!nameEnabled;focusName=nameEnabled;}case OUTSIDE->outside=!outside;case ATTACKED->attacked=!attacked;default->{}}});
    }
    public UiSearchPicker<Kind> picker() {return picker;}
    public void frame(long now,UiMotion.Mode mode) {picker.frame(now,mode);}
    public String type() {return type;}
    public EntityTargets.Condition value() {return new EntityTargets.Condition(nameEnabled?name.strip():"",outside,attacked);}
    public boolean closed() {return picker.closed();}
    public boolean saved() {return picker.confirmed();}
    public boolean focusName() {return focusName;}
    public String name() {return name;}
    public boolean outside() {return outside;}
    public boolean attacked() {return attacked;}
    public Layout layout(float width,float height) {
        var l=picker.layout(width,height);
        UiRect field=new UiRect(l.panel().x()+10,l.panel().y()+Math.max(0,l.panel().height()-47),Math.max(0,l.panel().width()-20),Math.min(37,l.panel().height()));
        var controls=new java.util.ArrayList<Control>();
        for(int i=picker.first();i<picker.end();i++) controls.add(new Control(picker.results().get(i),picker.row(l,i)));
        return new Layout(l.panel(),field,List.copyOf(controls));
    }
    public void pointer(float width,float height,float x,float y) {if(!focusName) picker.pointer(picker.layout(width,height),x,y);}
    public void click(float width,float height,float x,float y,int button) {
        if(focusName) {if(!layout(width,height).name().contains(x,y)) focusName=false;return;}
        picker.click(picker.layout(width,height),x,y,button);
    }
    public void key(char character,int code) {
        if(!focusName) {picker.key(character,code);return;}
        if(code==Keyboard.KEY_ESCAPE||code==Keyboard.KEY_RETURN) {focusName=false;nameEnabled=!name.isBlank();return;}
        if(code==Keyboard.KEY_BACK) {if(!name.isEmpty()) name=name.substring(0,name.offsetByCodePoints(name.length(),-1));}
        else if(character!=0&&!Character.isISOControl(character)) paste(String.valueOf(character));
    }
    public void paste(String text) {
        if(!focusName) {picker.paste(text);return;}
        if(text==null) return;
        text.codePoints().filter(c->!Character.isISOControl(c)).limit(Math.max(0,32-name.codePointCount(0,name.length())))
                .forEach(c->name+=new String(Character.toChars(c)));
    }
}
