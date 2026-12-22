package vi.modid.whatsnew;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** The popup itself: a rounded dark card. Escape is the same as Remind Me Later. Colours match SkyHubScreen. */
class WhatsNewScreen extends Screen {
    private static final int BG = 0xF8101018, HEADER_BG = 0xFF181822, ACCENT = 0xFF4FC3F7, WHITE = 0xFFFFFFFF,
            LIGHT = 0xFFDDDDDD, DIVIDER = 0xFF33334A, CARD = 0xFF1E1E2A, BTN = 0xFF2E2E42, BTN_HOVER = 0xFF44445E;
    private static final int LINE_H = 11, CARD_PAD = 7, CARD_GAP = 5, HEADER_H = 46, BTN_W = 130, BTN_H = 22;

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
        rounded(g, px - 1, py - 1, pw + 2, ph + 2, 17, DIVIDER); // thin edge
        rounded(g, px, py, pw, ph, 16, BG);
        rounded(g, px + 6, py + 6, pw - 12, HEADER_H - 6, 12, HEADER_BG);
        g.text(font, "What's New", px + 18, py + 13, ACCENT);
        g.text(font, entry.title(), px + 18, py + 27, WHITE);

        btnY = py + ph - BTN_H - 9;
        int top = py + HEADER_H + 7, bottom = btnY - 8;

        List<List<FormattedCharSequence>> wrapped = new ArrayList<>();
        int total = -CARD_GAP;
        for (String line : entry.lines()) {
            List<FormattedCharSequence> rows = font.split(Component.literal(line), pw - 58);
            wrapped.add(rows);
            total += rows.size() * LINE_H + CARD_PAD * 2 - 2 + CARD_GAP;
        }
        maxScroll = Math.max(0, total - (bottom - top));
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        g.enableScissor(px, top, px + pw, bottom);
        int y = top - scroll;
        for (List<FormattedCharSequence> rows : wrapped) {
            int h = rows.size() * LINE_H + CARD_PAD * 2 - 2;
            rounded(g, px + 10, y, pw - 26, h, 10, CARD);
            rounded(g, px + 19, y + CARD_PAD + 1, 5, 5, 3, ACCENT);
            int ty = y + CARD_PAD;
            for (FormattedCharSequence row : rows) {
                g.text(font, row, px + 31, ty, LIGHT);
                ty += LINE_H;
            }
            y += h + CARD_GAP;
        }
        g.disableScissor();

        if (maxScroll > 0) { // scrollbar, only when there is more to read
            int track = bottom - top, thumb = Math.max(14, track * track / total);
            int ty = top + (track - thumb) * scroll / maxScroll;
            rounded(g, px + pw - 11, top, 4, track, 2, DIVIDER);
            rounded(g, px + pw - 11, ty, 4, thumb, 2, ACCENT);
        }

        btnW = Math.min(BTN_W, (pw - 30) / 2);
        skipX = px + pw / 2 - btnW - 4;
        laterX = px + pw / 2 + 4;
        button(g, "Skip", skipX, mx, my);
        button(g, "Remind Me Later", laterX, mx, my);
    }

    private void button(GuiGraphicsExtractor g, String text, int x, int mx, int my) {
        boolean hover = mx >= x && mx < x + btnW && my >= btnY && my < btnY + BTN_H;
        rounded(g, x, btnY, btnW, BTN_H, BTN_H / 2, hover ? BTN_HOVER : BTN);
        g.text(font, text, x + (btnW - font.width(text)) / 2, btnY + 7, WHITE);
    }

    /**
     * A rounded rectangle drawn in real screen pixels, not the chunky GUI ones, with softened edge pixels so the
     * curve has no visible steps.
     */
    private void rounded(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
        int s = Math.max(1, (int) minecraft.getWindow().getGuiScale());
        int left = x * s, top = y * s, pw = w * s, ph = h * s;
        int r = Math.min(radius * s, Math.min(pw, ph) / 2);
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        g.fill(left, top + r, left + pw, top + ph - r, color);
        for (int row = 0; row < r; row++) {
            double dy = r - row - 0.5, inset = r - Math.sqrt(r * r - dy * dy);
            int whole = (int) Math.ceil(inset);
            int edge = (int) Math.round((whole - inset) * (color >>> 24)) << 24 | color & 0xFFFFFF;
            for (int line : new int[] {top + row, top + ph - 1 - row}) {
                g.fill(left + whole, line, left + pw - whole, line + 1, color);
                if (whole > 0) {
                    g.fill(left + whole - 1, line, left + whole, line + 1, edge);
                    g.fill(left + pw - whole, line, left + pw - whole + 1, line + 1, edge);
                }
            }
        }
        g.pose().popMatrix();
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
