package myau.render.clickgui;

import myau.render.ui.UiTooltip;

import java.awt.image.BufferedImage;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import myau.property.Property;
import myau.property.RecommendedRange;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.ModeProperty;
import myau.property.properties.PercentProperty;
import myau.render.font.TextEngine;
import myau.render.ui.UiDialog;
import myau.render.ui.UiRect;
import myau.render.ui.UiRenderer;
import myau.render.ui.UiMotion;

/** Figma spacing study, drawn by the shared renderer rather than a flattened screen image. */
public final class ClickGuiScene {
    public static void warmupFonts(UiRenderer ui) {
        for (TextEngine.Style style : List.of(TITLE, BODY, SECTION, SECTION_BODY, VALUE, SUBTITLE, SMALL, SETTING_LABEL, BIND_LABEL))
            myau.render.ui.UiWarmup.font(ui, style);
    }
    private static final int WHITE = 0xffffffff, MUTED = 0xff9da2c5, ACCENT = 0xff9aa8ed;
    private static final TextEngine.Style TITLE = style(24, 700), BODY = style(20, 400),
            SECTION = style(20, 700), SECTION_BODY = style(20, 500), VALUE = style(16, 700), SUBTITLE = style(16, 400), SMALL = style(14, 500);
    private static final TextEngine.Style SETTING_LABEL = new TextEngine.Style("varela-round", 16, Map.of());
    private static final TextEngine.Style BIND_LABEL = new TextEngine.Style("nintendo-u", 14, Map.of());
    /** SN Pro capitals are 0.67 em tall, so their ink centre sits 0.335 em above the baseline. */
    private static final float CAP_CENTRE = .335f;
    private final myau.render.ui.UiTooltipGroup tooltip = new myau.render.ui.UiTooltipGroup();

    /** One shared dialog chrome and layout; every popup below draws through them. */
    private static final UiDialog.Surface DIALOG_SURFACE = UiDialog.DIALOG;
    private static final UiDialog.Surface DROPDOWN_SURFACE = UiDialog.POPUP;
    private static final UiDialog.Frame FRAME = UiDialog.Frame.PANEL;
    private ClickGuiState.Layout frame;
    private boolean tipAbove = true;
    public void clear() {tooltip.reset();entityTextures.clear();}
    private final BufferedImage cat = image("cat.png");
    private final BufferedImage check = image("check.png");
    private static final String[] CATEGORY_ICONS = {"swords", "footprints", "user-round", "eye", "wrench", "settings-2"};

    public ClickGuiState.Layout layout(UiRenderer ui, ClickGuiState state, float width, float height) {
        return state.layout(width, height, text -> ui.textWidth(text, BIND_LABEL));
    }

    public void render(UiRenderer ui, ClickGuiState state, ClickGuiState.Layout l, float mouseX, float mouseY, long now) {
        frame = l;
        state.pointer(l,mouseX,mouseY);
        UiRect p = l.panel();
        ui.beginLayer(0);
        ui.rect(0, 0, l.width(), l.height(), 0, 0x660c0d18);
        ui.shadow(p.x(), p.y(), p.width(), p.height() + 3, 20, 0, 20, 0, 0, 0x4d000000);
        ui.gradient(p.x(), p.y(), p.width(), p.height() + 3, 20, 0xff18192d, 0xff10101d);
        // The supplied 4x export includes shadow overflow outside its original 48 px slot.
        ui.image(cat, p.x() + 16 - 5.375f, p.y() + 16 - 2.75f, cat.getWidth() / 4f, cat.getHeight() / 4f, 0);
        ui.beginComposite(state.categoryAlpha());
        ui.pushRoundedClip(l.viewport().x(), l.viewport().y(), l.viewport().width(), l.viewport().height(), ClickGuiState.VIEWPORT_RADIUS);
        if (l.page() != null) {
            // Content-sized settings surface; it stays inside the viewport instead of filling the GUI.
            UiRect page = l.page();
            ui.rect(page.x(), page.y(), page.width(), page.height(), 7, 0xff21223d);
        }
        for (ClickGuiState.Card card : l.cards()) drawCard(ui,state,l,card);
        for (ClickGuiState.Group group : l.groups()) {
            if (group.section().title().isEmpty()) continue;
            UiRect card=l.cards().stream().filter(c->c.entry()==group.entry()).findFirst().orElseThrow().bounds();
            ui.pushClip(card.x(),card.y()+40,card.width(),Math.max(0,card.height()-40));
            UiRect r = group.bounds();
            ui.rect(r.x(), r.y(), r.width(), r.height(), ClickGuiState.GROUP_RADIUS, 0xff21223d);
            ui.border(r.x(), r.y(), r.width(), r.height(), ClickGuiState.GROUP_RADIUS, 1.5f, 0xff3c4064);
            ClickGuiState.Control header=l.controls().stream().filter(c->c.kind()==ClickGuiState.Kind.SECTION&&c.section()==group.section()).findFirst().orElse(null);
            if(header!=null) {
                UiRect content = ClickGuiState.sectionHeaderContentBounds(header.bounds());
                UiRect area = header.bounds();
                UiRect button = new UiRect(area.x(), area.y(), ClickGuiState.BRANCH_WIDTH, area.height());
                branchButton(ui, state, header, button, state.expanded(group.section()));
                ui.text(fit(ui, group.section().title(), SECTION, area.width() - 36),
                        area.x() + 34, content.y() + 16, SECTION, WHITE);
            }
            ui.popClip();
        }
        drawBranches(ui, state, l);
        for (ClickGuiState.Control c : l.controls()) {
            if(c.clip()!=null) ui.pushClip(c.clip().x(),c.clip().y(),c.clip().width(),c.clip().height());
            switch (c.kind()) {
                case PROPERTY -> drawProperty(ui,state,c);
                case BRANCH -> branchButton(ui,state,c,c.bounds(),state.branchExpanded(c.property()));
                case SLIDER -> drawSlider(ui,state,c);
                case BIND -> {
                    String label = state.bindLabel(c.entry().module());
                    UiRect r = c.bounds();
                    ui.rect(r.x(), r.y(), r.width(), r.height(), 8, 0xff171721);
                    feedback(ui,state,c,8);
                    ui.pushClip(r.x(),r.y(),r.width(),r.height());
                    label = fit(ui, label, BIND_LABEL, r.width() - 12);
                    ui.text(label,r.x()+(r.width()-ui.textWidth(label,BIND_LABEL))/2,r.y()+18,BIND_LABEL,WHITE);
                    ui.popClip();
                }
                case MORE -> {
                    float alpha=state.optionsButtonAlpha(c.entry());
                    if(alpha>0) {
                        ui.beginComposite(alpha);
                        UiRect r=c.bounds();ui.rect(r.x(),r.y(),r.width(),r.height(),8,0xff171721);feedback(ui,state,c,8);
                        for (int i=0;i<3;i++) ui.rect(r.x()+9+i*5,r.y()+11.5f,3,3,1.5f,WHITE);
                        ui.text("Options",r.x()+27,r.y()+18,SMALL,WHITE);
                        ui.endComposite();
                    }
                }
                case CLIENT -> drawClientCard(ui,state,c);
                case BACK -> drawBack(ui,state,c);
                default -> { }
            }
            if(c.clip()!=null) ui.popClip();
        }
        if (l.cards().isEmpty() && !state.clientCategory()) ui.text("No modules found", l.viewport().x() + 24, l.viewport().y() + 42, BODY, MUTED);
        if (state.clientCategory() && l.controls().stream().noneMatch(c -> c.kind() == ClickGuiState.Kind.CLIENT
                || c.kind() == ClickGuiState.Kind.PROPERTY)) ui.text(state.clientEmptyMessage(), l.viewport().x() + 24,
                        l.viewport().y() + (l.page()==null?42:74), BODY, MUTED);
        ui.popClip();
        ui.endComposite();
        ui.rect(p.x() + 379, l.viewport().y(), 5, l.viewport().height(), 2.5f, 0xff1b1b2a);
        if (l.contentHeight() > l.viewport().height()) {
            UiRect thumb = l.thumb();
            ui.rect(thumb.x(), thumb.y(), thumb.width(), thumb.height(), 2.5f, 0xff505381);
        }

        UiRect dock = l.dock();
        ui.shadow(dock.x(), dock.y(), dock.width(), dock.height(), 32, 0, 8, 0, 4, 0x50000000);
        ui.rect(dock.x(), dock.y(), dock.width(), dock.height(), 32, 0xff202037);
        for (int i = 0; i <= ClickGuiState.CLIENT_CATEGORY; i++) {
            float x = dock.x() + 8 + i * 56, y = dock.y() + 8;
            ClickGuiState.Control category=l.controls().stream().filter(c->c.kind()==ClickGuiState.Kind.CATEGORY && c.bounds().x()==x).findFirst().orElseThrow();
            float selected=state.selected("category:"+i,state.category()==i);
            ui.shadow(x,y,48,48,24,0,1.3f,0,3.8756f*(1-state.press(category)),UiMotion.alpha(0x60000000,.67f+.33f*state.hover(category)));
            ui.gradient(x,y,48,48,24,0xff414171,0xff414171);
            ui.gradient(x,y,48,48,24,UiMotion.alpha(0xff414171,selected),UiMotion.alpha(0xff7b7bd7,selected));
            feedback(ui,state,category,24);
            icon(ui, categoryIcon(i), x + 12, y + 12);
        }

        ui.beginLayer(1);
        // Only category icons get a tooltip; settings never do.
        Object owner=null;String label=null;float anchorX=0,anchorY=0;
        ClickGuiState.Control hover=state.options()!=null||state.dropdown()!=null
                ||state.entityTargetsDialog()!=null||state.entityTargetsFading()!=null
                ?null:state.hit(l,mouseX,mouseY);
        if(hover!=null && hover.kind()==ClickGuiState.Kind.CATEGORY) {
            owner=hover.identity();
            label=hover.index()==ClickGuiState.CLIENT_CATEGORY?"Client":ClickGuiState.label(myau.module.ModuleCategory.values()[hover.index()].name());
            anchorX=hover.bounds().x()+hover.bounds().width()/2;
            anchorY=dock.y()-4;
        }
        if(owner!=null) tooltip.label(owner,label,anchorX,anchorY,tipAbove);
        tooltip.update(now,state.motionMode());
        tooltip.draw(ui,l.width(),l.height());
        if(state.options()!=null) {
            state.options().measure(text -> ui.textWidth(text, VALUE));
            var buttonFont=UiDialog.font(UiDialog.BUTTON_TEXT.size()*UiDialog.referenceScale(l.width(),l.height()),400);
            state.options().measureButtons(text -> ui.textWidth(text,buttonFont));
            var appearance = state.optionsAppearance();
            state.options().present(l.width(),l.height(),appearance.scale());
            state.options().pointer(mouseX,mouseY);
            drawOptions(ui,state.options(),l,mouseX,mouseY,appearance);
        } else if(state.dropdown()!=null) {
            ui.beginComposite(state.popupAlpha());drawDropdown(ui,state,l,mouseX,mouseY);ui.endComposite();
        }
        EntityTargetsState dialog=state.entityTargetsDialog()!=null
                ?state.entityTargetsDialog():state.entityTargetsFading();
        if(dialog!=null) {
            boolean shown=state.entityTargetsDialog()!=null;
            if(shown) dialog.pointer(l.width(),l.height(),UiDialog.unscale(mouseX,l.width(),state.entityDialogScale()),UiDialog.unscale(mouseY,l.height(),state.entityDialogScale()));
            drawEntityTargets(ui,dialog,l,state.entityDialogAppearance(),shown);
        }
    }

    private final EntityPickerTextures entityTextures=new EntityPickerTextures();
    private final myau.render.ui.UiSearchPickerScene searchPickerScene=new myau.render.ui.UiSearchPickerScene();
    private BufferedImage pickerIcon(String name) {
        if(name.startsWith("module:")) name=moduleIcon(name.substring(7));
        return image("lucide/" + name + ".png");
    }
    private void drawEntityTargets(UiRenderer ui,EntityTargetsState dialog,ClickGuiState.Layout frame,UiDialog.Appearance appearance,boolean opening) {
        ui.beginLayer(2);
        UiDialog.backdrop(ui,frame.width(),frame.height(),appearance.alpha(),UiDialog.Overlay.DIM);
        ui.beginComposite(appearance.alpha(),appearance.scale());
        entityTextures.refresh(net.minecraft.client.Minecraft.getMinecraft());
        searchPickerScene.renderContent(ui,dialog.picker(),dialog.picker().layout(frame.width(),frame.height()),"entities",(key,x,y,w,h)->{
            if(key.startsWith("entity:")) entityTextures.draw(ui,key.substring(7),x,y,w,h);
            else ui.image(pickerIcon(key),x,y,w,h,0);
        },appearance.alpha(),opening);
        ui.endComposite();
        if(dialog.visibleConditions()!=null) {
            var conditions = dialog.conditionsAppearance().over(appearance);
            ui.beginLayer(3);
            UiDialog.backdrop(ui,frame.width(),frame.height(),conditions.alpha(),UiDialog.Overlay.DIM);
            ui.beginComposite(conditions.alpha(),conditions.scale());
            drawEntityConditions(ui,dialog.visibleConditions(),frame,conditions.alpha(),dialog.conditions()!=null);ui.endComposite();
        }
    }
    private void drawEntityConditions(UiRenderer ui,EntityConditionsState dialog,ClickGuiState.Layout frame,float progress,boolean opening) {
        ui.beginLayer(3);
        searchPickerScene.renderContent(ui,dialog.picker(),dialog.picker().layout(frame.width(),frame.height()),"conditions",(key,x,y,w,h)->ui.image(pickerIcon(key),x,y,w,h,0),progress,opening);
        if(dialog.focusName()) {
            UiRect field=dialog.layout(frame.width(),frame.height()).name();
            UiDialog.field(ui,field,true);
            ui.pushClip(field.x()+12,field.y(),field.width()-24,field.height());
            ui.text(fit(ui,dialog.name().isEmpty()?"Name contains…":dialog.name(),SUBTITLE,field.width()-24),field.x()+12,field.y()+25,SUBTITLE,WHITE);
            ui.popClip();
        }
    }

    private void drawOptions(UiRenderer ui, ModuleOptionsState options, ClickGuiState.Layout frame, float mx, float my,UiDialog.Appearance appearance) {
        ui.beginLayer(2);
        UiDialog.backdrop(ui,frame.width(),frame.height(),appearance.alpha(),UiDialog.Overlay.PANEL);
        ui.beginComposite(appearance.alpha(),appearance.scale());
        UiRect r = options.presented(false).panel();
        optionsSurface(ui, r, frame);
        float x=control(options,ModuleOptionsState.Kind.LOCK).bounds().x(),y=r.y();
        icon(ui, moduleIcon(options.module().getName()), x, y + 19);
        UiDialog.centeredText(ui, fit(ui, options.module().getName(), UiDialog.font(24,700), FRAME.contentWidth(r) - 64),
                r.x()+r.width()/2, y + FRAME.title(), UiDialog.font(24,700), WHITE);
        if (!options.module().sharedSettings().isEmpty()) {
            button(ui,options,control(options,ModuleOptionsState.Kind.OVERRIDES),"Client overrides ("+options.overrideCount()+")",false);
        }
        if(options.presented(false).controls().stream().anyMatch(c->c.kind()==ModuleOptionsState.Kind.MOVEMENT_CORRECTION))
            optionRow(ui,"Movement Correction",control(options,ModuleOptionsState.Kind.MOVEMENT_CORRECTION).bounds(),options.selection(ModuleOptionsState.Kind.MOVEMENT_CORRECTION,options.movementCorrection()),true);
        ui.rect(x,control(options,ModuleOptionsState.Kind.LOCK).bounds().y()-14,control(options,ModuleOptionsState.Kind.LOCK).bounds().width(),2, 1, 0x389aa8ed);
        optionRow(ui,"Lock module",control(options,ModuleOptionsState.Kind.LOCK).bounds(),options.selection(ModuleOptionsState.Kind.LOCK,options.locked()),true);
        ui.rect(x,Math.min(control(options,ModuleOptionsState.Kind.LINKING).bounds().y()-14,control(options,ModuleOptionsState.Kind.EDIT).bounds().y()-8),control(options,ModuleOptionsState.Kind.LINKING).bounds().width(),2, 1, 0x389aa8ed);
        optionRow(ui,"Module linking",control(options,ModuleOptionsState.Kind.LINKING).bounds(),options.selection(ModuleOptionsState.Kind.LINKING,!options.links().isEmpty()),true);
        button(ui, options, control(options, ModuleOptionsState.Kind.EDIT), "Edit", true);
        List<ModuleOptionsState.Chip> chips = options.linkChips();
        if (!chips.isEmpty()) {
            float top=chips.getFirst().bounds().y(),bottom=top;
            for (ModuleOptionsState.Chip chip : chips) bottom = Math.max(bottom, chip.bounds().y() + chip.bounds().height());
            ui.gradient(r.x()+(r.width()-326)/2,top,326,bottom-top+10, 8, 0xff3b3b57, 0xff303148);
            for (ModuleOptionsState.Chip chip : chips) {
                UiRect b = chip.bounds();
                ui.rect(b.x(), b.y(), b.width(), b.height(), 4, 0xff181825);
                ui.text(fit(ui, chip.module().getName(), VALUE, b.width() - 16), b.x() + 8, b.y() + 20, VALUE, WHITE);
            }
        }
        button(ui, options, control(options, ModuleOptionsState.Kind.CANCEL), "Cancel", false);
        button(ui, options, control(options, ModuleOptionsState.Kind.APPLY), "Apply", true);
        drawOptionFeedback(ui,options,options.presented(false));
        ui.endComposite();
        if(options.pickerVisible()) {
            var picker = options.pickerAppearance().over(appearance);
            ui.beginLayer(3);
            UiDialog.backdrop(ui,frame.width(),frame.height(),picker.alpha(),options.searchPickerVisible()?UiDialog.Overlay.DIM:UiDialog.Overlay.PANEL);
            ui.beginComposite(picker.alpha(),picker.scale());
            drawLinkPicker(ui,options,frame,mx,my,picker.alpha(),options.editing());ui.endComposite();
        }
    }

    private static ModuleOptionsState.Control control(ModuleOptionsState options, ModuleOptionsState.Kind kind) {
        return options.presented(false).controls().stream().filter(c -> c.kind() == kind).findFirst().orElseThrow();
    }

    private void drawPolicyPicker(UiRenderer ui, ModuleOptionsState options, ClickGuiState.Layout frame) {
        ui.beginLayer(3);
        var layout=options.presented(true);
        UiRect panel=layout.panel(), list=layout.list();
        optionsSurface(ui,panel,frame);
        float x=panel.x()+FRAME.padding(), y=panel.y();
        UiDialog.header(ui,FRAME,panel,"Client Overrides",TITLE,
                "Save stages edits; Apply commits them",SUBTITLE,WHITE,MUTED);
        ui.rect(list.x(),list.y(),list.width(),list.height(),8,0xff181825);
        ui.pushRoundedClip(list.x(),list.y(),list.width(),list.height(),8);
        for(var c:layout.controls()) if(c.kind()==ModuleOptionsState.Kind.INHERIT) {
            UiRect row=c.bounds();
            var setting=c.setting();
            ui.text(fit(ui,setting.label(),VALUE,302),list.x()+8,row.y()-6,VALUE,WHITE);
            button(ui,options,c,options.overridden(setting)?"Override":"Use Client settings",false);
            var value=layout.controls().stream().filter(control->control.kind()==ModuleOptionsState.Kind.VALUE
                    && control.setting()==setting).findFirst().orElseThrow();
            UiRect valueBounds=value.bounds();
            float availability=options.policyAvailability(setting);
            ui.rect(valueBounds.x(),valueBounds.y(),valueBounds.width(),valueBounds.height(),8,
                    mix(0xff20212b,0xff303148,availability));
            String text="Effective: "+policyValue(options.policyEffectiveValue(setting));
            if(!options.policyAvailable(setting)) text="Inactive; saved: "+policyValue(options.policySavedValue(setting));
            else if(options.overridden(setting)) text="Override value: "+policyValue(options.policySavedValue(setting));
            if(options.editingValue(setting)) {
                text=options.valueText()+"│";
                if(options.valueSelected() && !options.valueText().isEmpty())
                    ui.rect(valueBounds.x()+10,valueBounds.y()+4,Math.min(286,ui.textWidth(options.valueText(),VALUE)+4),24,4,0xff57588f);
                ui.border(valueBounds.x(),valueBounds.y(),valueBounds.width(),valueBounds.height(),8,1,ACCENT);
                String hint=options.valueError().isEmpty()?"Enter saves value; Escape discards":options.valueError();
                ui.text(fit(ui,hint,SMALL,286),valueBounds.x()+4,valueBounds.y()+44,SMALL,
                        options.valueError().isEmpty()?MUTED:0xffffb4b4);
            }
            int textTarget=options.overridden(setting)?WHITE:MUTED;
            ui.text(fit(ui,text,VALUE,286),valueBounds.x()+12,valueBounds.y()+22,VALUE,
                    mix(MUTED,textTarget,availability));
        }
        if(options.policySettings().isEmpty()) ui.text("No matching settings",list.x()+12,list.y()+28,VALUE,MUTED);
        drawOptionFeedback(ui,options,layout);
        ui.popClip();
        float content=options.policySettings().size()*options.policyRowHeight();
        if(content>list.height()) {
            float thumb=Math.max(24,list.height()*list.height()/content);
            float top=list.y()+(list.height()-thumb)*options.scroll()/(content-list.height());
            ui.rect(list.x()+list.width()-4,top,3,thumb,1.5f,ACCENT);
        }
        button(ui,options,layout.controls().stream().filter(c -> c.kind()==ModuleOptionsState.Kind.CANCEL).findFirst().orElseThrow(),"Cancel",false);
        button(ui,options,layout.controls().stream().filter(c -> c.kind()==ModuleOptionsState.Kind.SAVE).findFirst().orElseThrow(),"Save",true);
    }

    private static String policyValue(Object value) {
        return value instanceof Boolean enabled ? enabled?"On":"Off" : value.toString();
    }

    private void drawLinkPicker(UiRenderer ui,ModuleOptionsState options,ClickGuiState.Layout frame,float mx,float my,float progress,boolean opening) {
        if(!options.searchPickerVisible()) {drawPolicyPicker(ui,options,frame);return;}
        ui.beginLayer(3);
        if(options.policies()) searchPickerScene.renderContent(ui,options.policyPicker(),options.policyPicker().layout(frame.width(),frame.height()),"settings",(key,x,y,w,h)->ui.image(pickerIcon(key),x,y,w,h,0),progress,opening);
        else searchPickerScene.renderContent(ui,options.linkPicker(),options.linkPicker().layout(frame.width(),frame.height()),"modules",(key,x,y,w,h)->ui.image(pickerIcon(key),x,y,w,h,0),progress,opening);
    }

    private void optionsSurface(UiRenderer ui, UiRect r, ClickGuiState.Layout ignored) {
        UiDialog.surface(ui, r, DIALOG_SURFACE, UiDialog.Overlay.PANEL);
    }

    private void optionRow(UiRenderer ui, String label, UiRect row, float selected, boolean available) {
        ui.text(label,row.x(),row.y()+row.height()/2+7,BODY,available?WHITE:0x66ffffff);
        if (!available) ui.text("Soon",row.x()+258,row.y()+22,SMALL,0x66ffffff);
        checkbox(ui,row.x()+row.width()-20,row.y()+(row.height()-20)/2,selected,available);
    }

    private void checkbox(UiRenderer ui, float x, float y, float selected, boolean available) {
        ui.shadow(x, y, 20, 20, 4, 0, 1.8f, 0, 0, 0x66000000);
        ui.rect(x, y, 20, 20, 4, available ? 0xff29293c : 0xff191924);
        if(selected>0) ui.image(check,x+2.857f,y+2.714f,14.2857f,14.2857f,0,selected);
    }

    private static void button(UiRenderer ui, ModuleOptionsState options, ModuleOptionsState.Control c, String label, boolean primary) {
        UiDialog.footerButton(ui,c.bounds(),primary?UiDialog.PRIMARY:UiDialog.SECONDARY,label,UiDialog.font(UiDialog.BUTTON_TEXT.size()*c.bounds().height()/UiDialog.BUTTON_HEIGHT,400),
                options.buttonAvailability(c),options.buttonHover(c),options.buttonFocused(c));
    }

    private void drawCard(UiRenderer ui,ClickGuiState state,ClickGuiState.Layout layout,ClickGuiState.Card card) {
        UiRect r = card.bounds();
        if (card.expanded()) {
            ui.rect(r.x(), r.y(), r.width(), r.height(), 7, 0xff21223d);
            ui.rect(r.x(), r.y(), r.width(), 40, 7, 0xff2c2f62);
        } else ui.rect(r.x(), r.y(), r.width(), 40, 7, 0xff222445);
        float hover=0, press=0;
        for(ClickGuiState.Control c:layout.controls()) if(c.entry()==card.entry()&&c.kind()==ClickGuiState.Kind.MODULE) {
            hover=Math.max(hover,state.hover(c));
            press=Math.max(press,state.press(c));
        }
        feedback(ui,hover,press,new UiRect(r.x(),r.y(),r.width(),Math.min(40,r.height())),7);
        icon(ui, moduleIcon(card.entry().title()), r.x() + 8, r.y() + 8);
        boolean enabled = card.entry().module() == null || card.entry().module().isEnabled();
        float rejection=state.lockFlash(card.entry());
        boolean locked=card.entry().module()!=null && (card.entry().module().isLocked()||rejection>0);
        float titleWidth = layout.controls().stream().filter(c -> c.entry() == card.entry() && c.kind() == ClickGuiState.Kind.MODULE)
                .findFirst().map(c -> c.bounds().width() - 44).orElse(0f);
        String title = fit(ui, card.entry().title(), TITLE, Math.max(0, titleWidth));
        ui.text(title, r.x() + 40, r.y() + 28, TITLE, UiMotion.alpha(WHITE, state.expanded(card.entry()) ? 1 : .7f));
        if(locked && titleWidth > 90) ui.text("Locked",r.x()+40,r.y()+37,SMALL,mix(MUTED,WHITE,rejection));
        if (card.entry().module() != null)
            ui.rect(r.x()+1,r.y()+12,3,16,1.5f,UiMotion.alpha(ACCENT,state.selected(card.entry(),enabled)));
    }

    private static void drawClientCard(UiRenderer ui,ClickGuiState state,ClickGuiState.Control c) {
        UiRect r = c.bounds();
        ui.gradient(r.x(), r.y(), r.width(), r.height(), 7, 0xff3b3c5d, 0xff2f304d);
        ui.border(r.x(), r.y(), r.width(), r.height(), 7, 1, 0x1affffff);
        feedback(ui, state, c, 7);
        String pending=ClickGuiState.pending(c.section());
        ui.text(fit(ui, ClickGuiState.sectionTitle(c.section()), TITLE, r.width() - 88), r.x() + 16,
                r.y() + (pending.isEmpty()?40:28), TITLE, WHITE);
        if(!pending.isEmpty()) ui.text(pending,r.x()+16,r.y()+50,SMALL,0xffb9bfdc);
        float chevron = r.x() + r.width() - 30, middle = r.y() + r.height() / 2;
        ui.line(chevron - 4, middle - 5, chevron + 1, middle, 1.8f, MUTED);
        ui.line(chevron + 1, middle, chevron - 4, middle + 5, 1.8f, MUTED);
    }

    private static void drawBack(UiRenderer ui,ClickGuiState state,ClickGuiState.Control c) {
        UiRect r = c.bounds();
        ui.gradient(r.x(), r.y(), r.width(), r.height(), 8, 0xff3b3b57, 0xff303148);
        feedback(ui, state, c, 8);
        ui.line(r.x() + 24, r.y() + 11, r.x() + 19, r.y() + 15, 1.8f, WHITE);
        ui.line(r.x() + 19, r.y() + 15, r.x() + 24, r.y() + 19, 1.8f, WHITE);
        ui.text("Back", r.x() + 34, r.y() + 21, VALUE, WHITE);
    }

    private static void branchButton(UiRenderer ui, ClickGuiState state, ClickGuiState.Control control,
                                     UiRect r, boolean expanded) {
        ui.rect(r.x(), r.y(), r.width(), r.height(), 5, 0xff181934);
        feedback(ui, state, control, r, 5);
        float x = r.x() + r.width() / 2, y = r.y() + r.height() / 2;
        float progress = control.kind() == ClickGuiState.Kind.BRANCH ? state.branchProgress(control.property())
                : state.visual(control.section(), "disclosure", expanded ? 1 : 0, 150);
        double angle = progress * Math.PI / 2;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        ui.line(x - 2 * cos + 5 * sin, y - 2 * sin - 5 * cos, x + 3 * cos, y + 3 * sin, 2, 0xffb5bae7);
        ui.line(x + 3 * cos, y + 3 * sin, x - 2 * cos - 5 * sin, y - 2 * sin + 5 * cos, 2, 0xffb5bae7);
    }

    private static void drawBranches(UiRenderer ui, ClickGuiState state, ClickGuiState.Layout layout) {
        for (var child : layout.controls()) {
            if (child.kind() != ClickGuiState.Kind.PROPERTY || child.clip() == null || child.clip().empty()) continue;
            Property<?> parent = ClickGuiState.parent(child.section(), child.property());
            if (parent == null) continue;
            for (var owner : layout.controls()) {
                if (owner.kind() != ClickGuiState.Kind.PROPERTY || owner.property() != parent
                        || owner.entry() != child.entry() || owner.section() != child.section()) continue;
                var row = child.bounds();
                float x = owner.index() == ClickGuiState.HEADER_MODE
                        ? layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.SECTION
                                && c.entry() == child.entry() && c.section() == child.section())
                                .findFirst().map(c -> c.bounds().x() + ClickGuiState.BRANCH_WIDTH / 2).orElse(row.x() - 7)
                        : Math.min(row.x() - 1, owner.bounds().x() + (ClickGuiState.BRANCH_WIDTH + 2) / 2);
                float y = row.y() + Math.min(ClickGuiState.ROW_HEIGHT / 2, row.height() / 2);
                float top = owner.bounds().y() + owner.bounds().height();
                int color = mix(0xff3c4064, 0xff666ca1, state.settingHover(child, parent));
                var clip = child.clip();
                ui.pushClip(clip.x(), clip.y(), clip.width(), clip.height());
                ui.line(x, top, x, y, 1.5f, color);
                ui.line(x, y, row.x(), y, 1.5f, color);
                ui.popClip();
                break;
            }
        }
    }

    private static void drawProperty(UiRenderer ui,ClickGuiState state,ClickGuiState.Control c) {
        UiRect r = c.bounds();
        Property<?> property = c.property();
        boolean header = c.index() == ClickGuiState.HEADER_MODE;
        boolean enabled = c.enabled();
        float availability = state.settingAvailability(property);
        float hover = enabled ? state.settingHover(c, property) : 0;
        Property<?> parent = ClickGuiState.parent(c.section(), property);
        float inheritedHover = !enabled || parent == null ? 0 : state.settingHover(c, parent);
        boolean branch = ClickGuiState.hasChildren(c.section(), property);
        if (!header) {
            ui.rect(r.x(), r.y(), r.width(), r.height(), 6,
                    mix(0xff1c1d27, mix(0xff21223d, 0xff20214b, hover), availability));
            ui.border(r.x(), r.y(), r.width(), r.height(), 6, 1.5f,
                    mix(0xff393a46, mix(mix(0xff3c4064, 0xff505582, inheritedHover), 0xff9299de, hover), availability));
        }
        String value = value(property);
        float valueWidth = property instanceof BooleanProperty ? 20
                : Math.min(136, ui.textWidth(value, VALUE) + (property instanceof ModeProperty ? 38 : 24));
        float x = r.x() + r.width() - valueWidth - (header ? 0 : 7);
        float centre = r.y() + (header ? Math.min(16, r.height() / 2)
                : property instanceof RecommendedRange ? ClickGuiState.ROW_HEIGHT / 2 : r.height() / 2);
        if (!header) {
            float labelX = r.x() + (branch ? ClickGuiState.BRANCH_WIDTH + 7 : 8);
            ui.text(fit(ui, ClickGuiState.propertyLabel(property), SETTING_LABEL, Math.max(0, x - labelX - 8)),
                    labelX, centre + SETTING_LABEL.size() * CAP_CENTRE, SETTING_LABEL,
                    mix(0xff858695, UiMotion.alpha(WHITE, .8f + .2f * hover), availability));
        }
        if (property instanceof BooleanProperty b) {
            float y = centre - 10;
            if (enabled) ui.shadow(x,y,20,20,5.4f,0,2,0,2*(1-state.press(c)),UiMotion.alpha(0x88000000,.75f+.25f*state.hover(c)));
            ui.rect(x, y, 20, 20, 5.4f, mix(0xff292a34, 0xff181825, availability));
            if (enabled) feedback(ui,state,c,new UiRect(x,y,20,20),5);
            float checked=state.selected(b,b.getValue());
            if (checked>0) {
                int checkColor = mix(0xff999ba8, WHITE, availability);
                ui.line(x + 4.5f, y + 10, x + 8.5f, y + 14, 2.4f, UiMotion.alpha(checkColor,checked));
                ui.line(x + 8.5f, y + 14, x + 15.5f, y + 6, 2.4f, UiMotion.alpha(checkColor,checked));
            }
        } else {
            float boxHeight = Math.min(28, r.height() - 4), y = centre - boxHeight / 2;
            ui.rect(x,y,valueWidth,boxHeight,6,mix(0xff292a34,0xff181825,availability));
            if (enabled) feedback(ui,state,c,new UiRect(x,y,valueWidth,boxHeight),6);
            ui.text(fit(ui, value, VALUE, valueWidth - (property instanceof ModeProperty ? 28 : 16)), x + 12, centre + VALUE.size() * CAP_CENTRE, VALUE,
                    mix(0xff858695,WHITE,availability));
            if (property instanceof ModeProperty) {
                float middle = y + boxHeight / 2;
                ui.line(x + valueWidth - 15, middle - 3, x + valueWidth - 12, middle, 1.5f, MUTED);
                ui.line(x + valueWidth - 12, middle, x + valueWidth - 9, middle - 3, 1.5f, MUTED);
            }
        }
    }

    private static void drawSlider(UiRenderer ui,ClickGuiState state,ClickGuiState.Control c) {
        UiRect r = c.bounds();
        RecommendedRange range = (RecommendedRange) c.property();
        double min = range.getRecommendedMinimum(), max = range.getRecommendedMaximum();
        double fraction = max == min ? 0 : (((Number) c.property().getValue()).doubleValue() - min) / (max - min);
        float w = r.width() - 2 * ClickGuiState.SLIDER_INSET, x = r.x() + ClickGuiState.SLIDER_INSET, y = r.y() + 8;
        float knob = x + state.sliderPosition(c, (float) Math.max(0, Math.min(1, fraction))) * w;
        ui.gradient(x, y, w, 8, 4, 0xff13141c, 0xff0f1016);
        ui.horizontalGradient(x, y, knob - x, 8, 4, 0xff586bca, 0xff97a4e0);
        if (!(c.property() instanceof FloatProperty) && max > min && max - min <= 20) {
            for (int i = 0; i <= max - min; i++) ui.rect(x + w * i / (float) (max - min) - 1, y + 3, 2, 2, 1, 0x889aa8ed);
        }
        ui.shadow(knob-10,y-6,20,20,10,0,2,0,1-state.press(c),UiMotion.alpha(0x77000000,.72f+.28f*state.hover(c)));
        ui.gradient(knob-10,y-6,20,20,10,mix(0xff333e77,0xff20294f,state.press(c)),mix(0xff5f74dd,0xff4657a6,state.press(c)));
        ui.border(knob-10,y-6,20,20,10,2,mix(0xff8798e3,WHITE,state.hover(c)*.5f));
    }

    private static void drawDropdown(UiRenderer ui, ClickGuiState state, ClickGuiState.Layout l, float mx, float my) {
        UiRect r = state.dropdownBounds(l);
        UiDialog.surface(ui, r, DROPDOWN_SURFACE.withShadowOffset(4f));
        UiRect content = ClickGuiState.dropdownContentBounds(r);
        ui.pushClip(content.x(), content.y(), content.width(), content.height());
        ModeProperty property = state.dropdown();
        float position=state.dropdownPosition();
        for(int index=(int)Math.floor(position);index<Math.min(property.getModes().length,(int)Math.ceil(position)+7);index++) {
            float y=content.y()+(index-position)*ClickGuiState.DROPDOWN_ROW_HEIGHT;
            float selected=state.dropdownSelection(index);
            float hover=state.dropdownHover(index,content.contains(mx,my)
                    && new UiRect(content.x(),y,content.width(),ClickGuiState.DROPDOWN_ROW_HEIGHT).contains(mx,my));
            float rowHeight = ClickGuiState.DROPDOWN_ROW_HEIGHT - ClickGuiState.DROPDOWN_ROW_GAP;
            ui.rect(content.x(),y,content.width(),rowHeight,5,UiMotion.alpha(0xff414165,hover));
            ui.rect(content.x(),y,content.width(),rowHeight,5,UiMotion.alpha(0xff57588f,selected));
            ui.text(fit(ui, modeLabel(property, index), VALUE, r.width() - 40), r.x() + 12, y + 20, VALUE, WHITE);
            if(selected>0) {
                ui.line(r.x()+r.width()-23,y+15,r.x()+r.width()-19,y+19,2,UiMotion.alpha(WHITE,selected));
                ui.line(r.x()+r.width()-19,y+19,r.x()+r.width()-12,y+10,2,UiMotion.alpha(WHITE,selected));
            }
        }
        ui.popClip();
        if (property.getModes().length > 7) {
            float thumb = content.height() * 7 / property.getModes().length;
            float y = content.y() + (content.height() - thumb) * state.dropdownPosition() / (property.getModes().length - 7);
            ui.rect(r.x() + r.width() - 4, y, 2, Math.max(1, thumb), 1, ACCENT);
        }
    }

    private static void feedback(UiRenderer ui,ClickGuiState state,ClickGuiState.Control c,float radius) {
        feedback(ui,state,c,c.bounds(),radius);
    }
    private static void feedback(UiRenderer ui,ClickGuiState state,ClickGuiState.Control c,UiRect r,float radius) {
        feedback(ui,state.hover(c),state.press(c),r,radius);
    }
    private static void feedback(UiRenderer ui,float hover,float press,UiRect r,float radius) {
        ui.rect(r.x(),r.y(),r.width(),r.height(),radius,UiMotion.alpha(0x12ffffff,hover));
        ui.border(r.x(),r.y(),r.width(),r.height(),radius,1,UiMotion.alpha(0x559aa8ed,hover));
        ui.rect(r.x(),r.y(),r.width(),r.height(),radius,UiMotion.alpha(0x33000000,press));
    }
    private static void drawOptionFeedback(UiRenderer ui,ModuleOptionsState state,ModuleOptionsState.Layout layout) {
        for(ModuleOptionsState.Control c:layout.controls()) {
            if(c.kind()==ModuleOptionsState.Kind.CHOICE || !state.enabled(c) || switch(c.kind()) {
                case OVERRIDES,EDIT,CANCEL,APPLY,SAVE,INHERIT -> true;
                default -> false;
            }) continue;
            UiRect r=c.bounds();
            if(c.kind()==ModuleOptionsState.Kind.LOCK || c.kind()==ModuleOptionsState.Kind.LINKING)
                r=new UiRect(r.x()-6,r.y()-2,r.width()+12,r.height()+4);
            // Hug whatever the control actually draws: pill buttons use their half-height,
            // rows and boxed fields keep their 8 px rounding.
            boolean boxed=c.kind()==ModuleOptionsState.Kind.VALUE||c.kind()==ModuleOptionsState.Kind.LOCK
                    ||c.kind()==ModuleOptionsState.Kind.LINKING
                    ||c.kind()==ModuleOptionsState.Kind.SEARCH&&state.policies();
            float radius=boxed?8:r.height()/2;
            UiDialog.highlight(ui,r,radius,state.hover(c));
            ui.rect(r.x(),r.y(),r.width(),r.height(),radius,UiMotion.alpha(0x22000000,state.press(c)));
        }
    }
    private static int mix(int a,int b,float p) {
        int result=0;for(int shift:new int[]{0,8,16,24}) result|=Math.round(((a>>>shift)&255)*(1-p)+((b>>>shift)&255)*p)<<shift;
        return result;
    }
    private void icon(UiRenderer ui, String name, float x, float y) {
        BufferedImage bitmap = image("lucide/" + name + ".png");
        ui.image(bitmap, x, y, 24, 24, 0);
    }

    static String categoryIcon(int index) { return CATEGORY_ICONS[index]; }

    static String moduleIcon(String name) {
        return switch (name) {
            case "AimAssist" -> "crosshair";
            case "AntiFireball" -> "shield";
            case "Aura" -> "swords";
            case "AutoClicker" -> "mouse-pointer-click";
            case "Backtrack" -> "timer-reset";
            case "Zoom" -> "zoom-in";
            case "Keep Sprint", "Flight" -> "wind";
            case "Sprint" -> "footprints";
            case "AutoTool" -> "pickaxe";
            case "InventoryMove" -> "rabbit";
            case "Scaffold", "FastPlace" -> "brick-wall";
            case "Velocity" -> "wind";
            case "Bridge Assist" -> "wrench";
            default -> "settings-2";
        };
    }

    private static void disclosure(UiRenderer ui,float x,float y,float expanded) { disclosure(ui, x, y, expanded, 24); }
    private static void disclosure(UiRenderer ui,float x,float y,float expanded,float size) {
        float inset = Math.round(size * 5 / 24), middle = y + size / 2;
        ui.rect(x, y, size, size, Math.round(size / 6), 0xff57588f);
        ui.line(x + inset, middle, x + size - inset, middle, 1.8f, WHITE);
        if(expanded<1) ui.line(x+size/2,y+inset,x+size/2,y+size-inset,1.8f,UiMotion.alpha(WHITE,1-expanded));
    }

    public static String value(Property<?> property) {
        if (property instanceof ModeProperty m) return modeLabel(m, m.getValue());
        if (property instanceof BooleanProperty b) return b.getValue() ? "On" : "Off";
        if (property instanceof FloatProperty) {
            String value = String.format(Locale.ROOT, "%.2f", property.getValue());
            return value.endsWith("0") ? value.substring(0, value.length() - 1) : value;
        }
        return property.getValue() + (property instanceof PercentProperty ? "%" : "");
    }

    private static String modeLabel(ModeProperty property, int index) {
        String label = property.getModeDisplayName(index);
        return label.equals(label.toUpperCase(Locale.ROOT)) ? ClickGuiState.label(label) : label;
    }

    private static String fit(UiRenderer ui, String text, TextEngine.Style style, float maxWidth) {
        if (ui.textWidth(text, style) <= maxWidth) return text;
        int end = text.length();
        while (end > 0 && ui.textWidth(text.substring(0, end) + "…", style) > maxWidth)
            end = text.offsetByCodePoints(end, -1);
        return text.substring(0, end) + "…";
    }

    private static TextEngine.Style style(float size, float weight) { return new TextEngine.Style("sn-pro", size, Map.of("wght", weight)); }

    private static BufferedImage image(String name) {
        return myau.render.ui.UiAssets.image("/assets/myau/clickgui/" + name);
    }
}
