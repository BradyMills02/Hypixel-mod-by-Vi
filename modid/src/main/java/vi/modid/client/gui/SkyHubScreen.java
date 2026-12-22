package vi.modid.client.gui;

import vi.modid.core.Category;
import vi.modid.core.ConfigManager;
import vi.modid.core.Feature;
import vi.modid.core.FeatureRegistry;
import vi.modid.core.Setting;
import vi.modid.hud.HudEditorScreen;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.ModSettingsFeature;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tabbed settings menu: category tabs on the left (with subcategory tabs under Combat etc.),
 * feature cards on the right. Everything is drawn manually so there are only a few
 * Minecraft API touch points: extractRenderState, fill, text, scissor, and mouse input.
 */
public class SkyHubScreen extends Screen {
    private static final int SIDEBAR_W = 135, TAB_H = 16, SUB_H = 14, CARD_H = 30, ROW_H = 20;

    private static final int BG = 0xF0101018, SIDEBAR_BG = 0xFF181822, TAB_SEL = 0xFF2A2A3C,
            TAB_HOVER = 0xFF222232, ACCENT = 0xFF4FC3F7, WHITE = 0xFFFFFFFF, GRAY = 0xFFAAAAAA,
            LIGHT = 0xFFDDDDDD, CARD = 0xFF1E1E2A, CARD_HOVER = 0xFF262636, SUB = 0xFF171722,
            DIVIDER = 0xFF33334A, ON = 0xFF3DDC84, OFF = 0xFF55556A, TRACK = 0xFF33334A, BTN = 0xFF2E2E42;

    // remembered between openings
    private static Category selCategory = Category.GENERAL;
    private static String selSub = null;
    private static final Set<String> expanded = new HashSet<>();
    private static String query = "";

    private boolean searchFocused;
    private Hit searchHit;
    private Setting.Keybind listening; // a key button waiting for the next press
    private boolean swallowChar; // the letter typed by the key just bound must not start a search

    private int scroll, contentHeight, areaTop, areaBottom;
    private final List<Hit> tabHits = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final List<SliderHit> sliderHits = new ArrayList<>();
    private SliderHit dragging;

    private record Hit(int x1, int y1, int x2, int y2, Runnable action) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }

    private record SliderHit(int x1, int y1, int x2, int y2, int trackX1, int trackX2, Setting.Slider slider) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }

    public SkyHubScreen() {
        super(Component.literal("Lodestone"));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        ConfigManager.save();
    }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        tabHits.clear();
        hits.clear();
        sliderHits.clear();

        int pw = Math.min(width - 20, 540), ph = Math.min(height - 20, 330);
        int px = (width - pw) / 2, py = (height - ph) / 2;

        g.fill(px, py, px + pw, py + ph, BG);
        g.fill(px, py, px + SIDEBAR_W, py + ph, SIDEBAR_BG);
        text(g, "Lodestone", px + 12, py + 10, ACCENT);

        drawSidebar(g, mx, my, px, py, ph);
        drawContent(g, mx, my, px, py, pw, ph);
        drawSearch(g, px, py, pw, mx, my);
    }

    private boolean searching() { return !query.isBlank(); }

    /** Search box in the top-right corner. Click it (or just start typing) to search every tab. */
    private void drawSearch(GuiGraphicsExtractor g, int px, int py, int pw, int mx, int my) {
        int w = 130, x1 = px + pw - 10, x0 = x1 - w, y0 = py + 5, y1 = py + 20;
        searchHit = new Hit(x0, y0, x1, y1, () -> searchFocused = true);
        TextBox.draw(g, font, x0, y0, x1, y1, query, "Search settings...", searchFocused, mx, my);
    }

    private void drawSidebar(GuiGraphicsExtractor g, int mx, int my, int px, int py, int ph) {
        int y = py + 28;
        // squeeze the rows a little when there are more tabs than fit (big GUI scale / small window)
        int rows = Category.values().length, subs = selCategory.subcategories().size();
        int avail = ph - 32;
        int tabH = TAB_H, subH = SUB_H;
        if (rows * tabH + subs * subH > avail) {
            tabH = Math.max(11, (avail - subs * 12) / rows);
            subH = Math.max(10, Math.min(SUB_H, tabH - 2));
        }
        int tabText = (tabH - 8) / 2, subText = (subH - 8) / 2;
        for (Category c : Category.values()) {
            boolean exact = c == selCategory && selSub == null;
            boolean parent = c == selCategory;
            Hit tab = new Hit(px + 4, y, px + SIDEBAR_W - 4, y + tabH, () -> select(c, null));
            g.fill(tab.x1, tab.y1, tab.x2, tab.y2, exact ? TAB_SEL : tab.contains(mx, my) ? TAB_HOVER : SIDEBAR_BG);
            if (parent) g.fill(px + 4, y + 2, px + 6, y + tabH - 2, ACCENT);
            if (!c.subcategories().isEmpty()) text(g, parent ? "▼" : "▶", px + 12, y + tabText, parent ? WHITE : GRAY);
            text(g, c.displayName(), px + (c.subcategories().isEmpty() ? 12 : 22), y + tabText, parent ? WHITE : GRAY);
            tabHits.add(tab);
            y += tabH;

            // subcategory tabs only under the open category, so the sidebar fits as tabs are added
            for (String sub : parent ? c.subcategories() : java.util.List.<String>of()) {
                boolean subSel = parent && sub.equals(selSub);
                Hit st = new Hit(px + 12, y, px + SIDEBAR_W - 4, y + subH, () -> select(c, sub));
                g.fill(st.x1, st.y1, st.x2, st.y2, subSel ? TAB_SEL : st.contains(mx, my) ? TAB_HOVER : SIDEBAR_BG);
                if (subSel) g.fill(px + 12, y + 2, px + 14, y + subH - 2, ACCENT);
                text(g, sub, px + 20, y + subText, subSel ? WHITE : GRAY);
                tabHits.add(st);
                y += subH;
            }
        }
    }

    private void drawContent(GuiGraphicsExtractor g, int mx, int my, int px, int py, int pw, int ph) {
        int x0 = px + SIDEBAR_W + 10, x1 = px + pw - 10;
        areaTop = py + 28;
        areaBottom = py + ph - 8;

        String title = searching() ? "Search results"
                : selCategory.displayName() + (selSub != null ? "  >  " + selSub : "");
        text(g, title, x0, py + 10, WHITE);
        g.fill(x0, py + 22, x1, py + 23, DIVIDER);

        int maxScroll = Math.max(0, contentHeight - (areaBottom - areaTop));
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        g.enableScissor(x0 - 2, areaTop, x1 + 2, areaBottom);
        int origin = areaTop - scroll + 2;
        int y = origin;
        List<Feature> list = searching() ? FeatureRegistry.search(query) : FeatureRegistry.in(selCategory, selSub);
        if (list.isEmpty()) {
            text(g, searching() ? "Nothing matches \"" + query.trim() + "\"." : "No features here yet.", x0, y + 4, GRAY);
            y += 16;
        }
        for (MenuLayout.Section section : MenuLayout.sections(list, searching() ? null : selCategory)) {
            if (!section.title().isEmpty()) {
                if (y > origin) y += 4;
                text(g, section.title(), x0 + 1, y + 1, GRAY);
                g.fill(x0 + font.width(section.title()) + 7, y + 5, x1, y + 6, DIVIDER);
                y += 13;
            }
            for (Feature f : section.features()) {
                y += drawFeature(g, f, x0, x1, y, mx, my) + 4;
            }
        }
        g.disableScissor();
        contentHeight = y - origin;
    }

    private int drawFeature(GuiGraphicsExtractor g, Feature f, int x0, int x1, int y, int mx, int my) {
        boolean hasSettings = !f.settings().isEmpty();
        boolean settingHit = searching() && f.settings().stream().anyMatch(st -> FeatureRegistry.settingMatches(st, query));
        boolean open = hasSettings && (f.isSettingsOnly() || expanded.contains(f.id()) || settingHit);
        boolean hover = mx >= x0 && mx < x1 && my >= y && my < y + CARD_H && my >= areaTop && my < areaBottom;

        // placeholder/not-yet-built features get a dimmer name so they read as unfinished at a glance
        boolean placeholder = f.description().startsWith("(placeholder)");
        g.fill(x0, y, x1, y + CARD_H, hover ? CARD_HOVER : CARD);
        text(g, fit(f.name(), x1 - x0 - 80), x0 + 8, y + 5, placeholder ? GRAY : WHITE);
        text(g, fit(f.description(), x1 - x0 - 80), x0 + 8, y + 17, placeholder ? OFF : GRAY);

        int tx = x1 - 34;
        if (searching()) {
            // which tab this result lives in
            String where = f.category().displayName() + (f.subcategory() != null ? " > " + f.subcategory() : "");
            text(g, where, tx - 22 - font.width(where), y + 5, ACCENT);
        }
        if (!f.isSettingsOnly()) {
            drawToggle(g, tx, y + 9, f.isEnabled());
            hits.add(new Hit(tx, y + 7, tx + 26, y + 21, () -> f.setEnabled(!f.isEnabled())));
        }

        if (hasSettings && !f.isSettingsOnly()) {
            text(g, open ? "▼" : "▶", tx - 14, y + 11, GRAY);
            hits.add(new Hit(x0, y, tx - 4, y + CARD_H, () -> {
                if (!expanded.remove(f.id())) expanded.add(f.id());
            }));
        }

        int h = CARD_H;
        if (open) {
            int sy = y + CARD_H;
            for (Setting<?> s : f.settings()) {
                boolean hit = settingHit && FeatureRegistry.settingMatches(s, query);
                if (!s.visible() && !hit) continue; // inside a closed dropdown (search results still show)
                drawSetting(g, s, x0, x1, sy);
                sy += ROW_H;
                if (s instanceof Setting.Slider sl) {
                    HudWidget widget = HudManager.widgetForXSlider(sl);
                    if (widget != null) {
                        drawMoveRow(g, widget, x0, x1, sy);
                        sy += ROW_H;
                    }
                }
            }
            h = sy - y;
        }
        return h;
    }

    /** Every tracker panel's X-position slider gets a "Move" button next to it that jumps straight
     * into the HUD editor with that one panel flashed, instead of only being draggable from Edit HUD. */
    private void drawMoveRow(GuiGraphicsExtractor g, HudWidget widget, int x0, int x1, int y) {
        g.fill(x0 + 6, y, x1, y + ROW_H, SUB);
        text(g, "Position", x0 + 24, y + 6, LIGHT);
        int w = 90, bx0 = x1 - 10 - w;
        g.fill(bx0, y + 3, bx0 + w, y + 17, BTN);
        text(g, "Move", bx0 + (w - font.width("Move")) / 2, y + 6, WHITE);
        hits.add(new Hit(bx0, y + 3, bx0 + w, y + 17,
                () -> Minecraft.getInstance().setScreenAndShow(new HudEditorScreen(widget))));
    }

    private void drawSetting(GuiGraphicsExtractor g, Setting<?> s, int x0, int x1, int y) {
        if (s instanceof Setting.Group grp) {
            // dropdown header: whole row is clickable, arrow shows open/closed
            g.fill(x0 + 6, y, x1, y + ROW_H, BTN);
            text(g, (grp.get() ? "▼  " : "▶  ") + s.name(), x0 + 14, y + 6, WHITE);
            hits.add(new Hit(x0 + 6, y, x1, y + ROW_H, grp::toggle));
            return;
        }
        int indent = s.group() != null ? 10 : 0; // settings inside a dropdown sit slightly to the right
        g.fill(x0 + 6, y, x1, y + ROW_H, SUB);
        text(g, s.name(), x0 + 14 + indent, y + 6, LIGHT);

        if (s instanceof Setting.Bool b) {
            int tx = x1 - 34;
            drawToggle(g, tx, y + 4, b.get());
            hits.add(new Hit(tx, y + 2, tx + 26, y + 16, b::toggle));
        } else if (s instanceof Setting.Slider sl) {
            int bx0 = x1 - 110, bx1 = x1 - 10;
            g.fill(bx0, y + 8, bx1, y + 12, TRACK);
            int kx = bx0 + (int) (sl.fraction() * (bx1 - bx0));
            g.fill(bx0, y + 8, kx, y + 12, ACCENT);
            g.fill(kx - 2, y + 4, kx + 2, y + 16, WHITE);
            String v = sl.display();
            text(g, v, bx0 - 6 - font.width(v), y + 6, WHITE);
            sliderHits.add(new SliderHit(bx0 - 2, y + 2, bx1 + 2, y + 18, bx0, bx1, sl));
        } else if (s instanceof Setting.Choice c) {
            int w = 90, bx0 = x1 - 10 - w;
            g.fill(bx0, y + 3, bx0 + w, y + 17, BTN);
            String v = c.get();
            text(g, v, bx0 + (w - font.width(v)) / 2, y + 6, WHITE);
            hits.add(new Hit(bx0, y + 3, bx0 + w, y + 17, c::cycle));
        } else if (s instanceof Setting.Keybind k) {
            int w = 90, bx0 = x1 - 10 - w;
            g.fill(bx0, y + 3, bx0 + w, y + 17, listening == k ? ACCENT : BTN);
            String v = listening == k ? "Press a key" : fit(k.keyName(), w - 6);
            text(g, v, bx0 + (w - font.width(v)) / 2, y + 6, WHITE);
            hits.add(new Hit(bx0, y + 3, bx0 + w, y + 17, () -> listening = k));
        } else if (s instanceof Setting.Action a) {
            int w = 90, bx0 = x1 - 10 - w;
            g.fill(bx0, y + 3, bx0 + w, y + 17, BTN);
            String v = a.get();
            text(g, v, bx0 + (w - font.width(v)) / 2, y + 6, WHITE);
            hits.add(new Hit(bx0, y + 3, bx0 + w, y + 17, a::run));
        }
    }

    private void drawToggle(GuiGraphicsExtractor g, int x, int y, boolean on) {
        g.fill(x, y, x + 26, y + 12, on ? ON : OFF);
        int kx = on ? x + 15 : x + 1;
        g.fill(kx, y + 1, kx + 10, y + 11, WHITE);
    }

    // single place to adjust if the text method signature changes
    private void text(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.text(font, s, x, y, color);
    }

    private String fit(String s, int maxW) {
        if (font.width(s) <= maxW) return s;
        while (!s.isEmpty() && font.width(s + "...") > maxW) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private void select(Category c, String sub) {
        selCategory = c;
        selSub = sub;
        scroll = 0;
        query = "";
        searchFocused = false;
    }

    // ------------------------------------------------------------ input

    /** Typing anywhere fills the search box, so ask for typed letters the whole time this screen is open. */
    @Override
    public void added() {
        super.added();
        minecraft.textInputManager().startTextInput(this);
    }

    private boolean inContent(double my) { return my >= areaTop && my < areaBottom; }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        swallowChar = false;
        if (listening != null) { // side and middle buttons can be bound; a left click just cancels
            if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) listening.bind(InputConstants.Type.MOUSE.getOrCreate(event.button()));
            listening = null;
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            double mx = event.x(), my = event.y();
            if (searchHit != null && searchHit.contains(mx, my)) { searchFocused = true; return true; }
            searchFocused = false;
            for (Hit h : tabHits) {
                if (h.contains(mx, my)) { h.action().run(); return true; }
            }
            if (inContent(my)) {
                for (SliderHit s : sliderHits) {
                    if (s.contains(mx, my)) { dragging = s; applySlider(mx); return true; }
                }
                for (Hit h : hits) {
                    if (h.contains(mx, my)) { h.action().run(); return true; }
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging != null) { applySlider(event.x()); return true; }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging != null) { dragging = null; ConfigManager.save(); return true; }
        return super.mouseReleased(event);
    }

    private void applySlider(double mouseX) {
        double t = (mouseX - dragging.trackX1()) / (double) (dragging.trackX2() - dragging.trackX1());
        dragging.slider().setFromFraction(t);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (listening != null) {
            if (key != InputConstants.KEY_ESCAPE) listening.bind(InputConstants.getKey(event));
            swallowChar = key != InputConstants.KEY_ESCAPE;
            listening = null;
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE && (searchFocused || searching())) {
            query = "";
            searchFocused = false;
            scroll = 0;
            return true;
        }
        if (key == InputConstants.KEY_BACKSPACE && searchFocused) {
            if (!query.isEmpty()) { query = query.substring(0, query.length() - 1); scroll = 0; }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (listening != null) return true;
        if (swallowChar) { swallowChar = false; return true; }
        int cp = event.codepoint();
        if (cp < 32 || cp == 127) return super.charTyped(event);
        // the menu has no other text fields, so typing anywhere starts a search
        searchFocused = true;
        if (query.length() < 40) { query += new String(Character.toChars(cp)); scroll = 0; }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll -= (int) (scrollY * 14);
        return true;
    }
}
