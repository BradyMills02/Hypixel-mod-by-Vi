package vi.modid.hud;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.client.gui.Rounded;
import vi.modid.client.gui.SkyHubScreen;
import vi.modid.client.gui.Ui;
import vi.modid.core.ConfigManager;
import vi.modid.skyblock.SkyBlockLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Drag panels to move them, scroll the mouse wheel over one to resize it. Esc returns to the menu.
 * While dragging, a panel snaps to the screen edges, the screen centre and the edges of the other panels
 * on screen when it comes within a few pixels (a blue guide line shows the snap).
 * <p>
 * A list at the side holds every panel that passes the Where / When filter and the search. Only the picked,
 * hovered, dragged and ticked panels are drawn with their sample content, so they do not pile up. "Outlines"
 * also draws the rest of the list as faint named boxes. H hides the list, and it gets out of the way by itself
 * while a panel is being dragged.
 */
public class HudEditorScreen extends Screen {
    private static final int SNAP = 4, SIDE_W = 150, ROW = 13, OUTLINE = 0x50FFFFFF;

    private HudWidget dragged;
    private boolean moved; // the dragged panel has really moved, so the list is hidden
    private int grabX, grabY;
    private int guideX = -1, guideY = -1; // screen x / y of the active snap guide, -1 = none

    // filter and list state, kept while the game runs so reopening Edit HUD remembers it
    private static HudWidget.Where place;       // null = every place (unless here)
    private static boolean here = true;         // filter by the island you're on now
    private static HudWidget.When timing;       // null = any time
    private static boolean withAnywhere = true; // with a place picked, also show panels that show anywhere
    private static boolean outlines, barHidden, leftSide;
    private static final Set<HudWidget> ticked = new HashSet<>();

    private final Ui ui = new Ui();
    private HudWidget picked, hovered;
    private final Set<HudWidget> onScreen = new LinkedHashSet<>(); // drawn last frame, bottom first
    private String search = "";
    private boolean typing;
    private int scroll, maxScroll;
    private int sideX, sideW, sideH; // the list's box; sideW 0 while it is hidden
    private long flashUntil;
    private boolean reveal; // scroll the list to the picked panel and move the list off it

    private record Option(String label, boolean selected, Runnable action) {}
    private record MenuHit(int y, Runnable action) {}
    private int menu; // 0 none, 1 where, 2 when
    private int menuX, menuY, menuW, itemH;
    private final List<MenuHit> menuHits = new ArrayList<>();

    public HudEditorScreen() { super(Component.literal("Edit HUD")); }

    /** Opens straight into the editor with one specific panel picked and flashed, for a feature's own "Move" button. */
    public HudEditorScreen(HudWidget focus) {
        this();
        picked = focus;
        reveal = true;
        flashUntil = System.currentTimeMillis() + 4000;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void added() {
        super.added();
        minecraft.textInputManager().startTextInput(this);
    }

    @Override public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        ConfigManager.save();
        super.removed();
    }

    @Override public void onClose() { Minecraft.getInstance().setScreenAndShow(new SkyHubScreen()); }

    // ------------------------------------------------------------------ drawing

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        g.fill(0, 0, width, height, 0x80000000);
        ui.begin();
        for (HudWidget w : HudManager.widgets()) HudManager.measure(w);
        List<HudWidget> list = listed();

        sideW = barHidden || dragged != null && moved ? 0 : Math.min(SIDE_W, width - 12);
        sideH = height - 8;
        if (reveal && picked != null) {
            dockAwayFrom(picked);
        }
        sideX = leftSide ? 4 : width - sideW - 4;

        // what the mouse is on: a list row (worked out below) or a panel on screen
        HudWidget onPanel = menu == 0 && !overSide(mx, my) ? pick(mx, my) : null;
        HudWidget onRow = menu == 0 && overSide(mx, my) ? rowAt(list, my) : null;
        hovered = onPanel != null ? onPanel : onRow;

        drawPanels(g, list);
        if (dragged != null && guideX >= 0) g.fill(guideX, 0, guideX + 1, height, Ui.ACCENT);
        if (dragged != null && guideY >= 0) g.fill(0, guideY, width, guideY + 1, Ui.ACCENT);
        HudWidget labelled = dragged != null ? dragged : onPanel != null ? onPanel : onScreen.contains(picked) ? picked : null;
        if (labelled != null) label(g, labelled);

        if (sideW > 0) {
            g.nextStratum(); // above panels and their icons
            side(g, menu == 0 ? mx : -1, menu == 0 ? my : -1, list);
        } else if (barHidden) {
            String hint = "H shows the list. Esc goes back.";
            int w = ui.width(hint) + 12, x = (width - w) / 2, y = height - ui.lineH() - 8;
            g.nextStratum();
            Rounded.fill(g, x, y, w, ui.lineH() + 4, 6, Ui.BG);
            ui.text(g, hint, x + 6, y + 3, Ui.LIGHT);
        }
        if (menu != 0 && sideW > 0) menu(g, mx, my);
    }

    /** Outlines first, then ticked, hovered, picked and dragged panels with their sample content. */
    private void drawPanels(GuiGraphicsExtractor g, List<HudWidget> list) {
        onScreen.clear();
        Set<HudWidget> full = new LinkedHashSet<>();
        for (HudWidget w : HudManager.widgets()) if (ticked.contains(w) && shown(w)) full.add(w);
        for (HudWidget w : new HudWidget[] {hovered, picked, dragged}) {
            if (w != null) { full.remove(w); full.add(w); }
        }
        full.removeIf(w -> w.bw <= 0);
        if (outlines) {
            for (HudWidget w : list) {
                if (w.bw <= 0 || full.contains(w)) continue;
                border(g, w, OUTLINE);
                if (w.bh >= 9) ui.whole(g, w.name, w.bx + 2, w.by + 1, w.bw - 4, 0x90FFFFFF);
                onScreen.add(w);
            }
        }
        boolean flash = System.currentTimeMillis() < flashUntil && (System.currentTimeMillis() / 250) % 2 == 0;
        for (HudWidget w : full) {
            g.nextStratum();
            HudManager.renderAll(g, true, o -> o == w);
            boolean strong = w == picked || w == dragged || w == hovered;
            border(g, w, flash && w == picked ? 0xFFFFD54F : strong ? Ui.ACCENT : Ui.GRAY);
            onScreen.add(w);
        }
    }

    private static void border(GuiGraphicsExtractor g, HudWidget w, int c) {
        g.fill(w.bx - 1, w.by - 1, w.bx + w.bw + 1, w.by, c);
        g.fill(w.bx - 1, w.by + w.bh, w.bx + w.bw + 1, w.by + w.bh + 1, c);
        g.fill(w.bx - 1, w.by, w.bx, w.by + w.bh, c);
        g.fill(w.bx + w.bw, w.by, w.bx + w.bw + 1, w.by + w.bh, c);
    }

    /** Name, size, where and when in a small box above (or below) the panel, kept on screen. */
    private void label(GuiGraphicsExtractor g, HudWidget w) {
        String name = w.name + "  " + String.format(Locale.ROOT, "%.1fx", w.scale.get());
        List<String> lines = new ArrayList<>(List.of(name));
        lines.addAll(wrap(describe(w), 190));
        int boxW = ui.width(name);
        for (String l : lines) boxW = Math.max(boxW, ui.width(l));
        boxW += 10;
        int boxH = lines.size() * ui.lineH() + 5;
        int x = Math.max(2, Math.min(w.bx, width - boxW - 2));
        int y = w.by - boxH - 3;
        if (y < 2) y = Math.min(w.by + w.bh + 3, height - boxH - 2);
        g.nextStratum();
        Rounded.fill(g, x, y, boxW, boxH, 4, Ui.BG);
        int ty = y + 3;
        for (int i = 0; i < lines.size(); i++) {
            ui.text(g, lines.get(i), x + 5, ty, i == 0 ? Ui.WHITE : Ui.GRAY);
            ty += ui.lineH();
        }
    }

    private void side(GuiGraphicsExtractor g, int mx, int my, List<HudWidget> list) {
        ui.panel(g, sideX, 4, sideW, sideH);
        int left = sideX + 6, right = sideX + sideW - 6, inner = right - left;
        ui.title(g, "Edit HUD", left + 1, 12);
        int x = ui.chipRight(g, mx, my, right, 8, "Back", this::onClose);
        ui.chipRight(g, mx, my, x - Ui.GAP, 8, leftSide ? ">>" : "<<", () -> leftSide = !leftSide);

        int y = 26;
        dropdown(g, mx, my, left, y, inner, "Where: " + whereLabel(), 1);
        y += Ui.CHIP_H + Ui.GAP;
        dropdown(g, mx, my, left, y, inner, "When: " + (timing == null ? "Any time" : timing.label), 2);
        y += Ui.CHIP_H + Ui.GAP;
        int half = (inner - Ui.GAP) / 2;
        ui.chip(g, mx, my, left, y, half, "Anywhere", withAnywhere, () -> { withAnywhere = !withAnywhere; scroll = 0; });
        ui.chip(g, mx, my, left + half + Ui.GAP, y, inner - half - Ui.GAP, "Outlines", outlines,
                () -> outlines = !outlines);
        y += Ui.CHIP_H + Ui.GAP;

        // search box
        Rounded.fill(g, left, y, inner, Ui.CHIP_H, 6, typing ? Ui.ACCENT : Ui.DIVIDER);
        Rounded.fill(g, left + 1, y + 1, inner - 2, Ui.CHIP_H - 2, 5, Ui.CARD);
        boolean caret = typing && (System.currentTimeMillis() / 500) % 2 == 0;
        String typed = search.isEmpty() && !typing ? "Search " + list.size() + " panels..." : search + (caret ? "_" : "");
        ui.whole(g, typed, left + 5, y + 3, inner - 10, search.isEmpty() && !typing ? Ui.GRAY : Ui.WHITE);
        ui.clickable(left, y, inner, Ui.CHIP_H, () -> typing = true);

        List<String> help = wrap("Pick a name to see it. Tick to keep it shown. Drag to move, scroll on it to resize. "
                + "H hides this list. Esc goes back.", inner);
        int helpTop = 4 + sideH - 4 - help.size() * ui.lineH();
        int ty = helpTop;
        for (String line : help) { ui.text(g, line, left, ty, Ui.GRAY); ty += ui.lineH(); }
        g.fill(left, helpTop - 4, right, helpTop - 3, Ui.DIVIDER);
        rows(g, mx, my, list, left, right, listTop(), helpTop - 7);
    }

    private static int listTop() { return 26 + 4 * (Ui.CHIP_H + Ui.GAP) + 1; }

    private int listBottom;

    /** Panel names under their first place. Each row remembers where it was for {@link #rowAt}. */
    private void rows(GuiGraphicsExtractor g, int mx, int my, List<HudWidget> list, int left, int right, int top,
                      int bottom) {
        listBottom = bottom;
        int view = bottom - top;
        if (view <= 0) return;
        int total = 0, pickedAt = -1;
        HudWidget.Where group = null;
        for (HudWidget w : list) {
            if (w.places()[0] != group) { group = w.places()[0]; total += ROW; }
            if (w == picked) pickedAt = total;
            total += ROW;
        }
        maxScroll = Math.max(0, total - view);
        if (reveal) {
            if (pickedAt >= 0) scroll = pickedAt - view / 2;
            reveal = false;
        }
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        if (list.isEmpty()) ui.text(g, "No panels here.", left + 2, top + 3, Ui.GRAY);

        int rowRight = right - 6, y = top - scroll;
        group = null;
        g.enableScissor(left, top, right, bottom);
        for (HudWidget w : list) {
            if (w.places()[0] != group) {
                group = w.places()[0];
                ui.text(g, group.label, left + 1, y + 3, Ui.ACCENT);
                y += ROW;
            }
            int clickTop = Math.max(y, top), clickH = Math.min(y + ROW - 1, bottom) - clickTop;
            if (clickH > 0) {
                boolean hover = w == hovered;
                Rounded.fill(g, left, y, rowRight - left, ROW - 1, 4,
                        w == picked ? Ui.TAB_SEL : hover ? Ui.CARD_HOVER : Ui.CARD);
                boolean tick = ticked.contains(w);
                Rounded.fill(g, left + 3, y + 2, 8, 8, 2, tick ? Ui.ACCENT : Ui.BTN_HOVER);
                if (!tick) Rounded.fill(g, left + 4, y + 3, 6, 6, 1, Ui.BG);
                ui.whole(g, HudManager.featureOff(w) ? w.name + " (off)" : w.name, left + 15, y + 2, rowRight - left - 18,
                        w == picked ? Ui.ACCENT : w.bw > 0 ? Ui.WHITE : Ui.GRAY);
                ui.clickable(left, clickTop, rowRight - left, clickH, () -> {
                    picked = picked == w ? null : w;
                    typing = false;
                    if (picked != null) dockAwayFrom(picked);
                });
                ui.clickable(left, clickTop, 13, clickH, () -> { if (!ticked.remove(w)) ticked.add(w); });
            }
            y += ROW;
        }
        g.disableScissor();
        ui.scrollbar(g, right - 4, top, view, total, scroll);
    }

    /** The panel whose list row is at this height, or null. */
    private HudWidget rowAt(List<HudWidget> list, double my) {
        if (my < listTop() || my >= listBottom) return null;
        int y = listTop() - scroll;
        HudWidget.Where group = null;
        for (HudWidget w : list) {
            if (w.places()[0] != group) { group = w.places()[0]; y += ROW; }
            if (my >= y && my < y + ROW) return w;
            y += ROW;
        }
        return null;
    }

    /** Moves the list to the other side when it would cover this panel. */
    private void dockAwayFrom(HudWidget w) {
        if (sideW <= 0 || w.bw <= 0) return;
        boolean covered = leftSide ? w.bx < sideW + 4 : w.bx + w.bw > width - sideW - 4;
        if (covered) leftSide = w.bx + w.bw / 2 > width / 2;
    }

    private boolean overSide(double mx, double my) {
        return sideW > 0 && mx >= sideX && mx < sideX + sideW && my >= 4 && my < 4 + sideH;
    }

    private void dropdown(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, String label, int which) {
        String text = label + " \u25bc";
        // a long island name is shortened to fit the chip
        while (ui.chipWidth(text) > w && label.length() > 8) {
            label = label.substring(0, label.length() - 1);
            text = label + ".. \u25bc";
        }
        ui.chip(g, mx, my, x, y, w, text, false, () -> { menu = which; typing = false; });
        if (menu == which) { menuX = x; menuY = y + Ui.CHIP_H + 2; menuW = w; }
    }

    private List<Option> options() {
        List<Option> out = new ArrayList<>();
        if (menu == 1) {
            String island = SkyBlockLocation.island();
            boolean useHere = here && !island.isEmpty();
            out.add(new Option("All places", !useHere && place == null, () -> { place = null; here = false; }));
            if (!island.isEmpty()) out.add(new Option("Here: " + island, useHere, () -> { here = true; place = null; }));
            for (HudWidget.Where p : HudWidget.Where.values()) {
                out.add(new Option(p.label, !useHere && place == p, () -> { place = p; here = false; }));
            }
        } else {
            out.add(new Option("Any time", timing == null, () -> timing = null));
            for (HudWidget.When t : HudWidget.When.values()) out.add(new Option(t.label, timing == t, () -> timing = t));
        }
        return out;
    }

    private void menu(GuiGraphicsExtractor g, int mx, int my) {
        List<Option> all = options();
        itemH = ui.lineH() + 2;
        int h = all.size() * itemH + 6;
        int y = Math.max(2, Math.min(menuY, height - h - 2));
        g.nextStratum();
        Rounded.fill(g, menuX - 1, y - 1, menuW + 2, h + 2, 7, Ui.DIVIDER);
        Rounded.fill(g, menuX, y, menuW, h, 6, Ui.BG | 0xFF000000);
        menuHits.clear();
        int iy = y + 3;
        for (Option o : all) {
            if (mx >= menuX && mx < menuX + menuW && my >= iy && my < iy + itemH) {
                Rounded.fill(g, menuX + 2, iy, menuW - 4, itemH, 4, Ui.BTN_HOVER);
            }
            ui.whole(g, o.label(), menuX + 6, iy + 2, menuW - 12, o.selected() ? Ui.ACCENT : Ui.WHITE);
            menuHits.add(new MenuHit(iy, o.action()));
            iy += itemH;
        }
    }

    private List<String> wrap(String s, int maxW) {
        List<String> out = new ArrayList<>();
        String line = "";
        for (String word : s.split(" ")) {
            String next = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && ui.width(next) > maxW) { out.add(line); line = word; }
            else line = next;
        }
        if (!line.isEmpty()) out.add(line);
        return out;
    }

    // ------------------------------------------------------------------ filter

    private static String whereLabel() {
        String island = SkyBlockLocation.island();
        if (here && !island.isEmpty()) return "Here: " + island;
        return place == null ? "All places" : place.label;
    }

    /** True if a panel passes the Where / When filter. */
    private static boolean shown(HudWidget w) {
        if (timing != null && w.timing() != timing) return false;
        String island = SkyBlockLocation.island();
        if (here && !island.isEmpty()) {
            for (HudWidget.Where p : w.places()) {
                if (p == HudWidget.Where.ANYWHERE) { if (withAnywhere) return true; }
                else if (p.covers(island)) return true;
            }
            return false;
        }
        if (place == null) return true;
        if (place == HudWidget.Where.ANYWHERE) return isAnywhere(w);
        for (HudWidget.Where p : w.places()) if (p == place) return true;
        return withAnywhere && isAnywhere(w);
    }

    private static boolean isAnywhere(HudWidget w) {
        for (HudWidget.Where p : w.places()) if (p == HudWidget.Where.ANYWHERE) return true;
        return false;
    }

    /** The panels that pass the filter and the search, sorted by place, when, then name. */
    private List<HudWidget> listed() {
        String q = search.trim().toLowerCase(Locale.ROOT);
        List<HudWidget> out = new ArrayList<>();
        for (HudWidget w : HudManager.widgets()) {
            if (shown(w) && w.name.toLowerCase(Locale.ROOT).contains(q)) out.add(w);
        }
        out.sort(Comparator.comparingInt((HudWidget w) -> w.places()[0].ordinal())
                .thenComparingInt(w -> w.timing().ordinal())
                .thenComparing(w -> w.name));
        return out;
    }

    private static String describe(HudWidget w) {
        StringBuilder sb = new StringBuilder();
        for (HudWidget.Where p : w.places()) { if (!sb.isEmpty()) sb.append(", "); sb.append(p.label); }
        sb.append("  \u00b7  ").append(w.timing().label);
        if (w.isInteractive()) sb.append("  \u00b7  also over inventories");
        return sb.toString();
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            if (menu != 0) { menu = 0; return true; }
            if (typing || !search.isEmpty()) { typing = false; search = ""; scroll = 0; return true; }
        }
        if (typing) {
            if (key == InputConstants.KEY_BACKSPACE && !search.isEmpty()) {
                search = search.substring(0, search.length() - 1);
                scroll = 0;
                return true;
            }
            if (key == InputConstants.KEY_RETURN) { typing = false; return true; }
        } else if (key == InputConstants.KEY_H) {
            barHidden = !barHidden;
            menu = 0;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (typing && event.isAllowedChatCharacter() && search.length() < 30) {
            search += event.codepointAsString();
            scroll = 0;
            return true;
        }
        return super.charTyped(event);
    }

    private static boolean over(HudWidget w, double mx, double my) {
        return mx >= w.bx && mx < w.bx + w.bw && my >= w.by && my < w.by + w.bh;
    }

    /** The topmost panel on screen under the mouse; hidden panels can't be grabbed. */
    private HudWidget pick(double mx, double my) {
        if (picked != null && onScreen.contains(picked) && over(picked, mx, my)) return picked;
        HudWidget found = null;
        for (HudWidget w : onScreen) if (over(w, mx, my)) found = w;
        return found;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        boolean left = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
        if (menu != 0) { // the menu takes the next click, wherever it is
            if (left && event.x() >= menuX && event.x() < menuX + menuW) {
                for (MenuHit h : menuHits) {
                    if (event.y() >= h.y() && event.y() < h.y() + itemH) { h.action().run(); scroll = 0; break; }
                }
            }
            menu = 0;
            return true;
        }
        if (left) {
            if (overSide(event.x(), event.y())) {
                typing = false;
                ui.click(event.x(), event.y());
                return true;
            }
            typing = false;
            HudWidget w = pick(event.x(), event.y());
            if (w != null) {
                dragged = w;
                picked = w;
                moved = false;
                grabX = (int) event.x() - w.bx;
                grabY = (int) event.y() - w.by;
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragged != null) {
            int px = (int) event.x() - grabX, py = (int) event.y() - grabY;
            if (!moved && px == dragged.bx && py == dragged.by) return true; // a click, not a drag yet
            moved = true;
            px = snapX(px);
            py = snapY(py);
            HudManager.moveTo(dragged, px, py);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    /** Snaps the dragged widget's left or right edge (or centre) to a nearby line. Remembers the guide to draw. */
    private int snapX(int px) {
        int w = dragged.bw;
        guideX = -1;
        int best = SNAP + 1, out = px;
        java.util.List<Integer> lines = new java.util.ArrayList<>(java.util.List.of(0, width / 2, width));
        for (HudWidget o : onScreen) if (o != dragged && o.bw > 0) { lines.add(o.bx); lines.add(o.bx + o.bw); }
        for (int line : lines) {
            int[][] cand = {{line, line}, {line - w, line}, {line - w / 2, line}}; // left edge, right edge, centre on the line
            for (int[] c : cand) {
                int d = Math.abs(px - c[0]);
                if (d < best) { best = d; out = c[0]; guideX = Math.min(width - 1, Math.max(0, c[1])); }
            }
        }
        return out;
    }

    private int snapY(int py) {
        int h = dragged.bh;
        guideY = -1;
        int best = SNAP + 1, out = py;
        java.util.List<Integer> lines = new java.util.ArrayList<>(java.util.List.of(0, height / 2, height));
        for (HudWidget o : onScreen) if (o != dragged && o.bh > 0) { lines.add(o.by); lines.add(o.by + o.bh); }
        for (int line : lines) {
            int[][] cand = {{line, line}, {line - h, line}, {line - h / 2, line}};
            for (int[] c : cand) {
                int d = Math.abs(py - c[0]);
                if (d < best) { best = d; out = c[0]; guideY = Math.min(height - 1, Math.max(0, c[1])); }
            }
        }
        return out;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragged != null) {
            if (moved) { // the list comes back now: put it on the other side if it would cover the panel
                sideW = Math.min(SIDE_W, width - 12);
                dockAwayFrom(dragged);
            }
            dragged = null;
            moved = false;
            guideX = -1;
            guideY = -1;
            ConfigManager.save();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        menu = 0;
        if (overSide(mx, my)) {
            scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 20)));
            return true;
        }
        HudWidget w = pick(mx, my);
        if (w == null) return false;
        double v = Math.round((w.scale.get() + Math.signum(scrollY) * 0.1) * 10) / 10.0;
        w.scale.set(Math.max(0.5, Math.min(3.0, v)));
        return true;
    }
}
