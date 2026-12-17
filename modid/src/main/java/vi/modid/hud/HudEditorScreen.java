package vi.modid.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.client.gui.SkyHubScreen;
import vi.modid.core.ConfigManager;

/**
 * Drag widgets to move them, scroll the mouse wheel over one to resize it. Esc returns to the menu.
 * While dragging, a widget snaps to the screen edges, the screen centre and the edges of other widgets
 * when it comes within a few pixels (a blue guide line shows the snap).
 */
public class HudEditorScreen extends Screen {
    private HudWidget dragged;
    private int grabX, grabY;
    private static final int SNAP = 4;
    private int guideX = -1, guideY = -1; // screen x / y of the active snap guide, -1 = none

    public HudEditorScreen() { super(Component.literal("Edit HUD")); }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void removed() { ConfigManager.save(); }

    @Override public void onClose() { Minecraft.getInstance().setScreenAndShow(new SkyHubScreen()); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        g.fill(0, 0, width, height, 0x60000000);
        HudManager.renderAll(g, true);
        for (HudWidget w : HudManager.widgets()) {
            int c = (w == dragged || over(w, mx, my)) ? 0xFF4FC3F7 : 0xFF888899;
            g.fill(w.bx - 1, w.by - 1, w.bx + w.bw + 1, w.by, c);
            g.fill(w.bx - 1, w.by + w.bh, w.bx + w.bw + 1, w.by + w.bh + 1, c);
            g.fill(w.bx - 1, w.by, w.bx, w.by + w.bh, c);
            g.fill(w.bx + w.bw, w.by, w.bx + w.bw + 1, w.by + w.bh, c);
            if (over(w, mx, my) || w == dragged) {
                String label = w.name + "  " + String.format("%.1fx", w.scale.get());
                g.text(font, label, w.bx, Math.max(2, w.by - 11), 0xFFFFFFFF);
            }
        }
        if (dragged != null && guideX >= 0) g.fill(guideX, 0, guideX + 1, height, 0xFF4FC3F7);
        if (dragged != null && guideY >= 0) g.fill(0, guideY, width, guideY + 1, 0xFF4FC3F7);
        String help = "Drag to move (snaps to edges)  |  Scroll over a widget to resize  |  Esc to go back";
        g.text(font, help, (width - font.width(help)) / 2, 6, 0xFFFFFFFF);
    }

    private static boolean over(HudWidget w, double mx, double my) {
        return mx >= w.bx && mx < w.bx + w.bw && my >= w.by && my < w.by + w.bh;
    }

    private HudWidget pick(double mx, double my) {
        var list = HudManager.widgets();
        for (int i = list.size() - 1; i >= 0; i--) if (over(list.get(i), mx, my)) return list.get(i);
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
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
        for (HudWidget o : HudManager.widgets()) if (o != dragged && o.bw > 0) { lines.add(o.bx); lines.add(o.bx + o.bw); }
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
        for (HudWidget o : HudManager.widgets()) if (o != dragged && o.bh > 0) { lines.add(o.by); lines.add(o.by + o.bh); }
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
        HudWidget w = pick(mx, my);
        if (w == null) return false;
        double v = Math.round((w.scale.get() + Math.signum(scrollY) * 0.1) * 10) / 10.0;
        w.scale.set(Math.max(0.5, Math.min(3.0, v)));
        return true;
    }
}
