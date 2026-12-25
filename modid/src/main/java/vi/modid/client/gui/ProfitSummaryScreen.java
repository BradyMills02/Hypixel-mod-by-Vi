package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.client.ProfitSummaryClient;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;
import vi.modid.tracker.ProfitRows;
import vi.modid.tracker.ProfitRows.Row;
import vi.modid.tracker.Views;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** All profit trackers in one place, with the last 14 days underneath. Opened from Misc Settings or /lodestone profit. */
public class ProfitSummaryScreen extends Screen {
    private static final int DAYS = 14, GOLD = 0xFFFFD54F;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private static String view = Views.SESSION;

    private final Screen parent;
    private final Ui ui = new Ui();
    private int scroll;
    private List<Row> rows;
    private double[] days = new double[DAYS];
    private long builtAt;

    public ProfitSummaryScreen(Screen parent) {
        super(Component.literal("Profit Summary"));
        this.parent = parent;
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new ProfitSummaryScreen(mc.gui.screen()));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { Minecraft.getInstance().setScreenAndShow(parent); }

    /** Pricing every tracker once a second is enough. */
    private void refresh(LocalDate today) {
        long now = System.currentTimeMillis();
        if (rows != null && now - builtAt < 1000) return;
        builtAt = now;
        ProfitSummaryClient.record(); // so today's bar is up to date
        rows = new ArrayList<>(ProfitSummaryClient.rows(view));
        days = ProfitSummaryClient.days(today, DAYS);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();
        LocalDate today = LocalDate.now();
        refresh(today);
        ProfitRows.Total total = ProfitRows.total(rows);

        int pw = Math.min(width - 12, 460), ph = Math.min(height - 12, 340);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        ui.title(g, "Profit Summary", left + 2, py + 9);
        ui.chipRight(g, mx, my, right, py + 5, "Back", this::onClose);

        int y = py + 23, x = left;
        for (String v : new String[]{Views.SESSION, Views.DAILY, Views.TOTAL}) {
            int w = ui.chipWidth(v);
            ui.chip(g, mx, my, x, y, w, v, view.equals(v), () -> { view = v; rows = null; scroll = 0; });
            x += w + Ui.GAP;
        }
        y += Ui.CHIP_H + 4;

        // the big number
        String big = Text.coins(total.profit());
        g.pose().pushMatrix();
        g.pose().translate(left + 2, y);
        g.pose().scale(2f, 2f);
        g.text(Minecraft.getInstance().font, big, 0, 0, total.profit() < 0 ? Ui.RED : Ui.GREEN);
        g.pose().popMatrix();
        int afterBig = left + 10 + Minecraft.getInstance().font.width(big) * 2;
        String hour = total.perHour() == 0 ? "" : Text.coins(total.perHour()) + " an hour";
        ui.whole(g, hour, afterBig, y, right - afterBig, GOLD);
        String time = total.activeMs() > 0 ? Text.duration(total.activeMs()) + " played" : "";
        ui.whole(g, time, afterBig, y + ui.lineH(), right - afterBig, Ui.GRAY);
        y += 22;
        g.fill(left, y, right, y + 1, Ui.DIVIDER);

        int chartH = Math.max(44, Math.min(90, ph / 4));
        int chartTop = py + ph - 6 - chartH;
        rows(g, mx, my, total, left, right, y + 4, chartTop - 5);
        g.fill(left, chartTop - 3, right, chartTop - 2, Ui.DIVIDER);
        chart(g, mx, my, today, left, right, chartTop, chartH);
    }

    private void rows(GuiGraphicsExtractor g, int mx, int my, ProfitRows.Total total, int left, int right, int top, int bottom) {
        int room = bottom - top;
        if (room <= 0) return;
        if (rows.isEmpty()) {
            ui.whole(g, ItemPricer.pricesLoaded() ? "No profit here yet." : ItemPricer.priceStatus(), left + 2, top + 2, right - left - 4, Ui.GRAY);
            return;
        }
        int rowH = ui.lineH() + 9;
        scroll = Math.max(0, Math.min(scroll, rows.size() * rowH - room));
        int rowRight = right - 7, w = rowRight - left - 12;
        // columns: name, profit, per hour, time
        int profitEnd = left + 6 + w * 56 / 100, hourEnd = left + 6 + w * 80 / 100, timeEnd = rowRight - 6;
        g.enableScissor(left, top, right, bottom);
        int y = top - scroll;
        List<Row> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingDouble(Row::profit).reversed());
        for (Row r : sorted) {
            if (y < bottom && y + rowH > top) {
                ui.card(g, left, y, rowRight - left, rowH - 2, mx >= left && mx < rowRight && my >= y && my < y + rowH - 2);
                int ty = y + 3;
                ui.whole(g, r.name(), left + 6, ty, w * 36 / 100, Ui.WHITE);
                ui.textRight(g, Text.coins(r.profit()), profitEnd, ty, r.profit() < 0 ? Ui.RED : GOLD);
                ui.textRight(g, r.perHour() == 0 ? "-" : Text.coins(r.perHour()) + "/h", hourEnd, ty, Ui.LIGHT);
                ui.textRight(g, r.activeMs() > 0 ? Text.duration(r.activeMs()) : "-", timeEnd, ty, Ui.GRAY);
                // share of all the profit
                int barY = y + rowH - 6;
                g.fill(left + 6, barY, rowRight - 6, barY + 2, Ui.DIVIDER);
                if (r.profit() > 0 && total.positive() > 0) {
                    int len = Math.max(1, (int) (w * r.profit() / total.positive()));
                    g.fill(left + 6, barY, left + 6 + len, barY + 2, Ui.ACCENT);
                }
            }
            y += rowH;
        }
        g.disableScissor();
        ui.scrollbar(g, right - 4, top, room, rows.size() * rowH, scroll);
    }

    /** One bar a day, today on the right. Point at a bar for its date and number. */
    private void chart(GuiGraphicsExtractor g, int mx, int my, LocalDate today, int left, int right, int top, int h) {
        double max = 0;
        for (double d : days) max = Math.max(max, Math.abs(d));
        int labelH = ui.lineH();
        int barTop = top + labelH, barBottom = top + h - labelH;
        float slot = (right - left) / (float) DAYS;
        int over = mx >= left && mx < right && my >= top && my < top + h ? Math.min(DAYS - 1, (int) ((mx - left) / slot)) : -1;
        for (int i = 0; i < DAYS; i++) {
            int x0 = left + (int) (i * slot) + 1, x1 = left + (int) ((i + 1) * slot) - 1;
            g.fill(x0, barBottom, x1, barBottom + 1, Ui.DIVIDER);
            if (days[i] == 0 || max == 0) continue;
            int bar = Math.max(1, (int) ((barBottom - barTop) * Math.abs(days[i]) / max));
            g.fill(x0, barBottom - bar, x1, barBottom, days[i] < 0 ? Ui.RED : i == over ? Ui.WHITE : Ui.ACCENT);
        }
        String head = over < 0 ? "Last 14 days" : today.minusDays(DAYS - 1 - over).format(DAY) + ": " + Text.coins(days[over]);
        ui.text(g, head, left + 2, top, over < 0 ? Ui.GRAY : Ui.WHITE);
        if (max > 0) ui.textRight(g, "Best " + Text.coins(max), right - 2, top, Ui.GRAY);
        ui.text(g, today.minusDays(DAYS - 1).format(DAY), left + 2, barBottom + 3, Ui.GRAY);
        ui.textRight(g, "Today", right - 2, barBottom + 3, Ui.GRAY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll -= (int) (scrollY * 14);
        return true;
    }
}
