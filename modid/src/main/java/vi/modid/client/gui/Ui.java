package vi.modid.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * The shared look of the mod's menus, taken from the Shard Planner: a rounded dark panel, rounded chips with a
 * blue underline when picked, card rows, smaller text on large GUI scales and a rounded scrollbar.
 * A screen keeps one Ui, calls {@link #begin} at the top of each frame and {@link #click} from mouseClicked.
 */
public final class Ui {
    public static final int BG = 0xF8101018, ACCENT = 0xFF4FC3F7, WHITE = 0xFFFFFFFF, LIGHT = 0xFFDDDDDD,
            GRAY = 0xFF8E8EA4, DIVIDER = 0xFF33334A, CARD = 0xFF1E1E2A, CARD_HOVER = 0xFF262636,
            TAB_SEL = 0xFF2A2A3C, BTN = 0xFF2E2E42, BTN_HOVER = 0xFF44445E, RED = 0xFFFF6B6B, GREEN = 0xFF55E07A;
    public static final int CHIP_H = 14, GAP = 3, PAD = 8;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private final List<Hit> hits = new ArrayList<>();
    private Font font;
    /** Text scale for body text: one screen pixel less per font pixel at GUI scale 3 and up. */
    private float small = 1f;

    /** Call first every frame. */
    public void begin() {
        Minecraft mc = Minecraft.getInstance();
        font = mc.font;
        int gui = Math.max(1, (int) mc.getWindow().getGuiScale());
        small = gui >= 3 ? (gui - 1f) / gui : 1f;
        hits.clear();
    }

    /** Height to give one line of body text. */
    public int lineH() { return (int) Math.ceil(10 * small) + 1; }

    /** The window behind everything, with a thin edge. */
    public void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        Rounded.fill(g, x - 1, y - 1, w + 2, h + 2, 13, DIVIDER);
        Rounded.fill(g, x, y, w, h, 12, BG);
    }

    /** A screen's title, full size in the accent colour. */
    public void title(GuiGraphicsExtractor g, String title, int x, int y) {
        g.text(Minecraft.getInstance().font, title, x, y, ACCENT);
    }

    /** A row or card. */
    public void card(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hover) {
        Rounded.fill(g, x, y, w, h, 4, hover ? CARD_HOVER : CARD);
    }

    public int width(String s) { return (int) Math.ceil(Minecraft.getInstance().font.width(s) * small); }

    public void text(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(small, small);
        g.text(Minecraft.getInstance().font, s, 0, 0, color);
        g.pose().popMatrix();
    }

    /** Body text split into lines no wider than {@code maxW}. */
    public List<FormattedCharSequence> wrap(String s, int maxW) {
        return Minecraft.getInstance().font.split(Component.literal(s), (int) (Math.max(1, maxW) / small));
    }

    /** One line from {@link #wrap}. */
    public void text(GuiGraphicsExtractor g, FormattedCharSequence s, int x, int y, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(small, small);
        g.text(Minecraft.getInstance().font, s, 0, 0, color);
        g.pose().popMatrix();
    }

    public void textRight(GuiGraphicsExtractor g, String s, int right, int y, int color) {
        text(g, s, right - width(s), y, color);
    }

    /** Draws the whole text, squeezed smaller when the room is short, so nothing is cut off. */
    public void whole(GuiGraphicsExtractor g, String s, int x, int y, int maxW, int color) {
        int w = width(s);
        float scale = w <= maxW || w == 0 ? small : small * Math.max(1, maxW) / w;
        g.pose().pushMatrix();
        g.pose().translate(x, y + (small - scale) * 4);
        g.pose().scale(scale, scale);
        g.text(Minecraft.getInstance().font, s, 0, 0, color);
        g.pose().popMatrix();
    }

    public int chipWidth(String label) { return width(label) + 10; }

    /** A rounded button. {@code selected} gives it the underline used by tabs. */
    public void chip(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, String label, boolean selected,
                     Runnable action) {
        boolean over = mx >= x && mx < x + w && my >= y && my < y + CHIP_H;
        Rounded.fill(g, x, y, w, CHIP_H, 6, over ? BTN_HOVER : selected ? TAB_SEL : BTN);
        if (selected) Rounded.fill(g, x + 5, y + CHIP_H - 2, w - 10, 2, 1, ACCENT);
        text(g, label, x + (w - width(label)) / 2, y + (CHIP_H - (int) (8 * small)) / 2, selected ? ACCENT : WHITE);
        hits.add(new Hit(x, y, w, CHIP_H, action));
    }

    /** A chip as wide as its label whose right edge is {@code right}; returns the x where it starts. */
    public int chipRight(GuiGraphicsExtractor g, int mx, int my, int right, int y, String label, Runnable action) {
        int w = chipWidth(label);
        chip(g, mx, my, right - w, y, w, label, false, action);
        return right - w;
    }

    /** Makes any area clickable, for rows. */
    public void clickable(int x, int y, int w, int h, Runnable action) {
        hits.add(new Hit(x, y, w, h, action));
    }

    /** Runs whatever is under a left click. Returns false when nothing is. */
    public boolean click(double mx, double my) {
        for (int i = hits.size() - 1; i >= 0; i--) { // drawn last is on top
            Hit h = hits.get(i);
            if (h.contains(mx, my)) {
                h.action().run();
                return true;
            }
        }
        return false;
    }

    /** A rounded scrollbar down the right side of a list; draws nothing when it all fits. */
    public void scrollbar(GuiGraphicsExtractor g, int x, int top, int view, int total, int scroll) {
        int max = total - view;
        if (max <= 0 || view <= 0) return;
        int thumb = Math.min(view, Math.max(14, view * view / total));
        Rounded.fill(g, x, top, 4, view, 2, DIVIDER);
        Rounded.fill(g, x, top + (view - thumb) * Math.max(0, Math.min(max, scroll)) / max, 4, thumb, 2, ACCENT);
    }
}
