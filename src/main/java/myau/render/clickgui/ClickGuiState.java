package myau.render.clickgui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import myau.module.Module;
import myau.module.ModuleManager;
import myau.module.ModuleCategory;
import myau.property.Property;
import myau.property.PropertyManager;
import myau.property.RecommendedRange;
import myau.property.properties.BooleanProperty;
import myau.property.properties.EntityTargetsProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.ModeProperty;
import myau.platform.Keyboard;
import myau.render.ui.UiRect;
import myau.render.ui.UiMotion;
import myau.render.ui.UiSounds;
import java.util.function.Consumer;
import myau.render.ui.UiDialog;
import java.util.Objects;

/** Screen-owned layout and input. Persistent changes use the ordinary property/module APIs. */
public final class ClickGuiState {
    public static final float VIEWPORT_RADIUS = 8;
    static final float CLIENT_CARD_HEIGHT = 64;
    /** Dock slot after every module category; it selects the Client settings pages. */
    public static final int CLIENT_CATEGORY = ModuleCategory.values().length;
    static final float DROPDOWN_INSET = 4, DROPDOWN_ROW_HEIGHT = 32, DROPDOWN_ROW_GAP = 4;
    static final float SECTION_HEADER_INSET = 4;
    /** Compact settings sections: wider than the rows' text column, shorter headers and tighter gaps. */
    static final float GROUP_INSET = 8, GROUP_PADDING = 8, GROUP_RADIUS = 6;
    static final float HEADER_HEIGHT = 28, ROW_GAP = 6, SECTION_GAP = 8, CONTENT_TOP = 52;
    /** Module cards keep their bind and options buttons inside this padding on the right. */
    static final float CARD_PADDING = 7;
    /**
     * Shared setting-row rules for module cards and Client pages: rows start at
     * {@link #ROW_INSET} from the card or viewport edge, labels begin where a
     * slider track begins, and slider rows are tall enough for the knob to clear
     * the value indicator above it.
     */
    static final float ROW_HEIGHT = 42, SLIDER_ROW_HEIGHT = 70, ROW_INSET = 16;
    static final float SLIDER_OFFSET = 40, SLIDER_HEIGHT = 22, SLIDER_INSET = 17;
    /** Client page rows start well below the Back control so navigation and settings do not touch. */
    static final float CLIENT_ROW_TOP = 50;
    /** Client page surface: a thin margin inside the viewport, shared by the Back control's edge. */
    static final float PAGE_INSET = 4;
    public record Section(String title, List<Property<?>> properties) {}
    public record Entry(Module module, String title, List<Section> sections) {}
    public enum Kind { MODULE, SECTION, PROPERTY, BRANCH, SLIDER, BIND, MORE, CATEGORY, SEARCH, SCROLLBAR, CLIENT, BACK }
    public record Control(Kind kind, UiRect bounds, Entry entry, Section section, Property<?> property, int index,UiRect clip,boolean enabled) {
        public Control(Kind kind,UiRect bounds,Entry entry,Section section,Property<?> property,int index) {this(kind,bounds,entry,section,property,index,null,true);}
        public Object identity() {return new ControlKey(kind,entry,section,property,index);}
    }
    private record ControlKey(Kind kind,Entry entry,Section section,Property<?> property,int index) {}
    private record Track(Object owner,String channel) {}
    private record Choice(ModeProperty property,int index) {}
    public record Card(Entry entry, UiRect bounds, boolean expanded) {}
    public record Group(Entry entry, Section section, UiRect bounds, boolean expanded) {}
    public record Layout(float width, float height, UiRect panel, UiRect viewport, UiRect dock,
                         UiRect thumb, float contentHeight, List<Card> cards, List<Group> groups,
                         List<Control> controls, UiRect page) {}

    private final UiMotion motion=new UiMotion();
    private long now;
    private boolean started,closing,dropdownClosing,optionsClosing;
    private float scrollTarget;
    private Object sliderStart,pressed,hover,focus;
    private Layout presented;
    private long keyReleaseAt=Long.MAX_VALUE;
    private Entry blockedEntry;
    private long blockedUntil;
    private int targetCategory;
    private boolean categoryOut;
    private Consumer<UiSounds.Cue> feedback=cue->{};
    public void feedback(Consumer<UiSounds.Cue> feedback) {this.feedback=Objects.requireNonNull(feedback);}
    public void frame(long now,UiMotion.Mode mode) {
        this.now=now;motion.setMode(mode);
        if(now>=keyReleaseAt) {pressed=null;keyReleaseAt=Long.MAX_VALUE;}
        if(!started) {started=true;motion.reset("screen",0);}
        motion.value("screen",closing?0:1,closing?120:180,false,now);
        if(categoryOut && motion.value("category",0,80,false,now)==0) {
            category=targetCategory;clientPage=targetClientPage;categoryOut=false;resetScroll();motion.reset("category",0);
        }
        if(!categoryOut) motion.value("category",1,100,false,now);
        if(dropdownClosing && popupAlpha()==0) {dropdown=null;dropdownClosing=false;}
        if(options!=null) {
            options.frame(now,mode);
            if(optionsClosing && optionsAlpha()==0) {options=null;optionsClosing=false;}
        }
        if(entityTargets!=null) entityTargets.frame(now,mode);
        if(entityTargetsFading!=null) entityTargetsFading.frame(now,mode);
        if(entityTargetsFading!=null && myau.render.ui.UiDialog.settled(motion,"entity-dialog",now))
            entityTargetsFading=null;
    }
    public float opacity() {return motion.value("screen",closing?0:1,closing?120:180,false,now);}
    public float offset() {return motion.mode()==UiMotion.Mode.FULL?8*(1-opacity()):0;}
    public float categoryAlpha() {return motion.value("category",categoryOut?0:1,categoryOut?80:100,false,now);}
    public float popupAlpha() {return motion.value("dropdown",dropdownClosing?0:1,120,false,now);}
    public float optionsAlpha() {return optionsAppearance().alpha();}
    public UiDialog.Appearance optionsAppearance() {return UiDialog.animate(motion,"options",!optionsClosing,now);}
    public boolean closing() {return closing;}
    public void requestClose() {releaseInput();closing=true;motion.value("screen",0,120,false,now);}
    public boolean closeReady() {return closing && opacity()==0;}
    public void teardown() {
        if(!viewRemembered) {rememberView();viewRemembered=true;}
        releaseInput();closing=false;started=false;presented=null;blockedEntry=null;clientPage=-1;motion.clear();
    }

    /** Reopening returns to the dock category, opened cards and sections, Client page and scroll. */
    private void restoreView() {
        category = targetCategory = Math.max(0, Math.min(CLIENT_CATEGORY, memory.category()));
        for (Entry entry : entries)
            if (entry.module() != null && memory.expanded(entryKey(entry))) expanded.add(entry);
        for (Entry entry : entries) for (Section section : entry.sections())
            if (!section.title().isEmpty() && memory.sectionExpanded(entryKey(entry), section.title()))
                collapsed.remove(section);
        for (Entry entry : entries) for (Section section : entry.sections())
            for (Property<?> property : section.properties())
                if (memory.sectionExpanded(entryKey(entry), branchKey(section, property))) openBranches.add(property);
        if (category == CLIENT_CATEGORY) clientPage = Math.min(memory.clientPage(), clientEntry.sections().size() - 1);
        targetClientPage = clientPage;
        scroll = scrollTarget = Math.max(0, memory.scroll());
        motion.reset("scroll", scroll);
    }

    /** Snapshot of the current view; closing twice keeps the first snapshot instead of the reset view. */
    private void rememberView() {
        ArrayList<String> cards = new ArrayList<>();
        for (Entry entry : entries) if (entry.module() != null && expanded.contains(entry)) cards.add(entryKey(entry));
        ArrayList<String> sections = new ArrayList<>();
        for (Entry entry : entries) for (Section section : entry.sections())
            if (!section.title().isEmpty() && !collapsed.contains(section)) sections.add(ClickGuiMemory.sectionKey(entryKey(entry), section.title()));
        for (Entry entry : entries) for (Section section : entry.sections())
            for (Property<?> property : section.properties())
                if (openBranches.contains(property))
                    sections.add(ClickGuiMemory.sectionKey(entryKey(entry), branchKey(section, property)));
        memory.remember(targetCategory, targetCategory == CLIENT_CATEGORY ? targetClientPage : -1, cards, sections, scrollTarget);
    }

    private static String branchKey(Section section, Property<?> property) {
        return section.title() + '\u0000' + property.getName();
    }

    private static String entryKey(Entry entry) {return entry.module() == null ? "" : entry.module().getName();}
    public boolean expanded(Entry e) {return expanded.contains(e);}
    public boolean expanded(Section s) {return !collapsed.contains(s);}
    public float optionsButtonAlpha(Entry entry) {return visual(entry,"options-button",expanded.contains(entry)?1:0,150);}
    public void pointer(Layout l,float x,float y) {
        if(entityTargets!=null) {hover=null;entityTargets.pointer(l.width(),l.height(),x,y);return;}
        Control c=hit(l,x,y);hover=options!=null||dropdown!=null||closing?null:c==null?null:c.identity();
    }
    public float visual(Object owner,String channel,float target,long ms) {return motion.value(new Track(owner,channel),target,ms,false,now);}
    /** Screen-wide motion policy, so shared components resolve the same durations. */
    public UiMotion.Mode motionMode() {return motion.mode();}
    public float hover(Control c) {return visual(c.identity(),"hover",Objects.equals(hover,c.identity())||Objects.equals(focus,c.identity())?1:0,120);}
    float settingHover(Control c, Property<?> property) {
        boolean active = settingFocus(hover, c, property) || settingFocus(focus, c, property);
        return visual(new ControlKey(Kind.PROPERTY, c.entry(), c.section(), property, 0), "row-hover", active ? 1 : 0, 120);
    }

    public float settingAvailability(Property<?> property) {
        return motion.availability(new Track(property, "availability"), property.isEnabled(), now);
    }

    private static boolean settingFocus(Object key, Control row, Property<?> property) {
        return key instanceof ControlKey target && target.entry() == row.entry()
                && target.section() == row.section()
                && (target.kind() == Kind.SECTION ? sectionMode(row.section()) == property
                : target.property() == property
                && (target.kind() == Kind.PROPERTY || target.kind() == Kind.SLIDER || target.kind() == Kind.BRANCH));
    }

    public float press(Control c) {return visual(c.identity(),"press",Objects.equals(pressed,c.identity())?1:0,Objects.equals(pressed,c.identity())?60:100);}
    public float lockFlash(Entry entry) {return visual(entry,"locked",entry==blockedEntry&&now<blockedUntil?1:0,100);}
    public float selected(Object owner,boolean selected) {return visual(owner,"selected",selected?1:0,140);}
    float sliderPosition(Control c, float value) {return motion.value(new Track(c.identity(), "slider-position"), value, 100, true, now);}
    private void closeDropdown() {dropdownClosing=true;motion.value("dropdown",0,120,false,now);if(motion.mode()==UiMotion.Mode.OFF) {dropdown=null;dropdownClosing=false;}}
    private void closeOptions() {optionsClosing=true;optionsAlpha();if(motion.mode()==UiMotion.Mode.OFF) {options=null;optionsClosing=false;}}
    private void resetScroll() {scroll=scrollTarget=0;motion.reset("scroll",0);}
    private final ModuleManager modules;
    private final PropertyManager properties;
    private final ClickGuiMemory memory;
    private final List<Entry> entries;
    private final Entry clientEntry;
    private final Map<Entry,Float> collapseBases=new HashMap<>();
    private final Map<Module, Float> bindWidths = new HashMap<>();
    private ModuleOptionsState options;
    private EntityTargetsState entityTargets, entityTargetsFading;
    private final Set<Entry> expanded = new HashSet<>();
    private final Set<Section> collapsed = new HashSet<>();
    private int category;
    private int clientPage = -1;
    private int targetClientPage = -1;
    private boolean viewRemembered;
    private String query = "";
    private boolean searching;
    private float scroll, dragOffset;
    private Control capture;
    private Module binding;
    private ModeProperty dropdown;
    private UiRect dropdownAnchor;
    private int dropdownScroll;
    private int dropdownCursor;

    public ClickGuiState(ModuleManager modules, PropertyManager properties, List<Property<?>> clientSettings) {
        this(modules, properties, clientSettings, new ClickGuiMemory());
    }

    /** Reopens on the view held by {@code memory}; the default constructor starts on a fresh one. */
    public ClickGuiState(ModuleManager modules, PropertyManager properties, List<Property<?>> clientSettings,
                         ClickGuiMemory memory) {
        this.modules = modules;this.properties=properties;this.memory = Objects.requireNonNull(memory);motion.setMode(UiMotion.Mode.OFF);motion.reset("category",1);motion.reset("scroll",0);
        ArrayList<Entry> list = new ArrayList<>();
        for (Module module : modules.ordinaryModules()) {
            List<Property<?>> moduleProperties = properties.propertiesFor(module).stream()
                    .filter(property -> !property.getName().equals("movement-correction")).toList();
            Entry entry = new Entry(module, module.getName(), sections(module.getName(), moduleProperties));
            list.add(entry);
        }
        list.sort(Comparator.comparing(Entry::title, String.CASE_INSENSITIVE_ORDER));
        ArrayList<Section> clientSections=new ArrayList<>();
        for (myau.config.ClientSettings.Page page : myau.config.ClientSettings.Page.values())
            clientSections.add(new Section(page.title(), clientSettings.stream()
                    .filter(property -> !property.getName().equals("ui-sound-volume"))
                    .filter(property -> myau.config.ClientSettings.page(property) == page).toList()));
        clientEntry = new Entry(null, "Client", List.copyOf(clientSections));
        list.add(clientEntry);
        expanded.add(clientEntry);
        entries = List.copyOf(list);
        for (Entry entry : entries) for (Section section : entry.sections())
            if (!section.title().isEmpty()) collapsed.add(section);
        restoreView();
        for(Entry entry:entries) {motion.reset(new Track(entry,"expand"),expanded.contains(entry)?1:0);motion.reset(new Track(entry,"options-button"),expanded.contains(entry)?1:0);motion.reset(new Track(entry,"selected"),entry.module()==null||entry.module().isEnabled()?1:0);}

    }

    public static float fit(float width, float height) {
        return Math.max(.01f, Math.min(1, Math.min(Math.max(1, width - 24) / 400, Math.max(1, height - 24) / 725)));
    }

    /** Measure during the active renderer frame; input reuses the same physical-scale widths. */
    public Layout layout(float width, float height, ToDoubleFunction<String> measure) {
        for (Entry entry : entries) if (entry.module() != null && matches(entry)) {
            double measured = measure.applyAsDouble(bindLabel(entry.module()));
            if (!Double.isFinite(measured) || measured < 0) throw new IllegalArgumentException("Invalid bind label width");
            bindWidths.put(entry.module(), (float) Math.max(26, Math.min(110, Math.ceil(measured + 16))));
        }
        return layout(width, height);
    }

    public String bindLabel(Module module) {
        if (binding == module) return "Press a key…";
        int key = module.getKey();
        return key == 0 ? "Bind" : (key < 0 ? "M" + (key + 101) : Keyboard.getKeyName(key));
    }

    public Layout layout(float width, float height) {
        return clientCategory() ? layoutClient(width, height) : layoutModules(width, height);
    }

    static final float BRANCH_WIDTH = 28, TREE_INDENT = 22;
    private static final long BRANCH_DURATION = 150;
    static final int HEADER_MODE = -1;
    private final Set<Property<?>> openBranches = new HashSet<>();

    private void addSettingRows(List<Control> controls, Entry entry, Section section,
                                List<Property<?>> rows, float x, float y, float width) {
        for (Property<?> property : rows) {
            float indent = Math.min(6, depth(section, property)) * TREE_INDENT;
            float height = rowHeight(property);
            float reveal = rowReveal(section, property, entry == clientEntry);
            float extent = (height + ROW_GAP) * reveal;
            UiRect clip = reveal == 1 ? null : new UiRect(x, y, width, Math.min(height, extent));
            boolean enabled = reveal == 1;
            controls.add(new Control(Kind.PROPERTY, new UiRect(x + indent, y, width - indent, height),
                    entry, section, property, 0, clip, enabled));
            if (property instanceof RecommendedRange)
                controls.add(new Control(Kind.SLIDER, new UiRect(x + indent, y + SLIDER_OFFSET, width - indent, SLIDER_HEIGHT),
                        entry, section, property, 0, clip, enabled));
            if (hasChildren(section, property) && (entry != clientEntry || query.isEmpty()))
                controls.add(new Control(Kind.BRANCH, new UiRect(x + indent + 2, y + 2, BRANCH_WIDTH - 2, Math.min(height - 4, ROW_HEIGHT - 4)),
                        entry, section, property, 0, clip, enabled));
            y += extent;
        }
    }

    private Layout layoutModules(float width, float height) {
        float x = (width - 400) / 2, y = (height - 725) / 2 + offset();
        UiRect panel = new UiRect(x, y, 400, 645);
        UiRect viewport = new UiRect(x + 16, y + 80, 355, 549);
        float contentHeight = 0;
        for (Entry entry : entries) if (matches(entry)) contentHeight += cardHeight(entry) + 8;
        contentHeight = Math.max(0, contentHeight - 8);
        float maxScroll=Math.max(0,contentHeight-viewport.height());
        scrollTarget=Math.max(0,Math.min(scrollTarget,maxScroll));
        scroll=motion.value("scroll",scrollTarget,120,true,now);
        if(scroll>maxScroll) {scroll=maxScroll;motion.reset("scroll",scroll);}
        ArrayList<Card> cards = new ArrayList<>();
        ArrayList<Group> groups = new ArrayList<>();
        ArrayList<Control> controls = new ArrayList<>();
        float cy = viewport.y() - scroll;
        for (Entry entry : entries) {
            if (!matches(entry)) continue;
            float heightOfCard = cardHeight(entry);
            if (cy + heightOfCard > viewport.y() && cy < viewport.y() + viewport.height()) {
                cards.add(new Card(entry, new UiRect(viewport.x(), cy, 355, heightOfCard), heightOfCard>40.01f));
                if (entry.module() != null) {
                    float bindWidth = bindWidths.getOrDefault(entry.module(), 40f);
                    float bindX = viewport.x() + viewport.width() - CARD_PADDING - bindWidth;
                    float titleEnd = bindX - (expanded.contains(entry) ? 98 : 4);
                    controls.add(new Control(Kind.MODULE, new UiRect(viewport.x(), cy, Math.max(40, titleEnd - viewport.x()), 40), entry, null, null, 0));
                    controls.add(new Control(Kind.MORE, new UiRect(bindX - 94, cy + 7, 86, 26), entry, null, null, 0));
                    controls.add(new Control(Kind.BIND, new UiRect(bindX, cy + 7, bindWidth, 26), entry, null, null, 0));
                }
                if (heightOfCard>40.01f) {
                    float sy = cy + CONTENT_TOP;
                    for (Section section : entry.sections()) {
                        if (visible(section).isEmpty()) continue;
                        boolean boxed = !section.title().isEmpty();
                        float sh = sectionHeight(section);
                        UiRect group = new UiRect(viewport.x() + GROUP_INSET, sy, viewport.width() - 2 * GROUP_INSET, sh);
                        groups.add(new Group(entry, section, group, sh > collapsedSectionHeight() + .01f || !boxed));
                        ModeProperty mode = sectionMode(section);
                        if (boxed) {
                            float left = group.x() + GROUP_PADDING, top = sy + GROUP_PADDING;
                            float widthInside = group.width() - 2 * GROUP_PADDING;
                            controls.add(new Control(Kind.SECTION, new UiRect(left, top,
                                    widthInside - (mode == null ? 0 : 144), HEADER_HEIGHT), entry, section, null, 0));
                            if (mode != null)
                                controls.add(new Control(Kind.PROPERTY, new UiRect(left + widthInside - 136, top, 136, HEADER_HEIGHT),
                                        entry, section, mode, HEADER_MODE));
                        }
                        if (!boxed || sh > collapsedSectionHeight() + .01f) {
                            float py = sy + (boxed ? GROUP_PADDING * 2 + HEADER_HEIGHT + ROW_GAP : 0);
                            float px = viewport.x() + GROUP_INSET + GROUP_PADDING;
                            addSettingRows(controls, entry, section, settingRows(section, false), px, py,
                                    viewport.width() - 2 * (GROUP_INSET + GROUP_PADDING));
                        }
                        sy += sh + SECTION_GAP;
                    }
                }
            }
            cy += heightOfCard + 8;
        }
        return finish(width, height, panel, viewport, cards, groups, controls, contentHeight, null);
    }

    /** Client has no module cards: its sections are menu cards that each open their own settings page. */
    private Layout layoutClient(float width, float height) {
        float x = (width - 400) / 2, y = (height - 725) / 2 + offset();
        UiRect panel = new UiRect(x, y, 400, 645);
        UiRect viewport = new UiRect(x + 16, y + 80, 355, 549);
        ArrayList<Card> cards = new ArrayList<>();
        ArrayList<Group> groups = new ArrayList<>();
        ArrayList<Control> controls = new ArrayList<>();
        List<Section> sections = clientEntry.sections();
        Section page = clientPage >= 0 && clientPage < sections.size() ? sections.get(clientPage) : null;
        List<Property<?>> rows = page == null ? List.of() : settingRows(page, true);
        float contentHeight = 0;
        if (page != null) {
            for (Property<?> property : rows) contentHeight += (rowHeight(property) + ROW_GAP) * rowReveal(page, property, true);
            contentHeight = rows.isEmpty() ? 40 : Math.max(0, contentHeight - ROW_GAP);
        } else {
            for (Section section : sections) if (clientMatches(section)) contentHeight += CLIENT_CARD_HEIGHT + 8;
            contentHeight = Math.max(0, contentHeight - (contentHeight > 0 ? 8 : 0));
        }
        // Page rows start CLIENT_ROW_TOP below the viewport top so the pinned Back control stays
        // clear, and the surface adds GROUP_PADDING under the last row. The scroll extent must
        // cover both, or the trailing settings overflow the viewport without becoming scrollable.
        float scrollHeight = page != null ? contentHeight + CLIENT_ROW_TOP + GROUP_PADDING : contentHeight;
        float maxScroll = Math.max(0, scrollHeight - viewport.height());
        scrollTarget = Math.max(0, Math.min(scrollTarget, maxScroll));
        scroll = motion.value("scroll", scrollTarget, 120, true, now);
        if (scroll > maxScroll) {scroll = maxScroll;motion.reset("scroll", scroll);}
        UiRect pageBounds = null;
        if (page != null) {
            pageBounds = new UiRect(viewport.x() + PAGE_INSET, viewport.y() + CLIENT_ROW_TOP - GROUP_PADDING - scroll,
                    viewport.width() - 2 * PAGE_INSET, contentHeight + 2 * GROUP_PADDING);
            controls.add(new Control(Kind.BACK, new UiRect(pageBounds.x(), viewport.y(), 96, 30), null, null, null, 0));
            float rowX = viewport.x() + ROW_INSET, rowWidth = viewport.width() - 2 * ROW_INSET;
            float rowY = viewport.y() + CLIENT_ROW_TOP - scroll;
            addSettingRows(controls, clientEntry, page, rows, rowX, rowY, rowWidth);
        } else {
            float cardY = viewport.y() - scroll;
            for (int i = 0; i < sections.size(); i++) {
                Section section = sections.get(i);
                if (!clientMatches(section)) continue;
                if (cardY + CLIENT_CARD_HEIGHT > viewport.y() && cardY < viewport.y() + viewport.height())
                    controls.add(new Control(Kind.CLIENT, new UiRect(viewport.x(), cardY, viewport.width(), CLIENT_CARD_HEIGHT), null, section, null, i));
                cardY += CLIENT_CARD_HEIGHT + 8;
            }
        }
        return finish(width, height, panel, viewport, cards, groups, controls, scrollHeight, pageBounds);
    }

    private Layout finish(float width, float height, UiRect panel, UiRect viewport, List<Card> cards,
                          List<Group> groups, ArrayList<Control> controls, float contentHeight, UiRect page) {
        UiRect dock = new UiRect(panel.x() + 28, panel.y() + 661, 344, 64);
        for (int i = 0; i <= CLIENT_CATEGORY; i++) controls.add(new Control(Kind.CATEGORY,
                new UiRect(dock.x() + 8 + i * 56, dock.y() + 8, 48, 48), null, null, null, i));
        float thumbHeight = contentHeight <= viewport.height() ? viewport.height()
                : Math.max(38, viewport.height() * viewport.height() / contentHeight);
        float travel = viewport.height() - thumbHeight;
        float thumbY = viewport.y() + (travel == 0 ? 0 : travel * scroll / (contentHeight - viewport.height()));
        UiRect thumb = new UiRect(panel.x() + 379, thumbY, 5, thumbHeight);
        controls.add(new Control(Kind.SCROLLBAR, new UiRect(panel.x() + 374, viewport.y(), 15, viewport.height()), null, null, null, 0));
        boolean client = clientCategory();
        ArrayList<Control> clipped=new ArrayList<>();
        for(Control c:controls) {
            UiRect clip=null;boolean enabled=true;
            if(client) {
                if(c.kind()==Kind.CLIENT || c.kind()==Kind.BACK || c.kind()==Kind.PROPERTY || c.kind()==Kind.SLIDER || c.kind()==Kind.BRANCH) clip=viewport;
                // Page rows scroll beneath the pinned Back control; keep them out of its lead-in.
                if(page!=null && (c.kind()==Kind.PROPERTY || c.kind()==Kind.SLIDER || c.kind()==Kind.BRANCH))
                    clip=clip.intersect(new UiRect(viewport.x(),viewport.y()+CLIENT_ROW_TOP,viewport.width(),viewport.height()-CLIENT_ROW_TOP));
                if(c.property()!=null) enabled=c.property().isVisible();
            } else if(c.entry()!=null) {
                Card card=cards.stream().filter(v->v.entry()==c.entry()).findFirst().orElseThrow();
                clip=card.bounds().intersect(viewport);
                if(c.kind()==Kind.MORE) enabled=expanded.contains(c.entry()) && optionsButtonAlpha(c.entry())>0;
                if(c.kind()!=Kind.MODULE && c.kind()!=Kind.BIND && c.kind()!=Kind.MORE) {
                    clip=clip.intersect(new UiRect(card.bounds().x(),card.bounds().y()+40,card.bounds().width(),Math.max(0,card.bounds().height()-40)));
                    enabled=expanded.contains(c.entry());
                    if(c.section()!=null) {
                        Group g=groups.stream().filter(v->v.entry()==c.entry()&&v.section()==c.section()).findFirst().orElseThrow();
                        clip=clip.intersect(g.bounds());
                        if(c.property()!=null && c.index()!=HEADER_MODE && !c.section().title().isEmpty()) enabled &= !collapsed.contains(c.section());
                    }
                }
            }
            if(c.property()!=null) enabled &= c.property().isEnabled();
            if(c.clip()!=null) clip=clip==null?c.clip():clip.intersect(c.clip());
            Control value=new Control(c.kind(),c.bounds(),c.entry(),c.section(),c.property(),c.index(),clip,enabled&&c.enabled());
            clipped.add(value);
            motion.value(new Track(value.identity(),"hover"),Objects.equals(hover,value.identity())?1:0,120,false,now);
            motion.value(new Track(value.identity(),"press"),Objects.equals(pressed,value.identity())?1:0,Objects.equals(pressed,value.identity())?60:100,false,now);
        }
        if(capture!=null) capture=clipped.stream().filter(c->c.identity().equals(capture.identity())&&c.enabled()).findFirst().orElse(null);
        presented=new Layout(width,height,panel,viewport,dock,thumb,contentHeight,cards,groups,List.copyOf(clipped),page);
        return presented;
    }

    public String clientEmptyMessage() {
        if (clientPage < 0) return "No settings found";
        if (!query.isEmpty()) return "No settings match your search";
        String pending = myau.config.ClientSettings.Page.values()[clientPage].pending();
        return pending.isEmpty() ? "No settings on this page" : pending;
    }

    public static String pending(Section section) {
        return java.util.Arrays.stream(myau.config.ClientSettings.Page.values())
                .filter(page -> page.title().equals(section.title())).map(myau.config.ClientSettings.Page::pending)
                .findFirst().orElse("");
    }

    private boolean clientMatches(Section section) {
        if (query.isEmpty()) return true;
        String text = query.toLowerCase(Locale.ROOT);
        return sectionTitle(section).toLowerCase(Locale.ROOT).contains(text)
                || visible(section).stream().anyMatch(this::clientMatches);
    }

    private boolean clientMatches(Property<?> property) {
        if (query.isEmpty()) return true;
        String text = query.toLowerCase(Locale.ROOT);
        return propertyLabel(property).toLowerCase(Locale.ROOT).contains(text)
                || label(property.getName()).contains(text);
    }

    private boolean matches(Entry entry) {
        boolean categoryMatch = entry.module() != null && category < CLIENT_CATEGORY
                && entry.module().category() == ModuleCategory.values()[category];
        return categoryMatch && entry.title().toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
    }

    private float cardHeight(Entry entry) {
        float p=motion.value(new Track(entry,"expand"),expanded.contains(entry)?1:0,220,true,now);
        float full=expanded.contains(entry)?expandedHeight(entry):collapseBases.getOrDefault(entry,expandedHeight(entry));
        return 40+(full-40)*p;
    }
    private float expandedHeight(Entry entry) {
        float h=CONTENT_TOP;
        for(Section section:entry.sections()) if(!visible(section).isEmpty()) h+=sectionHeight(section)+SECTION_GAP;
        return h+4;
    }
    static float collapsedSectionHeight() { return GROUP_PADDING * 2 + HEADER_HEIGHT; }
    private float sectionHeight(Section section) {
        boolean boxed=!section.title().isEmpty();
        float h=boxed?GROUP_PADDING*2+HEADER_HEIGHT+ROW_GAP:0;
        for(Property<?> property:settingRows(section, false)) h+=(rowHeight(property)+ROW_GAP)*rowReveal(section,property,false);
        h=h-ROW_GAP+(boxed?GROUP_PADDING:0);
        if(!boxed) return h;
        float reveal=motion.value(new Track(section,"reveal"),collapsed.contains(section)?0:1,220,true,now);
        return collapsedSectionHeight()+(h-collapsedSectionHeight())*reveal;
    }

    private static ModeProperty sectionMode(Section section) {
        for (Property<?> property : section.properties()) {
            if (property instanceof ModeProperty mode && property.isVisible()
                    && property.getName().replace("-", "").equalsIgnoreCase(section.title().replace(" ", "")))
                return mode;
        }
        return null;
    }

    static Property<?> parent(Section section, Property<?> property) {
        Property<?> parent = property.getParent();
        return parent != null && section.properties().contains(parent) ? parent : null;
    }

    private static int depth(Section section, Property<?> property) {
        int depth = 0;
        while ((property = parent(section, property)) != null && ++depth < section.properties().size()) { }
        return depth;
    }

    static boolean hasChildren(Section section, Property<?> property) {
        return section.properties().stream().anyMatch(p -> p.getParent() == property && p.isVisible());
    }

    boolean branchExpanded(Property<?> property) { return openBranches.contains(property); }

    float branchProgress(Property<?> property) {
        return motion.value(new Track(property,"branch"),branchExpanded(property)?1:0,BRANCH_DURATION,true,now);
    }

    private float rowReveal(Section section, Property<?> property, boolean searchClient) {
        float reveal = parent(section, property) == null ? 1 : availabilityProgress(section, property);
        if(searchClient && !query.isEmpty()) return reveal;
        ModeProperty header=sectionMode(section);
        for(Property<?> p=parent(section,property);p!=null;p=parent(section,p))
            if(p!=header) reveal*=branchProgress(p);
        return reveal;
    }

    private float availabilityProgress(Section section, Property<?> property) {
        return motion.value(new Track(property, "availability"), visible(section, property) ? 1 : 0,
                BRANCH_DURATION, true, now);
    }

    private static List<Property<?>> visible(Section section) {
        return section.properties().stream().filter(p -> visible(section, p)).toList();
    }

    private static boolean visible(Section section, Property<?> property) {
        for (int remaining = section.properties().size(); property != null && remaining-- > 0;
             property = parent(section, property))
            if (!property.isVisible()) return false;
        return property == null;
    }

    private List<Property<?>> settingRows(Section section, boolean searchClient) {
        List<Property<?>> visible = section.properties().stream().filter(p -> visible(section, p)
                || parent(section, p) != null && availabilityProgress(section, p) > 0).toList();
        ModeProperty header = sectionMode(section);
        boolean searching = searchClient && !query.isEmpty();
        Set<Property<?>> matches = new HashSet<>();
        if (searching) for (Property<?> property : visible) {
            if (!clientMatches(property)) continue;
            for (Property<?> ancestor = property; ancestor != null; ancestor = parent(section, ancestor))
                matches.add(ancestor);
        }
        List<Property<?>> rows = new ArrayList<>();
        appendSettings(section, visible, null, header, rows, searching, matches);
        return rows;
    }

    private void appendSettings(Section section, List<Property<?>> visible, Property<?> owner,
                                ModeProperty header, List<Property<?>> rows, boolean searching, Set<Property<?>> matches) {
        for (Property<?> property : visible) {
            if (parent(section, property) != owner || searching && !matches.contains(property)) continue;
            if (property != header) rows.add(property);
            if (property == header || branchProgress(property)>0 || openBranches.contains(property) || searching)
                appendSettings(section, visible, property, header, rows, searching, matches);
        }
    }

    private static float rowHeight(Property<?> property) {
        return property instanceof RecommendedRange ? SLIDER_ROW_HEIGHT
                : property instanceof BooleanProperty ? 34 : ROW_HEIGHT;
    }

    public Control hit(Layout layout, float x, float y) {
        for (int i = layout.controls().size() - 1; i >= 0; i--) {
            Control c = layout.controls().get(i);
            boolean clipped = c.clip() != null;
            if (c.enabled() && eligible(c) && (!clipped || !categoryOut && layout.viewport().containsRounded(x,y,VIEWPORT_RADIUS)) && (c.clip()==null||c.clip().contains(x,y)) && c.bounds().contains(x,y)) return c;
        }
        return null;
    }

    private boolean eligible(Control c) {
        if (c.property() != null) {
            if (!visible(c.section(), c.property())) return false;
            if (c.kind() == Kind.BRANCH && !hasChildren(c.section(), c.property())) return false;
            ModeProperty header = sectionMode(c.section());
            for (Property<?> p = parent(c.section(), c.property()); p != null; p = parent(c.section(), p))
                if (p != header && !openBranches.contains(p) && (c.entry() != clientEntry || query.isEmpty())) return false;
        }
        if (c.kind()==Kind.MORE) return expanded.contains(c.entry()) && optionsButtonAlpha(c.entry())>0;
        if (c.entry()==clientEntry || c.entry()==null || c.kind()==Kind.MODULE || c.kind()==Kind.BIND) return true;
        return expanded.contains(c.entry()) && (c.property()==null || c.index()==HEADER_MODE
                || c.section().title().isEmpty() || !collapsed.contains(c.section()));
    }
    public void click(Layout layout, float x, float y, int button) {
        if(closing || optionsClosing || dropdownClosing) return;
        if (entityTargets != null) {
            float scale=entityDialogScale();
            x=myau.render.ui.UiDialog.unscale(x,layout.width(),scale);
            y=myau.render.ui.UiDialog.unscale(y,layout.height(),scale);
            entityTargets.click(layout.width(), layout.height(), x, y, button);
            if (entityTargets.finished()) finishEntityTargets();
            return;
        }
        if (options != null) {
            if (options.click(layout.width(), layout.height(), x, y, button)) closeOptions();
            return;
        }
        if (binding != null) { binding.setKey(button - 100); binding = null;feedback.accept(UiSounds.Cue.TAP); return; }
        if (dropdown != null) {
            UiRect content = dropdownContentBounds(dropdownBounds(layout));
            boolean selected=content.contains(x,y);
            if (selected) {
                int index=(int)Math.floor(dropdownPosition()+(y-content.y())/DROPDOWN_ROW_HEIGHT);
                if (index < dropdown.getModes().length) dropdown.setValue(index);
            }
            closeDropdown();feedback.accept(selected?UiSounds.Cue.TAP:UiSounds.Cue.CLOSE);
            return;
        }
        Control c = hit(layout, x, y);focus=null;
        searching = c != null && c.kind() == Kind.SEARCH;
        if (c == null) return;
        // The card carries no expand button; right click on its title opens the settings.
        if (button == 1 && c.kind() == Kind.MODULE) { toggleExpanded(c.entry()); return; }
        if (button == 1 && (c.kind() == Kind.PROPERTY || c.kind() == Kind.BRANCH || c.kind() == Kind.SLIDER)
                && c.property() != null && hasChildren(c.section(), c.property())) {
            toggleBranch(c.property());
            return;
        }
        if (button != 0) return;
        pressed=c.identity();motion.reset(new Track(pressed,"press"),0);motion.value(new Track(pressed,"press"),1,60,false,now);
        switch (c.kind()) {
            case MODULE -> {
                Module module=c.entry().module();boolean before=module.isEnabled();module.toggle();
                if(before!=module.isEnabled()) feedback.accept(module.isEnabled()?UiSounds.Cue.ON:UiSounds.Cue.OFF);
                else {blockedEntry=c.entry();blockedUntil=now+220_000_000L;motion.reset(new Track(c.entry(),"locked"),1);}
            }
            case SECTION -> { if (!collapsed.add(c.section())) collapsed.remove(c.section());sectionHeight(c.section());feedback.accept(collapsed.contains(c.section())?UiSounds.Cue.CLOSE:UiSounds.Cue.OPEN); }
            case BRANCH -> toggleBranch(c.property());
            case PROPERTY -> {
                if (c.property() instanceof EntityTargetsProperty targets) {
                    releaseInput();
                    UiDialog.resetAnimation(motion, "entity-dialog", false);
                    entityTargets = new EntityTargetsState(targets.targets());
                    feedback.accept(UiSounds.Cue.OPEN);
                }
                else if (c.property() instanceof BooleanProperty b) {
                    b.setValue(!b.getValue());
                    if (c.section().properties().stream().anyMatch(p -> p.getParent() == b)
                            && branchExpanded(b) != b.getValue()) toggleBranch(b);
                    feedback.accept(b.getValue()?UiSounds.Cue.ON:UiSounds.Cue.OFF);
                }
                else if (c.property() instanceof ModeProperty mode) {
                    dropdownClosing=false;motion.reset("dropdown",0);motion.value("dropdown",1,180,false,now);feedback.accept(UiSounds.Cue.OPEN);
                    dropdown = mode; dropdownAnchor = c.bounds(); dropdownCursor = mode.getValue();
                    dropdownScroll=Math.max(0,Math.min(Math.max(0,mode.getModes().length-7),mode.getValue()-3));
                    motion.reset("dropdown-scroll",dropdownScroll);
                    for(int i=0;i<mode.getModes().length;i++) {
                        motion.reset(new Track(new Choice(mode,i),"hover"),0);
                        motion.reset(new Track(new Choice(mode,i),"selected"),mode.getValue()==i?1:0);
                    }
                }
            }
            case SLIDER -> { capture = c;sliderStart=c.property().getValue(); setSlider(c, x); }
            case BIND -> { binding = c.entry().module(); searching = false;feedback.accept(UiSounds.Cue.TAP); }
            case MORE -> {
                releaseInput();
                Property<?> property = properties.getProperty(c.entry().module(), "movement-correction");
                options = new ModuleOptionsState(modules, c.entry().module(),
                        property instanceof BooleanProperty toggle ? toggle : null);
                options.feedback(feedback);options.frame(now,motion.mode());UiDialog.resetAnimation(motion,"options",false);
                optionsAppearance();feedback.accept(UiSounds.Cue.OPEN);
            }
            case CLIENT -> { targetClientPage = c.index(); transitionCategory(); feedback.accept(UiSounds.Cue.OPEN); }
            case BACK -> { targetClientPage = -1; transitionCategory(); feedback.accept(UiSounds.Cue.CLOSE); }
            case CATEGORY -> {
                if(targetCategory==c.index()) return;
                releaseInput();targetClientPage=-1;targetCategory=c.index();feedback.accept(UiSounds.Cue.TAP);
                transitionCategory();
            }
            case SCROLLBAR -> {
                if (layout.contentHeight() <= layout.viewport().height()) return;
                capture = c;
                dragOffset = layout.thumb().contains(layout.thumb().x(), y) ? y - layout.thumb().y() : layout.thumb().height() / 2;
                drag(layout, x, y);
            }
            default -> { }
        }
    }

    private void toggleBranch(Property<?> property) {
        branchProgress(property);
        boolean opened = openBranches.add(property);
        if (!opened) openBranches.remove(property);
        branchProgress(property);
        feedback.accept(opened ? UiSounds.Cue.OPEN : UiSounds.Cue.CLOSE);
    }

    private void toggleExpanded(Entry entry) {
        float visible=cardHeight(entry);
        optionsButtonAlpha(entry);
        if(expanded.remove(entry)) collapseBases.put(entry,expandedHeight(entry));
        else {
            expanded.add(entry);collapseBases.remove(entry);
            motion.reset(new Track(entry,"expand"),Math.max(0,Math.min(1,(visible-40)/Math.max(1,expandedHeight(entry)-40))));
        }
        motion.value(new Track(entry,"expand"),expanded.contains(entry)?1:0,220,true,now);
        optionsButtonAlpha(entry);
        feedback.accept(expanded.contains(entry)?UiSounds.Cue.OPEN:UiSounds.Cue.CLOSE);
    }

    public void drag(Layout layout, float x, float y) {
        if (closing || options != null || capture == null) return;
        if(!eligible(capture)) {capture=null;return;}
        if (capture.kind() == Kind.SLIDER) {
            if (capture.property().isVisible()) setSlider(capture, x);
            else releasePointer();
        } else {
            float travel = layout.viewport().height() - layout.thumb().height();
            if (travel > 0) scroll = Math.max(0, Math.min(1, (y - layout.viewport().y() - dragOffset) / travel))
                    * Math.max(0, layout.contentHeight() - layout.viewport().height());
            scrollTarget=scroll;motion.reset("scroll",scroll);
        }
    }

    private static void setSlider(Control c, float pointerX) {
        RecommendedRange range = (RecommendedRange) c.property();
        double min = range.getRecommendedMinimum(), max = range.getRecommendedMaximum();
        double t = Math.max(0, Math.min(1, (pointerX - c.bounds().x() - SLIDER_INSET) / (c.bounds().width() - 2 * SLIDER_INSET)));
        double value = min + (max - min) * t;
        if (c.property() instanceof FloatProperty f) {
            double step = f.getStep();
            if (step > 0) value = min + Math.round((value - min) / step) * step;
            float next = (float) Math.max(min, Math.min(max, value));
            if (Float.compare(f.getValue(), next) != 0) f.setValue(next);
        } else {
            int next = (int) Math.round(value);
            if (!c.property().getValue().equals(next)) c.property().setValue(next);
        }
    }

    public void wheel(Layout layout, float x, float y, int direction) {
        if(closing || optionsClosing || dropdownClosing || categoryOut) return;
        if (entityTargets != null) {
            float scale=entityDialogScale();
            entityTargets.wheel(layout.width(),layout.height(),myau.render.ui.UiDialog.unscale(x,layout.width(),scale),myau.render.ui.UiDialog.unscale(y,layout.height(),scale),direction);return;
        }
        if (options != null) { options.wheel(layout.width(), layout.height(), x, y, direction); return; }
        if (binding != null || capture != null) return;
        if (dropdown != null) {
            if (dropdownBounds(layout).contains(x, y)) dropdownScroll = Math.max(0,
                    Math.min(Math.max(0, dropdown.getModes().length - 7), dropdownScroll + direction));
            dropdownPosition();
            return;
        }
        if (layout.viewport().contains(x, y) || x >= layout.thumb().x() - 5 && x < layout.thumb().x() + 10
                && y >= layout.viewport().y() && y < layout.viewport().y() + layout.viewport().height())
            {scrollTarget=Math.max(0,Math.min(Math.max(0,layout.contentHeight()-layout.viewport().height()),scrollTarget+direction*42));scroll=motion.value("scroll",scrollTarget,120,true,now);}
    }

    /** Returns true only when Escape should close the screen. */
    public boolean key(char character, int code) {
        if(closing || optionsClosing || dropdownClosing) return false;
        if (entityTargets != null) {
            entityTargets.key(character, code);
            if (entityTargets.finished()) finishEntityTargets();
            return false;
        }
        if (options != null) {
            if (options.key(character, code)) closeOptions();
            return false;
        }
        if (binding != null) {
            if (code == Keyboard.KEY_RSHIFT) return false;
            if (code != 0)
                binding.setKey(code == Keyboard.KEY_ESCAPE || code == Keyboard.KEY_BACK || code == Keyboard.KEY_DELETE ? 0 : code);
            if (code != 0) {binding = null;feedback.accept(UiSounds.Cue.TAP);}
            return false;
        }
        if (dropdown != null && code != Keyboard.KEY_ESCAPE) {
            if (code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN) {
                dropdownCursor = Math.max(0, Math.min(dropdown.getModes().length - 1,
                        dropdownCursor + (code == Keyboard.KEY_UP ? -1 : 1)));
                dropdownScroll = Math.max(Math.min(dropdownScroll, dropdownCursor), dropdownCursor - 6);
            } else if (code == Keyboard.KEY_RETURN) {
                if (dropdown.getValue() != dropdownCursor) dropdown.setValue(dropdownCursor);
                closeDropdown();feedback.accept(UiSounds.Cue.TAP);
            }
            return false;
        }
        if(code==Keyboard.KEY_TAB && presented!=null) {
            searching=false;
            List<Control> controls=presented.controls().stream().filter(c->c.enabled() && c.kind()!=Kind.SCROLLBAR && !(c.kind()==Kind.PROPERTY && c.property() instanceof RecommendedRange) && (c.clip()==null || !c.clip().intersect(c.bounds()).empty())).toList();
            if(!controls.isEmpty()) {
                int index=-1;for(int i=0;i<controls.size();i++) if(controls.get(i).identity().equals(focus)) index=i;
                boolean backwards=Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)||Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
                int next=index<0?(backwards?controls.size()-1:0):Math.floorMod(index+(backwards?-1:1),controls.size());
                focus=controls.get(next).identity();
            }
            return false;
        }
        if(!searching && focus!=null && presented!=null) {
            Control c=presented.controls().stream().filter(v->v.identity().equals(focus)&&v.enabled()).findFirst().orElse(null);
            if(c!=null && c.kind()==Kind.SLIDER && (code==Keyboard.KEY_LEFT||code==Keyboard.KEY_RIGHT)) {
                RecommendedRange range=(RecommendedRange)c.property();double step=c.property() instanceof FloatProperty f && f.getStep()>0?f.getStep():c.property() instanceof FloatProperty?(range.getRecommendedMaximum()-range.getRecommendedMinimum())/100:1;
                double value=Math.max(range.getRecommendedMinimum(),Math.min(range.getRecommendedMaximum(),((Number)c.property().getValue()).doubleValue()+(code==Keyboard.KEY_LEFT?-step:step)));
                Object next=c.property() instanceof FloatProperty?(Object)(float)value:(Object)(int)Math.round(value);
                if(!Objects.equals(next,c.property().getValue())) {c.property().setValue(next);feedback.accept(UiSounds.Cue.TAP);}return false;
            }
            if(c!=null && (code==Keyboard.KEY_RETURN||code==Keyboard.KEY_SPACE)) {
                UiRect visible=c.clip()==null?c.bounds():c.clip().intersect(c.bounds());Object previous=focus;
                click(presented,visible.x()+visible.width()/2,visible.y()+visible.height()/2,0);focus=previous;keyReleaseAt=now+60_000_000L;
                return false;
            }
        }
        if (code == Keyboard.KEY_ESCAPE) {
            if (dropdown != null) {closeDropdown();feedback.accept(UiSounds.Cue.CLOSE);}
            else if (searching) searching = false;
            else return true;
        } else if (searching) {
            if (code == Keyboard.KEY_BACK && !query.isEmpty()) {
                query = query.substring(0, query.offsetByCodePoints(query.length(), -1)); resetSearch();
            } else if (code == Keyboard.KEY_RETURN) searching = false;
            else if (!Character.isISOControl(character) && character != 0 && query.length() < 64) {
                query += character; resetSearch();
            }
        }
        return false;
    }

    public void pasteSearch(String text) {
        if (entityTargets != null) { entityTargets.paste(text); return; }
        if (options != null) { options.pasteSearch(text); return; }
        if (!searching) return;
        text.codePoints().filter(c -> !Character.isISOControl(c)).limit(Math.max(0, 64 - query.codePointCount(0, query.length())))
                .forEach(c -> query += new String(Character.toChars(c)));
        resetSearch();
    }
    private void resetSearch() {category=targetCategory;clientPage=targetClientPage;categoryOut=false;motion.reset("category",1);resetScroll();}

    private void transitionCategory() {
        if (motion.mode() == UiMotion.Mode.OFF) {category=targetCategory;clientPage=targetClientPage;categoryOut=false;resetScroll();}
        else {categoryOut=true;motion.value("category",0,80,false,now);}
    }

    public UiRect dropdownBounds(Layout layout) {
        int rows = Math.min(7, dropdown.getModes().length);
        dropdownScroll = Math.min(dropdownScroll, Math.max(0, dropdown.getModes().length - rows));
        float h = rows * DROPDOWN_ROW_HEIGHT - DROPDOWN_ROW_GAP + 2 * DROPDOWN_INSET;
        // Re-anchor to the control in the current layout so a resize keeps the menu on its row.
        for (Control control : layout.controls())
            if (control.kind() == Kind.PROPERTY && control.property() == dropdown) {dropdownAnchor = control.bounds();break;}
        float x = Math.min(layout.width() - 12 - 212, dropdownAnchor.x() + dropdownAnchor.width() - 212);
        float y = dropdownAnchor.y() + 34;
        if (y + h > layout.height() - 12) y = Math.max(12, dropdownAnchor.y() - h - 4);
        return new UiRect(Math.max(12,x),y+(motion.mode()==UiMotion.Mode.FULL?8*(1-popupAlpha()):0),212,h);
    }

    static UiRect dropdownContentBounds(UiRect menu) {
        return new UiRect(menu.x() + DROPDOWN_INSET, menu.y() + DROPDOWN_INSET,
                menu.width() - 2 * DROPDOWN_INSET, menu.height() - 2 * DROPDOWN_INSET);
    }

    static UiRect sectionHeaderContentBounds(UiRect header) {
        return new UiRect(header.x() + SECTION_HEADER_INSET, header.y() + SECTION_HEADER_INSET,
                header.width() - 2 * SECTION_HEADER_INSET, header.height() - 2 * SECTION_HEADER_INSET);
    }

    public void releasePointer() {if(capture!=null && capture.kind()==Kind.SLIDER && !Objects.equals(sliderStart,capture.property().getValue())) feedback.accept(UiSounds.Cue.TAP);capture=null;pressed=null;if(options!=null) options.releasePointer();}
    /**
     * Window focus loss or resize can strand a drag or a pending bind press. Drop only that
     * unreliable capture: the presented screen, navigation, scroll, search text and open
     * popups (including their drafts) stay exactly as they were.
     */
    public void cancelCapture() {capture=null;pressed=null;keyReleaseAt=Long.MAX_VALUE;binding=null;if(options!=null) options.releasePointer();}
    public void releaseInput() {capture=null;pressed=hover=focus=null;keyReleaseAt=Long.MAX_VALUE;searching=false;binding=null;dropdown=null;options=null;entityTargets=null;entityTargetsFading=null;dropdownClosing=optionsClosing=false;}
    public String query() { return query; }
    public boolean searching() {
        if (entityTargets != null) return entityTargets.searching();
        return options == null ? searching : options.searching();
    }
    public ModuleOptionsState options() { return options; }
    public EntityTargetsState entityTargetsDialog() { return entityTargets; }
    public EntityTargetsState entityTargetsFading() { return entityTargetsFading; }
    public UiDialog.Appearance entityDialogAppearance() {return UiDialog.animate(motion,"entity-dialog",entityTargets!=null,now);}
    public float entityDialogScale() {
        var appearance = entityDialogAppearance();
        if (entityTargets != null && entityTargets.visibleConditions() != null)
            return entityTargets.conditionsAppearance().over(appearance).scale();
        return appearance.scale();
    }
    private void finishEntityTargets() {
        boolean committed = entityTargets.saved();
        if (committed) myau.Myau.settings().entityTargetsRow.refresh();
        entityTargetsFading = entityTargets;
        entityTargets = null;
        entityDialogAppearance();
        feedback.accept(committed ? UiSounds.Cue.TAP : UiSounds.Cue.CLOSE);
    }
    public int category() { return targetCategory; }
    public boolean clientCategory() { return category == CLIENT_CATEGORY; }
    /** Client pages have no module-card label; the unboxed settings section is named for the menu. */
    public static String sectionTitle(Section section) { return section.title().isEmpty() ? "General" : section.title(); }
    public float scroll() { return scroll; }
    public Module binding() { return binding; }
    public ModeProperty dropdown() { return dropdown; }
    public int dropdownScroll() { return dropdownScroll; }
    public float dropdownPosition() {return motion.value("dropdown-scroll",dropdownScroll,120,true,now);}
    public float dropdownHover(int index,boolean hover) {return visual(new Choice(dropdown,index),"hover",hover||index==dropdownCursor?1:0,120);}
    public float dropdownSelection(int index) {return visual(new Choice(dropdown,index),"selected",dropdown.getValue()==index?1:0,140);}
    public int dropdownCursor() { return dropdownCursor; }
    public String categoryName() { return category == CLIENT_CATEGORY ? "Client" : label(ModuleCategory.values()[category].name()); }

    public static String label(String name) {
        String raw = name.replace('-', ' ').replace('_', ' ').toLowerCase(Locale.ROOT);
        return raw.isEmpty() ? raw : Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
    }

    public static String propertyLabel(Property<?> property) {
        String title = property.getDisplayName();
        if (title == null) title = switch (property.getName()) {
            case "auto-block-require-press" -> "Only block when holding RMB";
            case "auto-block" -> "Autoblock";
            case "auto-block-range" -> "Range";
            default -> label(property.getName());
        };
        return property instanceof ModeProperty && title.toLowerCase(Locale.ROOT).endsWith(" mode")
                ? title.substring(0, title.length() - 5) : title;
    }

    private static List<Section> sections(String module, List<Property<?>> properties) {
        if (!module.equals("Aura")) return List.of(new Section("", properties));
        // Presentation only: saved property names and their runtime visibility stay unchanged.
        LinkedHashMap<String, List<String>> groups = new LinkedHashMap<>();
        groups.put("Autoblock", List.of("auto-block-require-press", "auto-block", "auto-block-range", "force-visual-block", "debugging"));
        groups.put("Rotations", List.of("rotations", "smoothing", "angle-step"));
        groups.put("Click settings", List.of("target-cps", "require-press", "allow-mining", "weapons-only", "allow-tools"));
        ArrayList<Section> result = new ArrayList<>();
        Set<Property<?>> grouped = new HashSet<>();
        groups.forEach((title, names) -> {
            ArrayList<Property<?>> values = new ArrayList<>();
            for (String name : names) for (Property<?> p : properties) if (p.getName().equals(name)) {
                values.add(p); grouped.add(p);
            }
            if (!values.isEmpty()) result.add(new Section(title, List.copyOf(values)));
        });
        List<Property<?>> remaining = properties.stream().filter(p -> !grouped.contains(p)).toList();
        if (!remaining.isEmpty()) result.add(new Section("", remaining));
        return List.copyOf(result);
    }
}
