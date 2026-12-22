package vi.modid.hud;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.client.gui.SkyHubScreen;
import vi.modid.core.ConfigManager;
import vi.modid.skyblock.SkyBlockLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Drag widgets to move them, scroll the mouse wheel over one to resize it. Esc returns to the menu.
 * While dragging, a widget snaps to the screen edges, the screen centre and the edges of other widgets
 * when it comes within a few pixels (a blue guide line shows the snap).
 * <p>
 * The bar at the top filters which panels are shown by where they pop up (an island, or "Here" for the
 * island you're on now) and when (always, while fishing, pop-ups, ...). "List" shows every panel that
 * passes the filter, grouped by place; click a name to highlight that panel. H hides the bar.
 */
public class HudEditorScreen extends Screen {
    private HudWidget dragged;
    private int grabX, grabY;
    private static final int SNAP = 4;
    private int guideX = -1, guideY = -1; // screen x / y of the active snap guide, -1 = none

    // filter state, kept while the game runs so reopening Edit HUD remembers it
    private static HudWidget.Where place;       // null = every place
    private static boolean here;                // filter by the island you're on now
    private static HudWidget.When timing;       // null = any time
    private static boolean withAnywhere = true; // with a place picked, also show panels that show anywhere
    private static boolean showList, barHidden;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }
    private final List<Hit> hits = new ArrayList<>();
    private int barBottom;
    private HudWidget highlighted;
    private long highlightUntil;

    public HudEditorScreen() { super(Component.literal("Edit HUD")); }

    /** Opens straight into the editor with one specific panel flashed, for a feature's own "Move" button. */
    public HudEditorScreen(HudWidget focus) {
        this();
        highlighted = focus;
        highlightUntil = System.currentTimeMillis() + 4000;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void removed() { ConfigManager.save(); }

    @Override public void onClose() { Minecraft.getInstance().setScreenAndShow(new SkyHubScreen()); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        g.fill(0, 0, width, height, 0x60000000);
        HudManager.renderAll(g, true, HudEditorScreen::shown);
        boolean flash = highlighted != null && System.currentTimeMillis() < highlightUntil;
        for (HudWidget w : visible()) {
            int c = (w == dragged || over(w, mx, my)) ? 0xFF4FC3F7 : 0xFF888899;
            if (flash && w == highlighted && (System.currentTimeMillis() / 250) % 2 == 0) c = 0xFFFFD54F;
            g.fill(w.bx - 1, w.by - 1, w.bx + w.bw + 1, w.by, c);
            g.fill(w.bx - 1, w.by + w.bh, w.bx + w.bw + 1, w.by + w.bh + 1, c);
            g.fill(w.bx - 1, w.by, w.bx, w.by + w.bh, c);
            g.fill(w.bx + w.bw, w.by, w.bx + w.bw + 1, w.by + w.bh, c);
            if (over(w, mx, my) || w == dragged) {
                String label = w.name + "  " + String.format("%.1fx", w.scale.get());
                String info = describe(w);
                int ly = w.by - 22 < barBottom ? w.by + w.bh + 2 : w.by - 22;
                g.fill(w.bx - 1, ly - 1, w.bx + Math.max(font.width(label), font.width(info)) + 1, ly + 20, 0xB0000000);
                g.text(font, label, w.bx, ly, 0xFFFFFFFF);
                g.text(font, info, w.bx, ly + 10, 0xFFAAAAAA);
            }
        }
        if (dragged != null && guideX >= 0) g.fill(guideX, 0, guideX + 1, height, 0xFF4FC3F7);
        if (dragged != null && guideY >= 0) g.fill(0, guideY, width, guideY + 1, 0xFF4FC3F7);
        hits.clear();
        int previousBarBottom = barBottom;
        barBottom = 0;
        if (!barHidden) {
            // backdrop sized to last frame's measured height (one frame stale, invisible in
            // practice) so the filter bar reads as one toolbar instead of chips floating
            // directly on the gameplay view behind them
            g.fill(0, 0, width, previousBarBottom, 0x90101018);
            g.fill(0, previousBarBottom, width, previousBarBottom + 1, 0xFF3A3A50);
            drawBar(g);
        }
        if (showList && !barHidden) drawList(g, mx, my);
        String help = "Drag to move (snaps to edges)  |  Scroll over a panel to resize  |  H: "
                + (barHidden ? "show" : "hide") + " filter bar  |  Esc to go back";
        g.fill(0, height - 13, width, height, 0x90000000);
        g.text(font, help, (width - font.width(help)) / 2, height - 11, 0xFFFFFFFF);
    }

    // ------------------------------------------------------------------ filter

    /** True if a panel passes the Where / When filter. */
    private static boolean shown(HudWidget w) {
        if (timing != null && w.timing() != timing) return false;
        if (here) {
            String island = SkyBlockLocation.island();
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

    private static List<HudWidget> visible() {
        List<HudWidget> out = new ArrayList<>();
        for (HudWidget w : HudManager.widgets()) if (shown(w)) out.add(w);
        return out;
    }

    private static String describe(HudWidget w) {
        StringBuilder sb = new StringBuilder();
        for (HudWidget.Where p : w.places()) { if (!sb.isEmpty()) sb.append(", "); sb.append(p.label); }
        sb.append("  \u00b7  ").append(w.timing().label);
        if (w.isInteractive()) sb.append("  \u00b7  also over inventories");
        return sb.toString();
    }

    private void drawBar(GuiGraphicsExtractor g) {
        int[] pos = {4, 4};
        label(g, pos, "Where:");
        chip(g, pos, "All", place == null && !here, () -> { place = null; here = false; });
        String island = SkyBlockLocation.island();
        chip(g, pos, island.isEmpty() ? "Here (not on SkyBlock)" : "Here: " + island, here, () -> { here = true; place = null; });
        for (HudWidget.Where p : HudWidget.Where.values()) {
            chip(g, pos, p.label, !here && place == p, () -> { place = p; here = false; });
        }
        if (here || (place != null && place != HudWidget.Where.ANYWHERE)) {
            chip(g, pos, withAnywhere ? "+ Anywhere panels: on" : "+ Anywhere panels: off", withAnywhere,
                    () -> withAnywhere = !withAnywhere);
        }
        newRow(pos);
        pos[1] += 3; // breathing room between the Where and When sections
        label(g, pos, "When:");
        chip(g, pos, "Any time", timing == null, () -> timing = null);
        for (HudWidget.When t : HudWidget.When.values()) chip(g, pos, t.label, timing == t, () -> timing = t);
        newRow(pos);
        pos[1] += 3; // breathing room before the status row
        chip(g, pos, showList ? "Hide list" : "Show list", showList, () -> showList = !showList);
        int count = visible().size(), total = HudManager.widgets().size();
        label(g, pos, "Showing " + count + " of " + total + " panels");
        barBottom = pos[1] + 13 + 2;
    }

    private void newRow(int[] pos) { pos[0] = 4; pos[1] += 14; }

    private void label(GuiGraphicsExtractor g, int[] pos, String text) {
        int w = font.width(text);
        if (pos[0] + w > width - 4) newRow(pos);
        g.fill(pos[0] - 2, pos[1], pos[0] + w + 2, pos[1] + 12, 0x90000000);
        g.text(font, text, pos[0], pos[1] + 2, 0xFFDDDDDD);
        pos[0] += w + 6;
    }

    private void chip(GuiGraphicsExtractor g, int[] pos, String text, boolean on, Runnable action) {
        int w = font.width(text) + 8;
        if (pos[0] + w > width - 4) newRow(pos);
        int x = pos[0], y = pos[1];
        g.fill(x, y, x + w, y + 12, on ? 0xFF4FC3F7 : 0xD0202028);
        g.fill(x, y + 11, x + w, y + 12, on ? 0xFF2A8FC0 : 0xFF444455);
        g.text(font, text, x + 4, y + 2, on ? 0xFF0D2B45 : 0xFFFFFFFF);
        hits.add(new Hit(x, y, w, 12, action));
        pos[0] += w + 3;
    }

    /** The panels that pass the filter, grouped under their first place and sorted by when, then name. */
    private void drawList(GuiGraphicsExtractor g, int mx, int my) {
        List<HudWidget> list = visible();
        list.sort(Comparator.comparingInt((HudWidget w) -> w.places()[0].ordinal())
                .thenComparingInt(w -> w.timing().ordinal())
                .thenComparing(w -> w.name));
        int colW = 0;
        for (HudWidget w : list) colW = Math.max(colW, font.width(w.name + "  " + w.timing().label) + 14);
        for (HudWidget.Where p : HudWidget.Where.values()) colW = Math.max(colW, font.width(p.label) + 8);
        int x = width - colW - 6, y = barBottom + 4;
        int rows = list.size();
        HudWidget.Where group = null;
        for (HudWidget w : list) if (w.places()[0] != group) { group = w.places()[0]; rows++; }
        g.fill(x - 4, y - 4, x + colW + 4, y + rows * 11 + 2, 0xC0101018);
        group = null;
        for (HudWidget w : list) {
            if (w.places()[0] != group) {
                group = w.places()[0];
                g.text(font, group.label, x, y, 0xFF4FC3F7);
                y += 11;
            }
            boolean hover = mx >= x && mx < x + colW && my >= y - 1 && my < y + 10;
            if (hover) g.fill(x + 4, y - 1, x + colW, y + 10, 0x40FFFFFF);
            g.text(font, w.name, x + 8, y, 0xFFFFFFFF);
            g.text(font, w.timing().label, x + colW - font.width(w.timing().label), y, 0xFF999999);
            HudWidget target = w;
            hits.add(new Hit(x + 4, y - 1, colW - 4, 11, () -> {
                highlighted = target;
                highlightUntil = System.currentTimeMillis() + 2000;
            }));
            y += 11;
        }
        if (list.isEmpty()) g.text(font, "No panels here", x, y, 0xFF999999);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_H) { barHidden = !barHidden; return true; }
        return super.keyPressed(event);
    }

    private static boolean over(HudWidget w, double mx, double my) {
        return mx >= w.bx && mx < w.bx + w.bw && my >= w.by && my < w.by + w.bh;
    }

    private HudWidget pick(double mx, double my) {
        var list = visible();
        for (int i = list.size() - 1; i >= 0; i--) if (over(list.get(i), mx, my)) return list.get(i);
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (Hit h : hits) if (h.contains(event.x(), event.y())) { h.action().run(); return true; }
            HudWidget w = pick(event.x(), event.y());
            if (w != null) {
                dragged = w;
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
        for (HudWidget o : visible()) if (o != dragged && o.bw > 0) { lines.add(o.bx); lines.add(o.bx + o.bw); }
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
        for (HudWidget o : visible()) if (o != dragged && o.bh > 0) { lines.add(o.by); lines.add(o.by + o.bh); }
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
        if (dragged != null) { dragged = null; guideX = -1; guideY = -1; ConfigManager.save(); return true; }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        for (Hit h : hits) if (h.contains(mx, my)) return false;
        HudWidget w = pick(mx, my);
        if (w == null) return false;
        double v = Math.round((w.scale.get() + Math.signum(scrollY) * 0.1) * 10) / 10.0;
        w.scale.set(Math.max(0.5, Math.min(3.0, v)));
        return true;
    }
}
