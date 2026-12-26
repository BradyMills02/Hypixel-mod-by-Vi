package vi.modid.hud;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * A HUD panel in the same style as the Diana panels: coloured title, small plain text tags on the right of
 * the header, then rows of up to four columns (first left-aligned, the rest right-aligned) with thin dividers.
 * Tags and link rows can have a click action: when the panel is drawn on top of an open inventory they are
 * underlined under the mouse. There is no box behind it unless box() asks for one.
 */
public final class Panel {
    public static final int WHITE = 0xFFFFFFFF, GRAY = 0xFF9A9A9A, LABEL = 0xFFBBBBBB, ORANGE = 0xFFFFAA00,
            GREEN = 0xFF55FF55, RED = 0xFFFF5555, AQUA = 0xFF55FFFF, BLUE = 0xFF4FC3F7, GOLD = 0xFFFFD54F,
            PURPLE = 0xFFAA55FF, LIME = 0xFF8BC34A;
    private static final int DIVIDER = 0x50FFFFFF, BAR_BG = 0xFF3A3A3A,
            BOX_BG = 0xC80E0E10;
    private static final int PAD = 5, GAP = 10, LINE_H = 11, HEADER_H = 18, MAX_COLS = 4;

    private sealed interface Row permits Cells, Divider, Note, Link, Bar {}
    private record Cells(String[] text, int[] color) implements Row {}
    private record Divider() implements Row {}
    private record Note(String text, int color) implements Row {}
    private record Link(String text, int color, Runnable onClick) implements Row {}
    private record Bar(double fraction, String right, int color) implements Row {}
    private record Tag(String text, int color, Runnable onClick) {}

    private final String title;
    private final int titleColor;
    private boolean box;
    private final ItemStack icon;
    private final List<Tag> tags = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();

    public Panel(String title, int titleColor, ItemStack icon) {
        this.title = title; this.titleColor = titleColor; this.icon = icon;
    }

    /** A dark box behind the panel, with a thin line in the title's colour on top. */
    public Panel box(boolean on) { box = on; return this; }

    /** A tag box in the header. onClick may be null; with an action it can be clicked over inventories. */
    public Panel tag(String text, Runnable onClick) { tags.add(new Tag(text, GRAY, onClick)); return this; }

    public Panel tag(String text, int color, Runnable onClick) { tags.add(new Tag(text, color, onClick)); return this; }

    public Panel row(int[] colors, String... text) { rows.add(new Cells(text, colors)); return this; }

    public Panel line(String label, int labelColor, String mid, int midColor, String right, int rightColor) {
        return row(new int[]{labelColor, midColor, rightColor}, label, mid, right);
    }

    public Panel note(String text, int color) { rows.add(new Note(text, color)); return this; }

    /** A line of text that can be clicked over inventories (underlined under the mouse). */
    public Panel link(String text, int color, Runnable onClick) { rows.add(new Link(text, color, onClick)); return this; }

    /** A progress bar with a short text on its right. */
    public Panel bar(double fraction, String right, int color) { rows.add(new Bar(fraction, right, color)); return this; }

    public Panel divider() {
        if (!rows.isEmpty() && !(rows.get(rows.size() - 1) instanceof Divider)) rows.add(new Divider());
        return this;
    }

    public boolean isEmpty() { return rows.isEmpty(); }

    public HudWidget.Content build() {
        Font font = Minecraft.getInstance().font;
        boolean buttons = HudManager.interactiveFrame();
        int[] colW = new int[MAX_COLS];
        int noteW = 0;
        for (Row r : rows) {
            if (r instanceof Cells c) {
                for (int i = 0; i < c.text().length && i < MAX_COLS; i++)
                    if (c.text()[i] != null) colW[i] = Math.max(colW[i], font.width(c.text()[i]));
            } else if (r instanceof Note n) noteW = Math.max(noteW, font.width(n.text()));
            else if (r instanceof Link l) noteW = Math.max(noteW, font.width(l.text()));
        }
        int body = colW[0];
        for (int i = 1; i < MAX_COLS; i++) if (colW[i] > 0) body += GAP + colW[i];
        body = Math.max(body, noteW);
        int iconW = icon != null && !icon.isEmpty() ? 18 : 0;
        int tagsW = 0;
        for (Tag t : tags) tagsW += font.width(t.text()) + 6 + 3;
        int head = iconW + font.width(title) + (tags.isEmpty() ? 0 : GAP + tagsW);
        int width = Math.max(Math.max(body, head), 90) + PAD * 2;
        int height = HEADER_H;
        for (Row r : rows) height += r instanceof Divider ? 5 : LINE_H;
        final int w = width, h = height + PAD - 2;

        // tag positions (right to left)
        final int[][] tagBox = new int[tags.size()][];
        int x2 = w - PAD + 1;
        for (int i = tags.size() - 1; i >= 0; i--) {
            int tw = font.width(tags.get(i).text()) + 6;
            tagBox[i] = new int[]{x2 - tw, 2, x2, 15};
            x2 -= tw + 3;
        }

        return new HudWidget.Content() {
            public int width() { return w; }
            public int height() { return h; }

            public void draw(GuiGraphicsExtractor g) {
                if (box) {
                    g.fill(0, 0, w, h, BOX_BG);
                    g.fill(0, 0, w, 1, titleColor);
                }
                int tx = PAD;
                if (iconW > 0) { g.item(icon, PAD - 1, 1); tx += iconW; }
                g.text(font, title, tx, 5, titleColor);
                for (int i = 0; i < tags.size(); i++) {
                    Tag t = tags.get(i);
                    int[] b = tagBox[i];
                    boolean over = buttons && t.onClick() != null && HudManager.hovered(b[0], b[1], b[2], b[3]);
                    g.text(font, t.text(), b[0] + 3, 5, over ? WHITE : t.color());
                    if (over) g.fill(b[0] + 3, 14, b[2] - 3, 15, WHITE);
                }
                int y = HEADER_H;
                int[] right = new int[MAX_COLS];
                int lastCol = 0;
                for (int i = 1; i < MAX_COLS; i++) if (colW[i] > 0) lastCol = i;
                if (lastCol > 0) {
                    right[lastCol] = w - PAD;
                    for (int i = lastCol - 1; i >= 1; i--) right[i] = right[i + 1] - (colW[i + 1] > 0 ? colW[i + 1] + GAP : 0);
                }
                for (Row r : rows) {
                    if (r instanceof Divider) {
                        g.fill(PAD, y + 1, w - PAD, y + 2, DIVIDER);
                        y += 5;
                        continue;
                    }
                    if (r instanceof Link l) {
                        int lw = font.width(l.text());
                        g.text(font, l.text(), PAD, y, l.color());
                        if (buttons && HudManager.hovered(PAD, y - 1, PAD + lw, y + LINE_H - 1))
                            g.fill(PAD, y + 9, PAD + lw, y + 10, l.color());
                    } else if (r instanceof Bar b) {
                        int rw = font.width(b.right());
                        int end = w - PAD - rw - 6;
                        g.fill(PAD, y + 2, end, y + 6, BAR_BG);
                        g.fill(PAD, y + 2, PAD + (int) ((end - PAD) * Math.max(0, Math.min(1, b.fraction()))), y + 6, b.color());
                        g.text(font, b.right(), w - PAD - rw, y, WHITE);
                    } else if (r instanceof Note n) {
                        g.text(font, n.text(), PAD, y, n.color());
                    } else if (r instanceof Cells c) {
                        for (int i = 0; i < c.text().length && i < MAX_COLS; i++) {
                            String s = c.text()[i];
                            if (s == null || s.isEmpty()) continue;
                            int col = c.color()[Math.min(i, c.color().length - 1)];
                            int x = i == 0 ? PAD : right[i] - font.width(s);
                            g.text(font, s, x, y, col);
                        }
                    }
                    y += LINE_H;
                }
            }

            public boolean click(double x, double y, int button) {
                boolean left = button == InputConstants.MOUSE_BUTTON_LEFT;
                for (int i = 0; i < tags.size(); i++) {
                    int[] b = tagBox[i];
                    Runnable r = tags.get(i).onClick();
                    if (r != null && x >= b[0] - 1 && x < b[2] + 1 && y >= b[1] - 1 && y < b[3] + 1) {
                        if (left) r.run();
                        return true;
                    }
                }
                int top = HEADER_H;
                for (Row r : rows) {
                    int rowH = r instanceof Divider ? 5 : LINE_H;
                    if (r instanceof Link l && x >= PAD && x < PAD + font.width(l.text()) && y >= top - 1 && y < top + rowH - 1) {
                        if (left) l.onClick().run();
                        return true;
                    }
                    top += rowH;
                }
                return false;
            }
        };
    }
}
