package vi.modid.whatsnew;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import vi.modid.client.gui.Rounded;
import vi.modid.client.gui.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * The patch notes, in the shared menu look: one card per version, and when there are several, a list of versions
 * down the left to jump between them. Escape and Close are the same as Remind Me Later.
 */
class WhatsNewScreen extends Screen {
    private static final int BTN_W = 120, SIDE_W = 62, SIDE_ROW = 16, CARD_GAP = 6, CARD_PAD = 8;

    /** One version's card: its wrapped title and changes, and how tall that makes it. */
    private record Card(WhatsNew.Entry entry, List<FormattedCharSequence> title,
                        List<List<FormattedCharSequence>> changes, int y, int height) {}

    private final List<WhatsNew.Entry> entries; // newest first
    private final Screen parent;
    private final Ui ui = new Ui();
    private int scroll, maxScroll, sideScroll, sideMax, sideRight, jumpTo = -1;
    private int pinned = -1, shown = -1; // the version clicked (until you scroll), and the last one highlighted

    WhatsNewScreen(List<WhatsNew.Entry> entries, Screen parent) {
        super(Component.literal("What's New"));
        this.entries = entries;
        this.parent = parent;
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();

        boolean list = entries.size() > 1;
        int pw = Math.min(width - 12, list ? 470 : 390), ph = Math.min(height - 12, 300);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        int rowH = ui.lineH();
        ui.panel(g, px, py, pw, ph);

        // header
        ui.title(g, "What's New", left + 2, py + 9);
        ui.chipRight(g, mx, my, right, py + 5, "Close", this::onClose);
        String about = list ? entries.size() + " updates, newest first" : "Version " + entries.get(0).version();
        ui.text(g, about, left + 2, py + 21, Ui.GRAY);
        int line = py + 22 + rowH;
        g.fill(left, line, right, line + 1, Ui.DIVIDER);

        int btnY = py + ph - Ui.CHIP_H - 7;
        int top = line + 6, bottom = btnY - 7;
        g.fill(left, btnY - 4, right, btnY - 3, Ui.DIVIDER);

        int contentX = list ? left + SIDE_W + 8 : left;
        int rowRight = right - 7; // the scrollbar's room
        sideRight = list ? contentX - 4 : 0;

        // lay the cards out first, so the version list can jump to them and show which one is in view
        List<Card> cards = new ArrayList<>(entries.size());
        int total = 0;
        for (WhatsNew.Entry entry : entries) {
            List<FormattedCharSequence> title = ui.wrap(entry.title(), rowRight - contentX - CARD_PAD * 2);
            List<List<FormattedCharSequence>> changes = new ArrayList<>();
            int h = CARD_PAD + rowH + 3 + title.size() * rowH + 6;
            for (String change : entry.lines()) {
                List<FormattedCharSequence> rows = ui.wrap(change, rowRight - contentX - CARD_PAD * 2 - 9);
                changes.add(rows);
                h += rows.size() * rowH + 3;
            }
            h += CARD_PAD - 3;
            cards.add(new Card(entry, title, changes, total, h));
            total += h + CARD_GAP;
        }
        total -= CARD_GAP;
        maxScroll = Math.max(0, total - (bottom - top));
        if (jumpTo >= 0 && jumpTo < cards.size()) {
            scroll = cards.get(jumpTo).y();
            pinned = jumpTo; // the oldest cards cannot reach the top, so remember which one was asked for
        }
        jumpTo = -1;
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        int current = 0;
        for (int i = 0; i < cards.size(); i++) if (cards.get(i).y() <= scroll + 20) current = i;
        if (pinned >= 0) current = pinned;
        if (list && current != shown) { // keep the highlighted version visible in the left list
            sideScroll = Math.max(Math.min(sideScroll, current * SIDE_ROW), (current + 1) * SIDE_ROW - (bottom - top));
            shown = current;
        }
        if (list) versions(g, mx, my, left, top, bottom, current);

        g.enableScissor(contentX, top, rowRight, bottom);
        for (int i = 0; i < cards.size(); i++) {
            Card card = cards.get(i);
            int y = top - scroll + card.y();
            if (y + card.height() <= top || y >= bottom) continue;
            ui.card(g, contentX, y, rowRight - contentX, card.height(), false);
            int x = contentX + CARD_PAD, ty = y + CARD_PAD;

            // version badge, then "Latest" on the newest one
            String version = "v" + card.entry().version();
            int badge = ui.width(version) + 8;
            Rounded.fill(g, x, ty - 2, badge, rowH + 1, 4, Ui.TAB_SEL);
            ui.text(g, version, x + 4, ty, Ui.ACCENT);
            if (card.entry().equals(entries.get(0))) ui.text(g, "Latest", x + badge + 6, ty, Ui.GRAY);
            ty += rowH + 3;

            for (FormattedCharSequence row : card.title()) {
                ui.text(g, row, x, ty, Ui.WHITE);
                ty += rowH;
            }
            g.fill(x, ty + 1, rowRight - CARD_PAD, ty + 2, Ui.DIVIDER);
            ty += 6;

            for (List<FormattedCharSequence> rows : card.changes()) {
                Rounded.fill(g, x + 1, ty + (rowH - 4) / 2, 3, 3, 2, Ui.ACCENT);
                for (FormattedCharSequence row : rows) {
                    ui.text(g, row, x + 9, ty, Ui.LIGHT);
                    ty += rowH;
                }
                ty += 3;
            }
        }
        g.disableScissor();
        ui.scrollbar(g, right - 4, top, bottom - top, total, scroll);

        int btnW = Math.min(BTN_W, (pw - 30) / 2);
        ui.chip(g, mx, my, right - btnW, btnY, btnW, "Skip", true, () -> {
            WhatsNew.skip(entries.get(0).version());
            onClose();
        });
        ui.chip(g, mx, my, right - btnW * 2 - 4, btnY, btnW, "Remind Me Later", false, this::onClose);
    }

    /** The versions down the left; the one in view is picked out, clicking one jumps to it. */
    private void versions(GuiGraphicsExtractor g, int mx, int my, int x, int top, int bottom, int current) {
        int view = bottom - top, total = entries.size() * SIDE_ROW;
        sideMax = Math.max(0, total - view);
        sideScroll = Math.max(0, Math.min(sideMax, sideScroll));
        g.enableScissor(x, top, x + SIDE_W, bottom);
        for (int i = 0; i < entries.size(); i++) {
            int y = top - sideScroll + i * SIDE_ROW;
            int clickTop = Math.max(y, top), clickH = Math.min(y + SIDE_ROW - 2, bottom) - clickTop;
            if (clickH <= 0) continue;
            boolean over = mx >= x && mx < x + SIDE_W && my >= clickTop && my < clickTop + clickH;
            boolean picked = i == current;
            if (picked || over) Rounded.fill(g, x, y, SIDE_W, SIDE_ROW - 2, 5, picked ? Ui.TAB_SEL : Ui.CARD_HOVER);
            if (picked) Rounded.fill(g, x, y + 3, 2, SIDE_ROW - 8, 1, Ui.ACCENT);
            ui.text(g, "v" + entries.get(i).version(), x + 8, y + 3, picked ? Ui.ACCENT : Ui.LIGHT);
            int index = i;
            ui.clickable(x, clickTop, SIDE_W, clickH, () -> jumpTo = index);
        }
        g.disableScissor();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (mx < sideRight) sideScroll = Math.max(0, Math.min(sideMax, sideScroll - (int) (scrollY * SIDE_ROW)));
        else {
            scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 18)));
            pinned = -1;
        }
        return true;
    }
}
