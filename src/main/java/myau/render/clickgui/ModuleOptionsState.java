package myau.render.clickgui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import myau.Myau;
import myau.config.ClientSettings;
import myau.config.SettingOverrides;
import myau.config.SharedSetting;
import myau.module.Module;
import myau.module.ModuleManager;
import myau.platform.Keyboard;
import myau.property.properties.BooleanProperty;
import myau.render.ui.UiRect;
import myau.render.ui.UiDialog;
import myau.render.ui.UiMotion;
import myau.render.ui.UiSounds;
import java.util.function.Consumer;
import java.util.Objects;

/** More and its nested editors share drafts; only Apply changes saved module settings. */
public final class ModuleOptionsState {
    public enum Kind { LOCK, MOVEMENT_CORRECTION, LINKING, EDIT, CANCEL, APPLY, SEARCH, CHOICE, OVERRIDES, INHERIT, VALUE, SAVE }
    public record Control(Kind kind, UiRect bounds, Module module, SharedSetting<?> setting) {
        public Control(Kind kind, UiRect bounds, Module module) { this(kind, bounds, module, null); }
    }
    public record Layout(UiRect panel, UiRect list, List<Control> controls) {}
    /** A linked peer chip inside the linked-modules box, in panel space. */
    public record Chip(Module module, UiRect bounds) {}
    /** Measures chip labels so wrapping and the drawn popup agree. */
    public interface TextWidth { float of(String text); }
    private static final float LINK_BOX_WIDTH = 326, LINK_BOX_PADDING = 10,
            LINK_CHIP_HEIGHT = 28, LINK_CHIP_GAP = 8;

    private myau.render.ui.UiSearchPicker<Module> linkPicker;
    private myau.render.ui.UiSearchPicker<SharedSetting<?>> policyPicker;
    private SharedSetting<?> selectedPolicy;
    private myau.render.ui.UiSearchPicker.Layout searchLayout;
    public myau.render.ui.UiSearchPicker<Module> linkPicker() {return linkPicker;}
    public myau.render.ui.UiSearchPicker<SharedSetting<?>> policyPicker() {return policyPicker;}
    public boolean searchPickerVisible() {return !policies||selectedPolicy==null;}
    private final UiMotion motion=new UiMotion();
    private long now;
    private boolean pickerClosing,finished;
    private float parentScale=1,presentedWidth,presentedHeight,scrollTarget;
    private Layout presented,basePresented;
    private boolean presentedPicker;
    private Object hover,pressed,focus;
    private long keyReleaseAt=Long.MAX_VALUE;
    private Consumer<UiSounds.Cue> feedback=cue->{};
    private record Key(Object owner,String channel) {}
    private record PolicyKey(Kind kind, SharedSetting<?> setting) {}
    private record ModuleOptionKey(Kind kind,Module module) {}
    private record ButtonKey(boolean base, Object control) {}
    private ButtonKey buttonKey(Control c) {
        return new ButtonKey(basePresented!=null && basePresented.controls().stream().anyMatch(v->v==c),identity(c));
    }
    private boolean ownsButton(Control c) {
        return !finished && !pickerClosing && presented!=null && presented.controls().stream().anyMatch(v->v==c);
    }
    public float buttonHover(Control c) {
        return UiDialog.buttonHover(motion,buttonKey(c),ownsButton(c)&&enabled(c)&&Objects.equals(hover,identity(c)),now);
    }
    public float buttonAvailability(Control c) { return UiDialog.buttonAvailability(motion,buttonKey(c),enabled(c),now); }
    public boolean buttonFocused(Control c) { return ownsButton(c)&&Objects.equals(focus,identity(c)); }
    public void feedback(Consumer<UiSounds.Cue> feedback) {this.feedback=feedback;}
    public void frame(long now,UiMotion.Mode mode) {
        this.now=now;motion.setMode(mode);
        if(linkPicker!=null) linkPicker.frame(now,mode);
        if(policyPicker!=null) policyPicker.frame(now,mode);if(now>=keyReleaseAt) {pressed=null;keyReleaseAt=Long.MAX_VALUE;}
        if(pickerClosing && UiDialog.settled(motion,"picker",now)) {pickerClosing=false;policies=false;}
    }
    public void present(float width,float height,float parentScale) {
        clearUnavailableValue();
        this.parentScale=parentScale;presentedWidth=width;presentedHeight=height;
        basePresented=layout(width,height,false);presentedPicker=pickerVisible();presented=presentedPicker?layout(width,height,true):basePresented;
        if (focus != null && presented.controls().stream().noneMatch(c -> identity(c).equals(focus) && enabled(c))) focus=null;
    }
    public Layout presented(boolean picker) {return picker?presented:basePresented;}
    public boolean pickerVisible() {return editing||pickerClosing;}
    public UiDialog.Appearance pickerAppearance() {
        var picker = UiDialog.animate(motion, "picker", editing, now);
        if (searchPickerVisible()) return picker;
        return UiDialog.animate(motion, "policy-view", true, now).over(picker);
    }
    public float presentationScale() {
        return pickerVisible() ? parentScale * pickerAppearance().scale() : parentScale;
    }
    public void pointer(float x,float y) {
        x=UiDialog.unscale(x,presentedWidth,presentationScale());
        y=UiDialog.unscale(y,presentedHeight,presentationScale());
        if(editing&&searchPickerVisible()&&searchLayout!=null) {if(policies) policyPicker.pointer(searchLayout,x,y);else linkPicker.pointer(searchLayout,x,y);return;}
        hover=null;if(presented==null||pickerClosing||finished) return;
        for(Control c:presented.controls()) if(enabled(c) && c.bounds().contains(x,y)
                && (c.setting()==null && c.kind()!=Kind.CHOICE || presented.list().contains(x,y))) hover=identity(c);
    }
    private Object identity(Control c) {return c.setting()!=null?new PolicyKey(c.kind(),c.setting()):c.module()!=null?new ModuleOptionKey(c.kind(),c.module()):c.kind();}
    public float hover(Control c) {return motion.value(new Key(identity(c),"hover"),Objects.equals(hover,identity(c))||Objects.equals(focus,identity(c))?1:0,120,false,now);}
    public float press(Control c) {return motion.value(new Key(identity(c),"press"),Objects.equals(pressed,identity(c))?1:0,Objects.equals(pressed,identity(c))?60:100,false,now);}
    public float selection(Object key,boolean selected) {return motion.value(new Key(key,"selected"),selected?1:0,140,false,now);}
    public void releasePointer() {pressed=null;}
    private void closePicker() {
        editing=false;focus=null;pickerClosing=motion.mode()!=UiMotion.Mode.OFF;
        pickerAppearance();if(!pickerClosing) policies=false;
    }
    private final ModuleManager modules;
    private final Module module;
    private final ClientSettings client;
    private final BooleanProperty movementCorrection;
    private final List<Module> choices;
    private final Set<Module> links = new LinkedHashSet<>();
    private final Set<Module> editedLinks = new LinkedHashSet<>();
    private TextWidth textWidth = text -> text.length() * 8f;
    private TextWidth buttonTextWidth;
    private List<Chip> chips = List.of();
    private SettingOverrides overrides, editedOverrides;
    private boolean locked, editing, policies;
    private boolean correctionDraft;
    private float scroll;
    private float policyRowHeight=112;
    public float policyRowHeight() { return policyRowHeight; }

    public ModuleOptionsState(ModuleManager modules, Module module) {
        this(modules, module, Myau.ready() ? Myau.settings() : new ClientSettings());
    }

    public ModuleOptionsState(ModuleManager modules, Module module, ClientSettings client) {
        this(modules,module,client,null);
    }

    public ModuleOptionsState(ModuleManager modules, Module module, BooleanProperty movementCorrection) {
        this(modules,module,Myau.ready()?Myau.settings():new ClientSettings(),movementCorrection);
    }

    private ModuleOptionsState(ModuleManager modules, Module module, ClientSettings client,
                               BooleanProperty movementCorrection) {
        this.modules = modules;motion.setMode(UiMotion.Mode.OFF);motion.reset("scroll",0);
        this.module = module;this.client=Objects.requireNonNull(client);
        this.movementCorrection=movementCorrection;
        correctionDraft=movementCorrection!=null&&movementCorrection.getValue();
        overrides=module.sharedOverrides();editedOverrides=overrides.copy();
        locked = module.isLocked();
        links.addAll(modules.linkedModules(module));
        choices = modules.ordinaryModules().stream().filter(m -> m != module)
                .sorted(Comparator.comparing(Module::getName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    public Layout layout(float width, float height) { return layout(width, height, pickerVisible()); }

    /** Chip labels are measured with the renderer's font; the default keeps headless layouts stable. */
    public void measure(TextWidth textWidth) { this.textWidth = Objects.requireNonNull(textWidth); }

    public void measureButtons(TextWidth textWidth) { buttonTextWidth = Objects.requireNonNull(textWidth); }

    Layout layout(float width, float height, boolean picker) {
        if(picker&&searchPickerVisible()) {
            searchLayout=policies?policyPicker.layout(width,height):linkPicker.layout(width,height);
            var controls=new ArrayList<Control>();
            controls.add(new Control(Kind.SEARCH,searchLayout.search(),null));
            if(policies) {
                var rows=policyPicker.results();
                for(int i=policyPicker.first();i<policyPicker.end();i++)
                    controls.add(new Control(Kind.CHOICE,policyPicker.row(searchLayout,i),null,rows.get(i)));
            } else {
                var rows=linkPicker.results();
                for(int i=linkPicker.first();i<linkPicker.end();i++)
                    controls.add(new Control(Kind.CHOICE,linkPicker.row(searchLayout,i),rows.get(i)));
            }
            return new Layout(searchLayout.panel(),searchLayout.list(),List.copyOf(controls));
        }
        float buttonScale=UiDialog.referenceScale(width,height);
        var buttonFrame=UiDialog.Frame.PANEL.withButtonScale(buttonScale);
        float buttonHeight=buttonFrame.buttonHeight(),extra=Math.max(0,buttonHeight-40);
        TextWidth measureButton=buttonTextWidth==null?text->text.length()*5.5f*buttonScale:buttonTextWidth;
        policyRowHeight=112+extra;
        float cancelWidth=buttonFrame.buttonWidth(measureButton.of("Cancel"));
        float confirmWidth=buttonFrame.buttonWidth(measureButton.of(picker?"Save":"Apply"));
        float editWidth=buttonFrame.buttonWidth(measureButton.of("Edit"));
        float bodyWidth=picker?326:Math.max(326,editWidth+220);
        float widest=picker?buttonFrame.buttonWidth(measureButton.of("Use Client settings"))+16:
                module.sharedSettings().isEmpty()?0:buttonFrame.buttonWidth(measureButton.of("Client overrides ("+overrideCount()+")"));
        float panelWidth=Math.max(bodyWidth+34,Math.max(widest,cancelWidth+confirmWidth+buttonFrame.buttonGap())+34);
        float boxHeight = picker ? 0 : linkBoxHeight();
        float buttonsY = picker ? 343 : (boxHeight == 0 ? 286 : 274 + boxHeight + 12)+3*extra;
        float panelHeight = buttonsY+17+Math.max(40,buttonHeight);
        UiRect centered = UiDialog.centered(width,height,panelWidth,panelHeight);
        UiRect panel = centered;
        float x=picker?panel.x()+17:panel.x()+(panelWidth-bodyWidth)/2,y=panel.y();
        ArrayList<Control> controls = new ArrayList<>();
        UiRect list = new UiRect(panel.x()+17,y+129,panelWidth-34,198);
        if (picker) {

            float content=policySettings().size()*policyRowHeight;
            scrollTarget=Math.max(0,Math.min(scrollTarget,Math.max(0,content-list.height())));
            scroll=motion.value("scroll",scrollTarget,120,true,now);
            if (policies) {
                var settings=policySettings();
                for (int i=0;i<settings.size();i++) {
                    float rowY=list.y()+i*policyRowHeight-scroll;
                    if(rowY+104+extra<=list.y()||rowY>=list.y()+list.height()) continue;
                    var setting=settings.get(i);
                    float buttonWidth=buttonFrame.buttonWidth(measureButton.of(overridden(setting)?"Override":"Use Client settings"));
                    controls.add(new Control(Kind.INHERIT,new UiRect(list.x()+(list.width()-buttonWidth)/2,rowY+28+Math.max(0,(40-buttonHeight)/2),buttonWidth,buttonHeight),null,setting));
                    controls.add(new Control(Kind.VALUE,new UiRect(list.x()+8,rowY+72+extra,list.width()-16,32),null,setting));
                }
            }
        } else {
            chips = List.of();
            if(!module.sharedSettings().isEmpty()) {
                float buttonWidth=buttonFrame.buttonWidth(measureButton.of("Client overrides ("+overrideCount()+")"));
                controls.add(new Control(Kind.OVERRIDES,new UiRect(x+(bodyWidth-buttonWidth)/2,y+58+Math.max(0,(40-buttonHeight)/2),buttonWidth,buttonHeight),null));
            }
            if(movementCorrection!=null) controls.add(new Control(Kind.MOVEMENT_CORRECTION,new UiRect(x,y+116+extra,bodyWidth,32),module));
            controls.add(new Control(Kind.LOCK, new UiRect(x, y + 180+extra, bodyWidth, 32), null));
            controls.add(new Control(Kind.LINKING, new UiRect(x, y + 234+2*extra, bodyWidth, 32), null));
            controls.add(new Control(Kind.EDIT,new UiRect(x+bodyWidth-30-editWidth,y+234+2*extra+(32-buttonHeight)/2,editWidth,buttonHeight),null));
            if (boxHeight > 0) chips = linkChips(panel.x()+(panelWidth-326)/2,y+274+3*extra);
        }
        var footer = buttonFrame.footer(panel,
                measureButton.of("Cancel"),measureButton.of(picker ? "Save" : "Apply"));
        controls.add(new Control(Kind.CANCEL, footer.cancel(), null));
        controls.add(new Control(picker ? Kind.SAVE : Kind.APPLY, footer.primary(), null));
        for(Control c:controls) {
            motion.value(new Key(identity(c),"hover"),Objects.equals(hover,identity(c))?1:0,120,false,now);
            motion.value(new Key(identity(c),"press"),Objects.equals(pressed,identity(c))?1:0,Objects.equals(pressed,identity(c))?60:100,false,now);
        }
        return new Layout(panel,list,List.copyOf(controls));
    }

    /** The linked-modules box only exists once something is linked; its height follows the chips. */
    private float linkBoxHeight() {
        int rows = 0;
        float used = 0, available = LINK_BOX_WIDTH - 2 * LINK_BOX_PADDING;
        for (Module peer : sortedLinks()) {
            float width = chipWidth(peer);
            if (rows == 0 || used + width > available) {rows++; used = 0;}
            used += width + LINK_CHIP_GAP;
        }
        return rows == 0 ? 0 : 2 * LINK_BOX_PADDING + rows * LINK_CHIP_HEIGHT + (rows - 1) * LINK_CHIP_GAP;
    }

    private List<Chip> linkChips(float x, float boxY) {
        ArrayList<Chip> result = new ArrayList<>();
        float left = x + LINK_BOX_PADDING, right = x + LINK_BOX_WIDTH - LINK_BOX_PADDING;
        float chipX = left, chipY = boxY + LINK_BOX_PADDING;
        for (Module peer : sortedLinks()) {
            float width = chipWidth(peer);
            if (chipX > left && chipX + width > right) {chipX = left; chipY += LINK_CHIP_HEIGHT + LINK_CHIP_GAP;}
            result.add(new Chip(peer, new UiRect(chipX, chipY, width, LINK_CHIP_HEIGHT)));
            chipX += width + LINK_CHIP_GAP;
        }
        return List.copyOf(result);
    }

    private float chipWidth(Module peer) {
        return Math.min(LINK_BOX_WIDTH - 2 * LINK_BOX_PADDING, textWidth.of(peer.getName()) + 16);
    }

    private List<Module> sortedLinks() {
        return links.stream().sorted(Comparator.comparing(Module::getName)).toList();
    }

    /** Chips drawn by the parent popup; empty while nothing is linked. */
    public List<Chip> linkChips() { return chips; }

    private SharedSetting<?> valueEditing;
    private String valueText="",valueError="";
    private boolean replaceValue;

    public boolean enabled(Control c) {
        return c.kind()!=Kind.VALUE || overridden(c.setting()) && policyAvailable(c.setting())
                && c.setting().savedJson(client,editedOverrides).isJsonPrimitive();
    }

    private void clearUnavailableValue() {
        if(valueEditing!=null && (!overridden(valueEditing) || !policyAvailable(valueEditing))) cancelValueEdit();
    }

    private void cancelValueEdit() {
        valueEditing=null;valueText="";valueError="";replaceValue=false;pressed=null;
    }

    private boolean commitValue() {
        clearUnavailableValue();
        if(valueEditing==null) return true;
        try {
            var previous=valueEditing.savedJson(client,editedOverrides).getAsJsonPrimitive();
            com.google.gson.JsonElement value=previous.isString()?new com.google.gson.JsonPrimitive(valueText)
                    : com.google.gson.JsonParser.parseString(valueText);
            if(!value.isJsonPrimitive() || previous.isNumber() && !value.getAsJsonPrimitive().isNumber())
                throw new IllegalArgumentException("Enter a valid number before Save");
            editedOverrides.setJson(valueEditing,value);
            cancelValueEdit();return true;
        } catch(RuntimeException invalid) {
            valueError=invalid.getMessage()==null?"Invalid value; correct it before Save":invalid.getMessage();
            return false;
        }
    }

    private void editValue(SharedSetting<?> setting) {
        var value=setting.savedJson(client,editedOverrides).getAsJsonPrimitive();
        if(value.isBoolean()) {
            cancelValueEdit();editedOverrides.setJson(setting,new com.google.gson.JsonPrimitive(!value.getAsBoolean()));
        } else if(valueEditing!=setting) {
            cancelValueEdit();valueEditing=setting;valueText=value.getAsString();replaceValue=true;
        }
        focus=new PolicyKey(Kind.VALUE,setting);
    }

    public boolean editingValue(SharedSetting<?> setting) {return valueEditing==setting;}
    public String valueText() {return valueText;}
    public boolean valueSelected() {return replaceValue;}
    public String valueError() {return valueError;}

    /** Returns true only when the whole options popup closes. Every other click is consumed. */
    public boolean click(float width, float height, float x, float y, int button) {
        x=UiDialog.unscale(x,width,presentationScale());
        y=UiDialog.unscale(y,height,presentationScale());
        clearUnavailableValue();
        if(finished || pickerClosing || !presentedOwner()) return false;
        Layout layout=presented==null?layout(width,height):presented;
        if(editing&&searchPickerVisible()) {
            if(policies) policyPicker.click(searchLayout==null?policyPicker.layout(width,height):searchLayout,x,y,button);
            else linkPicker.click(searchLayout==null?linkPicker.layout(width,height):searchLayout,x,y,button);
            finishSearchPicker();return false;
        }
        if (!layout.panel().containsRounded(x, y, myau.render.ui.UiDialog.RADIUS)) return cancel();
        if (button != 0) return false;
        focus=null;
        // Later controls win overlaps, so the Edit button takes the linking row underneath it.
        List<Control> controls = layout.controls();
        for (int i = controls.size() - 1; i >= 0; i--) {
            Control c = controls.get(i);
            if (!enabled(c) || !c.bounds().contains(x, y)
                    || (c.kind()==Kind.CHOICE || c.setting()!=null) && !layout.list().containsRounded(x,y,8)) continue;
            pressed=identity(c);motion.reset(new Key(pressed,"press"),0);motion.value(new Key(pressed,"press"),1,60,false,now);
            switch (c.kind()) {
                case LOCK -> {locked=!locked;feedback.accept(locked?UiSounds.Cue.ON:UiSounds.Cue.OFF);}
                case MOVEMENT_CORRECTION -> {correctionDraft=!correctionDraft;feedback.accept(correctionDraft?UiSounds.Cue.ON:UiSounds.Cue.OFF);}
                case LINKING -> { if (links.isEmpty()) edit(false); else {links.clear();feedback.accept(UiSounds.Cue.OFF);} }
                case EDIT -> edit(false);
                case OVERRIDES -> edit(true);
                case SEARCH -> cancelValueEdit();
                case CHOICE -> { }
                case INHERIT -> {
                    cancelValueEdit();
                    if(overridden(c.setting())) editedOverrides.inherit(c.setting());
                    else copyClientValue(c.setting());
                    focus=null;feedback.accept(UiSounds.Cue.TAP);
                }
                case VALUE -> {editValue(c.setting());feedback.accept(UiSounds.Cue.TAP);}
                case CANCEL -> {cancelValueEdit();return cancel();}
                case SAVE -> {
                    if(!commitValue()) return false;
                    overrides=editedOverrides.copy();closePicker();feedback.accept(UiSounds.Cue.TAP);
                }
                case APPLY -> {
                    modules.setLinkedModules(module, links); module.setLocked(locked);module.setSharedOverrides(overrides);
                    if(movementCorrection!=null) movementCorrection.setValue(correctionDraft);
                    finished=true;feedback.accept(UiSounds.Cue.TAP);return true;
                }
            }
            return false;
        }
        return false;
    }

    private <T> void copyClientValue(SharedSetting<T> setting) {
        editedOverrides.set(setting,setting.savedValue(client,(SettingOverrides)null));
    }

    private void edit(boolean policyEditor) {
        cancelValueEdit();
        editedLinks.clear();editedLinks.addAll(links);editedOverrides=overrides.copy();policies=policyEditor;
        focus=null;editing = true;pickerClosing=false;
        selectedPolicy=null;
        UiDialog.resetAnimation(motion,"picker",false);pickerAppearance();feedback.accept(UiSounds.Cue.OPEN);
        if(policies) newPolicyPicker();
        else linkPicker=new myau.render.ui.UiSearchPicker<>(choices,Module::getName,m->"module:"+m.getName(),true,editedLinks::contains,m->{
            if(!editedLinks.add(m)) editedLinks.remove(m);
            feedback.accept(editedLinks.contains(m)?UiSounds.Cue.ON:UiSounds.Cue.OFF);
        });
        scroll=scrollTarget=0;motion.reset("scroll",0);
    }

    private void newPolicyPicker() {
        policyPicker=new myau.render.ui.UiSearchPicker<>(module.sharedSettings(),SharedSetting::label,s->"settings-2",false,s->false,s->{selectedPolicy=s;presented=null;focus=null;UiDialog.resetAnimation(motion,"policy-view",false);});
    }
    private void finishSearchPicker() {
        if(policies) {
            if(policyPicker.closed()&&selectedPolicy==null) closePicker();
        } else if(linkPicker.closed()) {
            if(linkPicker.confirmed()) {links.clear();links.addAll(editedLinks);}
            closePicker();
        }
    }

    private boolean cancel() {
        feedback.accept(UiSounds.Cue.CLOSE);
        if(valueEditing!=null) {cancelValueEdit();return false;}
        if(!editing) {finished=true;return true;}
        closePicker();return false;
    }

    private boolean presentedOwner() {return presented==null?motion.mode()==UiMotion.Mode.OFF:presentedPicker==pickerVisible();}
    public boolean key(char character, int code) {
        clearUnavailableValue();
        if(finished || pickerClosing) return false;
        if(editing&&searchPickerVisible()) {
            if(policies) policyPicker.key(character,code);else linkPicker.key(character,code);
            finishSearchPicker();return false;
        }
        if (code == Keyboard.KEY_ESCAPE) return cancel();
        if(!presentedOwner()) return false;
        if(valueEditing!=null) {
            if(code==Keyboard.KEY_TAB) {if(!commitValue()) return false;}
            else if(code==Keyboard.KEY_RETURN) {commitValue();return false;}
            else {
                if(code==Keyboard.KEY_A && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)||Keyboard.isKeyDown(Keyboard.KEY_RCONTROL))) replaceValue=true;
                else if(code==Keyboard.KEY_BACK) {
                    valueText=replaceValue?"":valueText.isEmpty()?"":valueText.substring(0,valueText.offsetByCodePoints(valueText.length(),-1));
                    replaceValue=false;valueError="";
                } else if(character!=0 && !Character.isISOControl(character)) {
                    if(replaceValue) {valueText="";replaceValue=false;}
                    if(valueText.codePointCount(0,valueText.length())<128) valueText+=character;
                    valueError="";
                }
                return false;
            }
        }
        if(code==Keyboard.KEY_TAB && presented!=null) {
            List<Control> available=presented.controls().stream().filter(this::enabled)
                    .filter(c->c.kind()!=Kind.CHOICE&&c.setting()==null||!c.bounds().intersect(presented.list()).empty()).toList();
            int index=-1;for(int i=0;i<available.size();i++) if(identity(available.get(i)).equals(focus)) index=i;
            boolean backwards=Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)||Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
            if(available.isEmpty()) return false;
            int next=index<0?(backwards?available.size()-1:0):Math.floorMod(index+(backwards?-1:1),available.size());
            focus=identity(available.get(next));return false;
        }
        if(focus!=null && presented!=null && (code==Keyboard.KEY_RETURN||code==Keyboard.KEY_SPACE)) {
            Control c=presented.controls().stream().filter(v->identity(v).equals(focus)&&enabled(v)).findFirst().orElse(null);
            if(c!=null) {
                UiRect r=c.kind()==Kind.CHOICE||c.setting()!=null?c.bounds().intersect(presented.list()):c.bounds();Object previous=focus;
                boolean close=click(0,0,r.x()+r.width()/2,r.y()+r.height()/2,0);
                if (c.kind()!=Kind.INHERIT) focus=previous;
                keyReleaseAt=now+60_000_000L;return close;
            }
        }
        return false;
    }

    public void pasteSearch(String text) {
        clearUnavailableValue();
        if(valueEditing!=null) {
            if(replaceValue) {valueText="";replaceValue=false;}
            text.codePoints().filter(c->!Character.isISOControl(c)).limit(Math.max(0,128-valueText.codePointCount(0,valueText.length())))
                    .forEach(c->valueText+=new String(Character.toChars(c)));
            valueError="";return;
        }
        if(editing&&searchPickerVisible()) {if(policies) policyPicker.paste(text);else linkPicker.paste(text);return;}

    }

    public void wheel(float width, float height, float x, float y, int direction) {
        x=UiDialog.unscale(x,width,presentationScale());
        y=UiDialog.unscale(y,height,presentationScale());
        if(finished || pickerClosing) return;
        Layout layout=presented==null?layout(width,height):presented;
        if(editing&&searchPickerVisible()) {if(layout.list().contains(x,y)) {if(policies) policyPicker.wheel(direction);else linkPicker.wheel(direction);}return;}
        float content=policySettings().size()*policyRowHeight;
        if (editing && layout.list().containsRounded(x, y, 8)) {
            cancelValueEdit();
            scrollTarget=Math.max(0,Math.min(Math.max(0,content-layout.list().height()),scrollTarget+direction*36));
            scroll=motion.value("scroll",scrollTarget,120,true,now);
        }
    }

    private List<Module> filteredChoices() {return linkPicker==null?choices:linkPicker.results();}
    public List<SharedSetting<?>> policySettings() {return selectedPolicy==null?module.sharedSettings():List.of(selectedPolicy);}
    public boolean policies() { return policies; }
    public boolean overridden(SharedSetting<?> setting) { return editedOverrides.has(setting); }
    public boolean policyAvailable(SharedSetting<?> setting) { return setting.available(client,editedOverrides); }
    public float policyAvailability(SharedSetting<?> setting) {
        return motion.availability(new Key(new PolicyKey(Kind.VALUE, setting), "availability"),
                policyAvailable(setting), now);
    }
    public Object policySavedValue(SharedSetting<?> setting) { return setting.savedValue(client,editedOverrides); }
    public Object policyEffectiveValue(SharedSetting<?> setting) { return setting.effective(client,editedOverrides); }
    public int overrideCount() { return (int)module.sharedSettings().stream().filter(overrides::has).count(); }
    public Module module() { return module; }
    public boolean locked() { return locked; }
    public boolean movementCorrection() { return correctionDraft; }
    public boolean editing() { return editing; }
    public boolean searching() { return editing&&searchPickerVisible()||valueEditing!=null; }
    public String query() { return policies?(policyPicker==null?"":policyPicker.query()):(linkPicker==null?"":linkPicker.query()); }
    public float scroll() { return scroll; }
    public int choiceCount() { return filteredChoices().size(); }
    public Set<Module> links() { return Set.copyOf(links); }
    public boolean selected(Module choice) { return editedLinks.contains(choice); }
}
