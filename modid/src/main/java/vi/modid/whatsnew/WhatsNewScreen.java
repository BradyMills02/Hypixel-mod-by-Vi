package vi.modid.whatsnew;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** The popup itself. Escape is the same as Remind Me Later. Colours match SkyHubScreen. */
class WhatsNewScreen extends Screen {
    private static final int BG = 0xF0101018, HEADER_BG = 0xFF181822, ACCENT = 0xFF4FC3F7,
            WHITE = 0xFFFFFFFF, LIGHT = 0xFFDDDDDD, DIVIDER = 0xFF33334A, BTN = 0xFF2E2E42,
            BTN_HOVER = 0xFF44445E;
    private static final int LINE_H = 11, ENTRY_GAP = 4, BTN_W = 120, BTN_H = 20;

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

        int pw = Math.min(width - 20, 340), ph = Math.min(height - 20, 240);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        g.fill(px, py, px + pw, py + ph, BG);
        g.fill(px, py, px + pw, py + 36, HEADER_BG);
        g.text(font, "What's New", px + 12, py + 8, ACCENT);
        g.text(font, entry.title(), px + 12, py + 21, WHITE);
        g.fill(px, py + 36, px + pw, py + 37, DIVIDER);

        btnY = py + ph - BTN_H - 8;
        int top = py + 43, bottom = btnY - 7;

        List<List<FormattedCharSequence>> wrapped = new ArrayList<>();
        int total = 0;
        for (String line : entry.lines()) {
            List<FormattedCharSequence> rows = font.split(Component.literal(line), pw - 36);
            wrapped.add(rows);
            total += rows.size() * LINE_H + ENTRY_GAP;
        }
        maxScroll = Math.max(0, total - (bottom - top));
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        g.enableScissor(px, top, px + pw, bottom);
        int y = top - scroll;
        for (List<FormattedCharSequence> rows : wrapped) {
            g.fill(px + 13, y + 3, px + 16, y + 6, ACCENT);
            for (FormattedCharSequence row : rows) {
                g.text(font, row, px + 22, y, LIGHT);
                y += LINE_H;
            }
            y += ENTRY_GAP;
        }
        g.disableScissor();

        if (maxScroll > 0) { // scrollbar, only when there is more to read
            int track = bottom - top, thumb = Math.max(10, track * track / total);
            int ty = top + (track - thumb) * scroll / maxScroll;
            g.fill(px + pw - 6, top, px + pw - 4, bottom, DIVIDER);
            g.fill(px + pw - 6, ty, px + pw - 4, ty + thumb, ACCENT);
        }

        btnW = Math.min(BTN_W, (pw - 30) / 2);
        skipX = px + pw / 2 - btnW - 4;
        laterX = px + pw / 2 + 4;
        button(g, "Skip", skipX, mx, my);
        button(g, "Remind Me Later", laterX, mx, my);
    }

    private void button(GuiGraphicsExtractor g, String label, int x, int mx, int my) {
        boolean hover = mx >= x && mx < x + btnW && my >= btnY && my < btnY + BTN_H;
        g.fill(x, btnY, x + btnW, btnY + BTN_H, hover ? BTN_HOVER : BTN);
        g.text(font, label, x + (btnW - font.width(label)) / 2, btnY + 6, WHITE);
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
