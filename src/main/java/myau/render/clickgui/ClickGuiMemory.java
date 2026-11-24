package myau.render.clickgui;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Where the player left the menu: the dock category, the opened module cards, the opened settings
 * sections, the Client page and the scroll. Session-only like the module list itself, so it is never
 * written to the config; every ClickGUI screen shares one instance, so reopening returns to it.
 */
public final class ClickGuiMemory {
    private static final ClickGuiMemory SHARED = new ClickGuiMemory();
    /** The instance every screen uses, so close, main menu and world changes keep the same view. */
    public static ClickGuiMemory shared() { return SHARED; }

    private int category;
    private int clientPage = -1;
    private final Set<String> cards = new HashSet<>();
    private final Set<String> sections = new HashSet<>();
    private float scroll;

    int category() { return category; }
    int clientPage() { return clientPage; }
    float scroll() { return scroll; }
    boolean expanded(String entry) { return cards.contains(entry); }
    boolean sectionExpanded(String entry, String title) { return sections.contains(sectionKey(entry, title)); }

    void remember(int category, int clientPage, List<String> cards, List<String> sections, float scroll) {
        this.category = category;
        this.clientPage = clientPage;
        this.cards.clear();
        this.cards.addAll(cards);
        this.sections.clear();
        this.sections.addAll(sections);
        this.scroll = scroll;
    }

    /** A section belongs to one card, so its key pairs the card's entry with the section title. */
    static String sectionKey(String entry, String title) { return entry + '\u0000' + title; }
}
