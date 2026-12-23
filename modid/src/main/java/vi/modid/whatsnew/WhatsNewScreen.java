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

/** The popup itself, in the shared menu look. Escape and Close are the same as Remind Me Later. */
class WhatsNewScreen extends Screen {
    private static final int BTN_W = 130;

    /** One thing in the scrolling list: a version heading, or one change. */
    private record Block(String heading, List<FormattedCharSequence> rows, int height) {}

    private final List<WhatsNew.Entry> entries; // newest first
    private final Screen parent;
    private final Ui ui = new Ui();
    private int scroll, maxScroll;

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

        int pw = Math.min(width - 12, 400), ph = Math.min(height - 12, 290);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        int rowH = ui.lineH();
        ui.panel(g, px, py, pw, ph);

        ui.title(g, "What's New", left + 2, py + 9);
        int closeX = ui.chipRight(g, mx, my, right, py + 5, "Close", this::onClose);
        ui.textRight(g, "v" + entries.get(0).version(), closeX - 6, py + 9, Ui.GRAY);
        ui.whole(g, entries.get(0).title(), left + 2, py + 23, right - left - 4, Ui.WHITE);
        int line = py + 24 + rowH;
        g.fill(left, line, right, line + 1, Ui.DIVIDER);

        int btnY = py + ph - Ui.CHIP_H - 7;
        int top = line + 5, bottom = btnY - 6;
        int rowRight = right - 7; // the scrollbar's room

        List<Block> blocks = new ArrayList<>();
        int total = 0;
        for (WhatsNew.Entry entry : entries) {
            if (entries.size() > 1) {
                blocks.add(new Block("Version " + entry.version(), List.of(), rowH + 4));
            }
            for (String change : entry.lines()) {
                List<FormattedCharSequence> rows = ui.wrap(change, rowRight - left - 22);
                blocks.add(new Block(null, rows, rows.size() * rowH + 7));
            }
        }
        for (Block block : blocks) total += block.height();
        maxScroll = Math.max(0, total - (bottom - top));
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        g.enableScissor(left, top, rowRight, bottom);
        int y = top - scroll;
        for (Block block : blocks) {
            if (block.heading() != null) {
                ui.text(g, block.heading(), left + 2, y + 3, Ui.ACCENT);
            } else {
                boolean hover = mx >= left && mx < rowRight && my >= Math.max(y, top)
                        && my < Math.min(y + block.height() - Ui.GAP, bottom);
                ui.card(g, left, y, rowRight - left, block.height() - Ui.GAP, hover);
                Rounded.fill(g, left + 7, y + 2 + (rowH - 3) / 2, 3, 3, 2, Ui.ACCENT);
                int ty = y + 3;
                for (FormattedCharSequence row : block.rows()) {
                    ui.text(g, row, left + 16, ty, Ui.LIGHT);
                    ty += rowH;
                }
            }
            y += block.height();
        }
        g.disableScissor();
        ui.scrollbar(g, right - 4, top, bottom - top, total, scroll);

        int btnW = Math.min(BTN_W, (pw - 30) / 2);
        ui.chip(g, mx, my, px + pw / 2 - btnW - 2, btnY, btnW, "Skip", false, () -> {
            WhatsNew.skip(entries.get(0).version());
            onClose();
        });
        ui.chip(g, mx, my, px + pw / 2 + 2, btnY, btnW, "Remind Me Later", false, this::onClose);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 14)));
        return true;
    }
}
