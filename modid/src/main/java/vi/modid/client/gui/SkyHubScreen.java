package vi.modid.client.gui;

import vi.modid.core.Category;
import vi.modid.core.ConfigManager;
import vi.modid.core.DevCard;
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
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tabbed settings menu: category tabs on the left (with subcategory tabs under Combat etc.),
 * feature cards on the right, in the shared {@link Ui} look of the Shard Planner.
 */
public class SkyHubScreen extends Screen {
    private static final int SEARCH_W = 120, ROW_H = 18, ROW_GAP = 1, SUB = 0xFF171722, HALO = 0x40FFFFFF,
            TOGGLE_W = 24, TOGGLE_H = 12;

    // remembered between openings
    private static Category selCategory = Category.GENERAL;
    private static String selSub = null;
    private static final Set<String> expanded = new HashSet<>();
    private static String query = "";

    private boolean searchFocused;
    private Setting.Keybind listening; // a key button waiting for the next press
    private Setting.Number editing; // a number box being typed in
    private String editText = "";
    private boolean swallowChar; // the letter typed by the key just bound must not start a search

    private int scroll, contentHeight, areaTop, areaBottom;
    private final Ui ui = new Ui(); // header and sidebar
    private final Ui list = new Ui(); // the scrolled cards, only clickable inside their area
    private final List<SliderHit> sliderHits = new ArrayList<>();
    private SliderHit dragging;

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
        finishEditing();
        ConfigManager.save();
    }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();
        list.begin();
        sliderHits.clear();

        int pw = Math.min(width - 12, 620), ph = Math.min(height - 12, 400);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        ui.panel(g, px, py, pw, ph);

        int sideW = sidebarWidth(pw);
        int x0 = left + sideW + Ui.PAD;

        // header: name, where you are, search and close
        ui.title(g, "Lodestone", left + 2, py + 9);
        int closeX = ui.chipRight(g, mx, my, right, py + 5, "Close", this::onClose);
        int searchX1 = closeX - Ui.GAP, searchX0 = searchX1 - SEARCH_W;
        TextBox.draw(g, font, searchX0, py + 5, searchX1, py + 5 + Ui.CHIP_H, query, "Search settings...",
                searchFocused, mx, my);
        ui.clickable(searchX0, py + 5, SEARCH_W, Ui.CHIP_H, () -> searchFocused = true);

        String title = searching() ? "Search results"
                : selCategory.displayName() + (selSub != null ? "  >  " + selSub : "");
        int titleX = Math.max(x0, left + font.width("Lodestone") + 12);
        ui.whole(g, title, titleX, py + 9, searchX0 - titleX - 6, Ui.WHITE);
        g.fill(left, py + 23, right, py + 24, Ui.DIVIDER);

        drawSidebar(g, mx, my, left, py + 27, sideW, py + ph - 5);
        drawContent(g, mx, my, x0, right - 7, right - 4, py + 27, py + ph - 6);
    }

    private boolean searching() { return !query.isBlank(); }

    /** Wide enough for the longest tab name, so none is cut off. The same on every tab, so nothing jumps. */
    private int sidebarWidth(int pw) {
        int w = 80;
        for (Category c : Category.values()) {
            w = Math.max(w, ui.width(c.displayName()) + (c.subcategories().isEmpty() ? 12 : 22));
            for (String sub : c.subcategories()) w = Math.max(w, ui.width(sub) + 26);
        }
        return Math.min(w, pw * 2 / 5);
    }

    private void drawSidebar(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, int bottom) {
        // shorter rows when there are more tabs than fit (big GUI scale or a small window)
        int rows = Category.values().length + selCategory.subcategories().size();
        int step = Math.max(9, Math.min(16, (bottom - y) / rows));
        for (Category c : Category.values()) {
            boolean parent = c == selCategory;
            if (!parent && FeatureRegistry.in(c, null).isEmpty()) continue; // nothing to show there
            boolean folds = !c.subcategories().isEmpty();
            int textY = tab(g, mx, my, x, y, w, step - 1, parent && selSub == null, () -> select(c, null));
            if (parent) Rounded.fill(g, x + 1, y + 2, 2, step - 5, 1, Ui.ACCENT);
            if (folds) ui.text(g, parent ? "\u25bc" : "\u25b6", x + 6, textY, parent ? Ui.WHITE : Ui.GRAY);
            int tx = x + (folds ? 16 : 6);
            ui.whole(g, c.displayName(), tx, textY, x + w - 4 - tx, parent ? Ui.WHITE : Ui.GRAY);
            y += step;

            // subcategory tabs only under the open category, so the sidebar fits as tabs are added
            for (String sub : parent ? c.subcategories() : List.<String>of()) {
                if (!sub.equals(selSub) && FeatureRegistry.in(c, sub).isEmpty()) continue;
                boolean picked = sub.equals(selSub);
                int subY = tab(g, mx, my, x + 8, y, w - 8, step - 1, picked, () -> select(c, sub));
                ui.whole(g, sub, x + 18, subY, w - 22, picked ? Ui.ACCENT : Ui.GRAY);
                y += step;
            }
        }
    }

    /** One sidebar row's background and click area; returns the y for its text. */
    private int tab(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, int h, boolean picked, Runnable action) {
        boolean over = mx >= x && mx < x + w && my >= y && my < y + h;
        if (over || picked) Rounded.fill(g, x, y, w, h, 4, over ? Ui.BTN_HOVER : Ui.TAB_SEL);
        ui.clickable(x, y, w, h, action);
        return y + (h - ui.lineH() + 3) / 2;
    }

    private void drawContent(GuiGraphicsExtractor g, int mx, int my, int x0, int x1, int barX, int top, int bottom) {
        areaTop = top;
        areaBottom = bottom;

        int view = areaBottom - areaTop;
        scroll = Math.max(0, Math.min(Math.max(0, contentHeight - view), scroll));
        if (!inContent(my)) mx = -1; // nothing scrolled out of sight lights up

        g.enableScissor(x0, areaTop, x1, areaBottom);
        int origin = areaTop - scroll;
        int y = origin;
        List<Feature> features = searching() ? FeatureRegistry.search(query) : FeatureRegistry.in(selCategory, selSub);
        if (features.isEmpty()) {
            ui.whole(g, searching() ? "Nothing matches \"" + query.trim() + "\"." : "No features here yet.",
                    x0 + 2, y + 4, x1 - x0 - 4, Ui.GRAY);
            y += 16;
        }
        for (MenuLayout.Section section : MenuLayout.sections(features, searching() ? null : selCategory)) {
            if (!section.title().isEmpty()) {
                if (y > origin) y += 3;
                ui.text(g, section.title(), x0 + 2, y + 1, Ui.GRAY);
                int lineY = y + ui.lineH() / 2;
                g.fill(x0 + ui.width(section.title()) + 8, lineY, x1, lineY + 1, Ui.DIVIDER);
                y += ui.lineH() + 2;
            }
            for (Feature f : section.features()) {
                y += drawFeature(g, f, x0, x1, y, mx, my) + Ui.GAP;
            }
        }
        g.disableScissor();
        contentHeight = y - origin - Ui.GAP;
        ui.scrollbar(g, barX, areaTop, view, contentHeight, scroll);
    }

    private int drawFeature(GuiGraphicsExtractor g, Feature f, int x0, int x1, int y, int mx, int my) {
        DevCard dev = f instanceof DevCard d ? d : null;
        List<Setting<?>> settings = dev != null ? f.settings() : f.menuSettings();
        boolean hasSettings = !settings.isEmpty();
        boolean settingHit = searching() && settings.stream().anyMatch(st -> FeatureRegistry.settingMatches(st, query));
        boolean open = hasSettings && (f.isSettingsOnly() && dev == null || expanded.contains(f.id()) || settingHit
                || dev != null && searching()); // a Dev card in the results only holds matching rows
        boolean folds = hasSettings && (!f.isSettingsOnly() || dev != null);

        int tx = dev != null ? x1 - 4 : x1 - TOGGLE_W - 8; // a Dev card has the arrow but no on/off switch
        int textRight = f.isSettingsOnly() && !folds ? x1 - 8 : folds ? tx - 16 : tx - 6;
        int lineH = ui.lineH();
        // the description wraps, so none of it is cut off
        List<FormattedCharSequence> about = ui.wrap(f.description(), textRight - x0 - 8);
        int cardH = 7 + lineH * (1 + about.size());

        boolean hover = mx >= x0 && mx < x1 && my >= y && my < y + cardH;
        // placeholder/not-yet-built features get a dimmer name so they read as unfinished at a glance
        boolean placeholder = f.description().startsWith("(placeholder)");
        list.card(g, x0, y, x1 - x0, cardH, hover);

        int nameRight = textRight;
        if (searching()) { // which tab this result lives in
            String where = f.category().displayName() + (f.subcategory() != null ? " > " + f.subcategory() : "");
            int whereW = Math.min(ui.width(where), (textRight - x0) / 2);
            nameRight -= whereW + 6;
            ui.whole(g, where, textRight - whereW, y + 5, whereW, Ui.ACCENT);
        }
        ui.whole(g, f.name(), x0 + 8, y + 5, nameRight - x0 - 8, placeholder ? Ui.GRAY : Ui.WHITE);
        int ay = y + 5 + lineH;
        for (FormattedCharSequence row : about) {
            ui.text(g, row, x0 + 8, ay, Ui.GRAY);
            ay += lineH;
        }

        int mid = y + (cardH - TOGGLE_H) / 2;
        if (!f.isSettingsOnly()) {
            drawToggle(g, mx, my, tx, mid, f.isEnabled(), () -> f.setEnabled(!f.isEnabled()));
        }
        if (folds) {
            ui.text(g, open ? "\u25bc" : "\u25b6", tx - 12, mid + 3, hover && mx < tx - 4 ? Ui.ACCENT : Ui.GRAY);
            clickable(x0, y, tx - 4 - x0, cardH, () -> {
                if (!expanded.remove(f.id())) expanded.add(f.id());
            });
        }

        int h = cardH;
        if (open) {
            int sy = y + cardH + ROW_GAP;
            if (dev != null) {
                for (DevCard.Row r : dev.rows()) {
                    drawSetting(g, r.setting(), r.label(), x0 + 8, x1, sy, mx, my);
                    sy += ROW_H + ROW_GAP;
                }
                return sy - ROW_GAP - y;
            }
            for (Setting<?> s : settings) {
                boolean hit = settingHit && FeatureRegistry.settingMatches(s, query);
                if (s.hidden() || !s.visible() && !hit) continue; // inside a closed dropdown (search results still show)
                drawSetting(g, s, s.name(), x0 + 8, x1, sy, mx, my);
                sy += ROW_H + ROW_GAP;
                if (s instanceof Setting.Slider sl) {
                    HudWidget widget = HudManager.widgetForXSlider(sl);
                    if (widget != null) {
                        drawMoveRow(g, widget, x0 + 8, x1, sy, mx, my);
                        sy += ROW_H + ROW_GAP;
                    }
                }
            }
            h = sy - ROW_GAP - y;
        }
        return h;
    }

    /** Every tracker panel's X-position slider gets a "Move" button next to it that jumps straight
     * into the HUD editor with that one panel flashed, instead of only being draggable from Edit HUD. */
    private void drawMoveRow(GuiGraphicsExtractor g, HudWidget widget, int x0, int x1, int y, int mx, int my) {
        Rounded.fill(g, x0, y, x1 - x0, ROW_H, 4, SUB);
        int bx = button(g, mx, my, x0, x1, y, "Move", false,
                () -> Minecraft.getInstance().setScreenAndShow(new HudEditorScreen(widget)));
        ui.whole(g, "Position", x0 + 16, textY(y), bx - x0 - 22, Ui.LIGHT);
    }

    private void drawSetting(GuiGraphicsExtractor g, Setting<?> s, String name, int x0, int x1, int y, int mx, int my) {
        if (s instanceof Setting.Group grp) {
            // dropdown header: whole row is clickable, arrow shows open/closed
            boolean over = mx >= x0 && mx < x1 && my >= y && my < y + ROW_H;
            Rounded.fill(g, x0, y, x1 - x0, ROW_H, 4, over ? Ui.BTN_HOVER : Ui.BTN);
            ui.whole(g, (grp.get() ? "\u25bc  " : "\u25b6  ") + s.name(), x0 + 8, textY(y), x1 - x0 - 16, Ui.WHITE);
            clickable(x0, y, x1 - x0, ROW_H, grp::toggle);
            return;
        }
        int nameX = x0 + (s.group() != null ? 16 : 8); // settings inside a dropdown sit slightly to the right
        Rounded.fill(g, x0, y, x1 - x0, ROW_H, 4, SUB);
        int controlX = x1 - 8; // where the control starts; the name gets the room before it

        if (s instanceof Setting.Bool b) {
            controlX = x1 - TOGGLE_W - 8;
            drawToggle(g, mx, my, controlX, y + (ROW_H - TOGGLE_H) / 2, b.saved(), b::toggle); // REMOVE AT FIRST RELEASE: back to b.get()
        } else if (s instanceof Setting.Slider sl) {
            int bx1 = x1 - 10, bx0 = bx1 - Math.min(100, (x1 - x0) / 3);
            boolean over = dragging != null ? dragging.slider() == sl
                    : mx >= bx0 - 2 && mx < bx1 + 2 && my >= y && my < y + ROW_H;
            int kx = bx0 + (int) (sl.fraction() * (bx1 - bx0));
            Rounded.fill(g, bx0, y + 7, bx1 - bx0, 4, 2, Ui.DIVIDER);
            if (kx > bx0) Rounded.fill(g, bx0, y + 7, kx - bx0, 4, 2, Ui.ACCENT);
            if (over) Rounded.fill(g, kx - 4, y + 2, 8, 14, 4, HALO);
            Rounded.fill(g, kx - 2, y + 4, 4, 10, 2, Ui.WHITE);
            String v = sl.display();
            controlX = bx0 - 6 - ui.width(v);
            ui.text(g, v, controlX, textY(y), Ui.WHITE);
            sliderHits.add(new SliderHit(bx0 - 2, y, bx1 + 2, y + ROW_H, bx0, bx1, sl));
        } else if (s instanceof Setting.Number n) {
            controlX = x1 - 6 - 70;
            boolean typing = editing == n;
            int boxY = y + (ROW_H - Ui.CHIP_H) / 2;
            TextBox.draw(g, font, controlX, boxY, x1 - 6, boxY + Ui.CHIP_H, typing ? editText : n.display(), "",
                    typing, mx, my);
            clickable(controlX, boxY, 70, Ui.CHIP_H, () -> {
                editing = n;
                editText = n.display();
            });
        } else if (s instanceof Setting.Choice c) {
            controlX = button(g, mx, my, x0, x1, y, c.get(), false, c::cycle);
        } else if (s instanceof Setting.Keybind k) {
            controlX = button(g, mx, my, x0, x1, y, listening == k ? "Press a key (Del = none)" : k.keyName(), listening == k,
                    () -> listening = k);
        } else if (s instanceof Setting.Action a) {
            boolean sure = confirming == a && System.currentTimeMillis() < confirmUntil;
            controlX = button(g, mx, my, x0, x1, y, sure ? "Sure?" : a.get(), sure, () -> {
                if (a.asksFirst() && !sure) {
                    confirming = a;
                    confirmUntil = System.currentTimeMillis() + 4_000;
                    return;
                }
                if (sure && System.currentTimeMillis() < confirmUntil - 3_500) return; // a double click
                confirming = null;
                a.run();
            });
        }
        ui.whole(g, name, nameX, textY(y), controlX - nameX - 6, Ui.LIGHT);
    }

    /** A chip at the right end of a setting row; returns where it starts. */
    private int button(GuiGraphicsExtractor g, int mx, int my, int x0, int x1, int y, String label, boolean selected,
                       Runnable action) {
        int room = (x1 - x0) * 3 / 5;
        while (label.length() > 1 && ui.chipWidth(label) > room) {
            label = label.substring(0, label.length() - (label.endsWith("...") ? 4 : 1)) + "...";
        }
        int w = Math.max(70, ui.chipWidth(label)), bx = x1 - 6 - w;
        list.chip(g, mx, my, bx, y + (ROW_H - Ui.CHIP_H) / 2, w, label, selected, action);
        return bx;
    }

    private void drawToggle(GuiGraphicsExtractor g, int mx, int my, int x, int y, boolean on, Runnable action) {
        if (mx >= x && mx < x + TOGGLE_W && my >= y && my < y + TOGGLE_H) {
            Rounded.fill(g, x - 2, y - 2, TOGGLE_W + 4, TOGGLE_H + 4, 8, HALO);
        }
        Rounded.fill(g, x, y, TOGGLE_W, TOGGLE_H, 6, on ? Ui.ACCENT : Ui.BTN_HOVER);
        Rounded.fill(g, on ? x + TOGGLE_W - 11 : x + 1, y + 1, 10, 10, 5, Ui.WHITE);
        clickable(x, y, TOGGLE_W, TOGGLE_H, action);
    }

    private void clickable(int x, int y, int w, int h, Runnable action) {
        list.clickable(x, y, w, h, action);
    }

    private int textY(int rowY) { return rowY + (ROW_H - ui.lineH() + 3) / 2; }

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

    private Setting.Action confirming; // clicked once, waiting for the second click
    private long confirmUntil;

    /** Keeps what was typed in a number box. */
    private void finishEditing() {
        if (editing == null) return;
        editing.parse(editText);
        editing = null;
        ConfigManager.save();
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
        finishEditing(); // clicking anywhere else keeps the number
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            double mx = event.x(), my = event.y();
            searchFocused = false;
            if (ui.click(mx, my)) return true;
            if (inContent(my)) {
                for (SliderHit s : sliderHits) {
                    if (s.contains(mx, my)) { dragging = s; applySlider(mx); return true; }
                }
                if (list.click(mx, my)) return true;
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
            if (key == InputConstants.KEY_DELETE) listening.bind(InputConstants.UNKNOWN);
            else if (key != InputConstants.KEY_ESCAPE) listening.bind(InputConstants.getKey(event));
            swallowChar = key != InputConstants.KEY_ESCAPE && key != InputConstants.KEY_DELETE;
            listening = null;
            return true;
        }
        if (editing != null) {
            if (key == InputConstants.KEY_ESCAPE) editing = null; // leaves the old number
            else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) finishEditing();
            else if (key == InputConstants.KEY_BACKSPACE && !editText.isEmpty()) editText = editText.substring(0, editText.length() - 1);
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE && (searchFocused || searching())) {
            query = "";
            searchFocused = false;
            scroll = 0;
            return true;
        }
        if (key == InputConstants.KEY_BACKSPACE && (searchFocused || searching())) {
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
        if (editing != null) {
            if ((cp >= '0' && cp <= '9' || cp == '.' || cp == ',') && editText.length() < 8) editText += (char) cp;
            return true;
        }
        // typing anywhere else starts a search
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
