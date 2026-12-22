package vi.modid.whatsnew;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** The popup itself: a rounded card with a colourful header. Escape is the same as Remind Me Later. */
class WhatsNewScreen extends Screen {
    private static final int BG = 0xFF14141F, CARD = 0xFF1E1E2E, CARD_EDGE = 0xFF2C2C42, WHITE = 0xFFFFFFFF,
            LIGHT = 0xFFE4E4F0, SOFT = 0xCCFFFFFF, TRACK = 0xFF2C2C42, LATER = 0xFF33334D, LATER_HOVER = 0xFF45456A;
    private static final int LEFT = 0xFF7B5CFF, RIGHT = 0xFF22C1C3; // header and Skip button gradient
    private static final int[] DOTS = {0xFF4FC3F7, 0xFFFF6FB5, 0xFFFFC857, 0xFF5EE29A, 0xFFB18CFF, 0xFFFF8A65};
    private static final int LINE_H = 11, CARD_PAD = 6, CARD_GAP = 5, HEADER_H = 46, BTN_W = 130, BTN_H = 22;

    private final WhatsNew.Entry entry;
    private final Screen parent;
    private int scroll, maxScroll;
    private int skipX, laterX, btnY, btnW;

    WhatsNewScreen(WhatsNew.Entry entry, Screen parent) {
        super(Component.literal("What's New"));
        this.entry = entry;
        this.parent = parent;
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);

        int pw = Math.min(width - 20, 380), ph = Math.min(height - 20, 270);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        rounded(g, px - 2, py - 2, pw + 4, ph + 4, 10, LEFT, RIGHT); // glowing edge
        rounded(g, px, py, pw, ph, 9, BG, BG);
        rounded(g, px + 6, py + 6, pw - 12, HEADER_H - 6, 7, LEFT, RIGHT);
        g.text(font, "✦  WHAT'S NEW", px + 16, py + 13, WHITE);
        g.text(font, entry.title(), px + 16, py + 27, SOFT);

        btnY = py + ph - BTN_H - 8;
        int top = py + HEADER_H + 7, bottom = btnY - 8;

        List<List<FormattedCharSequence>> wrapped = new ArrayList<>();
        int total = 0;
        for (String line : entry.lines()) {
            List<FormattedCharSequence> rows = font.split(Component.literal(line), pw - 56);
            wrapped.add(rows);
            total += rows.size() * LINE_H + CARD_PAD * 2 - 2 + CARD_GAP;
        }
        total -= CARD_GAP;
        maxScroll = Math.max(0, total - (bottom - top));
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        g.enableScissor(px, top, px + pw, bottom);
        int y = top - scroll, n = 0;
        for (List<FormattedCharSequence> rows : wrapped) {
            int h = rows.size() * LINE_H + CARD_PAD * 2 - 2;
            int color = DOTS[n++ % DOTS.length];
            rounded(g, px + 10, y, pw - 26, h, 6, CARD_EDGE, CARD_EDGE);
            rounded(g, px + 11, y + 1, pw - 28, h - 2, 5, CARD, CARD);
            rounded(g, px + 18, y + CARD_PAD, 6, 6, 3, color, color);
            int ty = y + CARD_PAD;
            for (FormattedCharSequence row : rows) {
                g.text(font, row, px + 30, ty, LIGHT);
                ty += LINE_H;
            }
            y += h + CARD_GAP;
        }
        g.disableScissor();

        if (maxScroll > 0) { // scrollbar, only when there is more to read
            int track = bottom - top, thumb = Math.max(14, track * track / total);
            int ty = top + (track - thumb) * scroll / maxScroll;
            rounded(g, px + pw - 11, top, 4, track, 2, TRACK, TRACK);
            rounded(g, px + pw - 11, ty, 4, thumb, 2, LEFT, LEFT);
        }

        btnW = Math.min(BTN_W, (pw - 30) / 2);
        skipX = px + pw / 2 - btnW - 4;
        laterX = px + pw / 2 + 4;
        boolean overSkip = over(skipX, mx, my), overLater = over(laterX, mx, my);
        if (overSkip) rounded(g, skipX - 1, btnY - 1, btnW + 2, BTN_H + 2, 8, WHITE, WHITE);
        rounded(g, skipX, btnY, btnW, BTN_H, 7, LEFT, RIGHT);
        rounded(g, laterX, btnY, btnW, BTN_H, 7, overLater ? LATER_HOVER : LATER, overLater ? LATER_HOVER : LATER);
        label(g, "Got it", skipX);
        label(g, "Remind me later", laterX);
    }

    private boolean over(int x, int mx, int my) {
        return mx >= x && mx < x + btnW && my >= btnY && my < btnY + BTN_H;
    }

    private void label(GuiGraphicsExtractor g, String text, int x) {
        g.text(font, text, x + (btnW - font.width(text)) / 2, btnY + 7, WHITE);
    }

    /** A rectangle with rounded corners, shading from one colour on the left to the other on the right. */
    private static void rounded(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int left, int right) {
        int step = left == right ? w : 4;
        for (int dx = 0; dx < w; dx += step) {
            int color = blend(left, right, w <= step ? 0 : (double) dx / (w - step));
            int end = Math.min(w, dx + step);
            for (int col = dx; col < end; ) {
                // columns inside a corner are shortened; the straight middle is filled in one go
                int edge = Math.min(col, w - 1 - col);
                int inset = edge >= r ? 0 : (int) Math.ceil(r - Math.sqrt(r * r - (r - edge - 0.5) * (r - edge - 0.5)));
                int next = edge >= r ? Math.min(end, w - r) : col + 1;
                if (next <= col) next = col + 1;
                g.fill(x + col, y + inset, x + next, y + h - inset, color);
                col = next;
            }
        }
    }

    private static int blend(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int from = a >>> shift & 255, to = b >>> shift & 255;
            out |= (int) Math.round(from + (to - from) * t) << shift;
        }
        return out;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (event.button() == 0 && my >= btnY && my < btnY + BTN_H) {
            if (mx >= skipX && mx < skipX + btnW) { WhatsNew.skip(entry.id()); onClose(); return true; }
            if (mx >= laterX && mx < laterX + btnW) { onClose(); return true; }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 14)));
        return true;
    }
}
