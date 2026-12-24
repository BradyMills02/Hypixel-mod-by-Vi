package vi.modid.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import vi.modid.diana.DianaSince;
import vi.modid.diana.DianaTracker;
import vi.modid.diana.DianaTrackerFeature;
import vi.modid.diana.DianaTrackerFeature.CrownLine;
import vi.modid.diana.DianaTrackerFeature.ItemLine;
import vi.modid.diana.DianaTrackerFeature.Summary;
import vi.modid.hud.HudWidget;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static vi.modid.diana.DianaTrackerFeature.coins;

/**
 * The three Diana HUD panels: Diana Loot, Diana Stats and Crown of Avarice.
 * Each is a dark box with a coloured title, a Session / Mayor Term tag, and rows in columns
 * (first column left-aligned, the rest right-aligned), split by thin dividers.
 */
public final class DianaHud {
    static final int WHITE = 0xFFFFFFFF, GRAY = 0xFF9A9A9A, LABEL = 0xFFBBBBBB, ORANGE = 0xFFFFAA00,
            GREEN = 0xFF55FF55, RED = 0xFFFF5555, PURPLE = 0xFFAA55FF, BAR_BG = 0xFF3A3A3A;
    private static final int BG = 0x00000000, TAG_BG = 0xFF2C2C34, DIVIDER = 0x50FFFFFF;
    private static final int PAD = 5, GAP = 10, LINE_H = 11, HEADER_H = 18;

    private DianaHud() {}

    // ------------------------------------------------------------ panel model

    private sealed interface Row permits Cells, Divider, Bar {}
    private record Cells(String[] text, int[] color) implements Row {}
    private record Divider() implements Row {}
    private record Bar(double fraction, String right, int color) implements Row {}

    private static final class Panel {
        final String title, tag;
        final int titleColor;
        final ItemStack icon;
        final List<Row> rows = new ArrayList<>();

        Panel(String title, int titleColor, String tag, ItemStack icon) {
            this.title = title; this.titleColor = titleColor; this.tag = tag; this.icon = icon;
        }

        Panel cells(int[] colors, String... text) { rows.add(new Cells(text, colors)); return this; }
        Panel line(String label, int labelColor, String mid, int midColor, String right, int rightColor) {
            return cells(new int[]{labelColor, midColor, rightColor}, label, mid, right);
        }
        Panel divider() { if (!rows.isEmpty() && !(rows.get(rows.size() - 1) instanceof Divider)) rows.add(new Divider()); return this; }
        Panel bar(double f, String right, int color) { rows.add(new Bar(f, right, color)); return this; }

        HudWidget.Content build() {
            Font font = Minecraft.getInstance().font;
            int cols = 3;
            int[] colW = new int[cols];
            for (Row r : rows) if (r instanceof Cells c)
                for (int i = 0; i < c.text().length && i < cols; i++)
                    if (c.text()[i] != null) colW[i] = Math.max(colW[i], font.width(c.text()[i]));
            int body = colW[0];
            for (int i = 1; i < cols; i++) if (colW[i] > 0) body += GAP + colW[i];
            int iconW = icon != null && !icon.isEmpty() ? 18 : 0;
            int head = iconW + font.width(title) + (tag.isEmpty() ? 0 : GAP + font.width(tag) + 6);
            int width = Math.max(Math.max(body, head), 90) + PAD * 2;
            int height = HEADER_H;
            for (Row r : rows) height += r instanceof Divider ? 5 : LINE_H;
            final int w = width, h = height + PAD - 2;

            return new HudWidget.Content() {
                public int width() { return w; }
                public int height() { return h; }
                public void draw(GuiGraphicsExtractor g) {
                    g.fill(0, 0, w, h, BG);
                    // header: icon, title, tag box
                    int tx = PAD;
                    if (iconW > 0) { g.item(icon, PAD - 1, 1); tx += iconW; }
                    g.text(font, title, tx, 5, titleColor);
                    if (!tag.isEmpty()) {
                        int tw = font.width(tag) + 6, x1 = w - PAD - tw;
                        g.fill(x1, 2, w - PAD + 1, 15, TAG_BG);
                        g.text(font, tag, x1 + 3, 5, GRAY);
                    }
                    int y = HEADER_H;
                    // right edges of each right-aligned column
                    int[] right = new int[cols];
                    right[cols - 1] = w - PAD;
                    for (int i = cols - 2; i >= 1; i--) right[i] = right[i + 1] - (colW[i + 1] > 0 ? colW[i + 1] + GAP : 0);
                    for (Row r : rows) {
                        if (r instanceof Divider) {
                            g.fill(PAD, y + 1, w - PAD, y + 2, DIVIDER);
                            y += 5;
                            continue;
                        }
                        if (r instanceof Bar b) {
                            int rw = font.width(b.right());
                            int x2 = w - PAD - rw - 6;
                            g.fill(PAD, y + 2, x2, y + 6, BAR_BG);
                            g.fill(PAD, y + 2, PAD + (int) ((x2 - PAD) * Math.max(0, Math.min(1, b.fraction()))), y + 6, b.color());
                            g.text(font, b.right(), w - PAD - rw, y, WHITE);
                        } else if (r instanceof Cells c) {
                            for (int i = 0; i < c.text().length && i < cols; i++) {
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
            };
        }
    }

    // ------------------------------------------------------------ Diana Loot

    static HudWidget.Content loot(DianaTrackerFeature f, boolean preview) {
        boolean term = "Mayor Term".equals(f.lootView.get());
        Summary s = term ? f.termSummary() : f.sessionSummary();
        String tag = f.paused() && s.started() ? "Paused" : term ? "Term" : "Session";
        Panel p = new Panel("Diana Loot", ORANGE, tag, null);

        if (!s.started()) {
            if (!preview) return null;
            p.line("Chimera", 0xFFFF55FF, "2", WHITE, "72.7M", ORANGE)
             .line("Griffin Feather", 0xFF5555FF, "51", WHITE, "8.1M", ORANGE)
             .line("Crochet Tiger Plushie", 0xFFAA00AA, "2", WHITE, "500.0K npc", ORANGE)
             .divider()
             .line("Burrows", LABEL, "366", WHITE, "333/h", GRAY)
             .line("Profit", LABEL, "88.4M", GREEN, "81.3M/h", GRAY)
             .line("Playtime", LABEL, "", WHITE, "1h 5m", WHITE);
            return p.build();
        }

        int max = (int) Math.round(f.maxLines.get());
        List<ItemLine> items = s.items();
        for (int i = 0; i < items.size() && i < max; i++) {
            ItemLine l = items.get(i);
            p.line(l.name(), f.rarityColor(l.name()), String.format(Locale.ROOT, "%,d", l.count()), WHITE,
                    l.priced() ? coins(l.value()) + (l.npc() ? " npc" : "") : "n/a", l.priced() ? ORANGE : RED);
        }
        if (items.size() > max && max > 0) p.line("+" + (items.size() - max) + " more", GRAY, "", GRAY, "", GRAY);
        if (!items.isEmpty()) p.divider();

        p.line("Burrows", LABEL, String.format(Locale.ROOT, "%,d", s.burrows()), WHITE, rate(s, s.burrows(), false), GRAY);
        if (s.mobsDug() > 0) p.line("Mobs", LABEL, String.format(Locale.ROOT, "%,d", s.mobsDug()), WHITE, rate(s, s.mobsDug(), false), GRAY);
        if (s.burrowCoins() > 0) p.line("Coins", LABEL, coins(s.burrowCoins()), ORANGE, rate(s, s.burrowCoins(), true), GRAY);
        if (s.crownCoins() > 0) p.line("Crown", LABEL, coins(s.crownCoins()), ORANGE, rate(s, s.crownCoins(), true), GRAY);
        p.line("Profit", LABEL, coins(s.profit()), GREEN, rate(s, s.profit(), true), GRAY);
        p.line("Playtime", LABEL, "", WHITE, longDuration(s.activeMs()), WHITE);
        if (!f.pricesLoaded()) p.line(f.priceStatus(), GRAY, "", GRAY, "", GRAY);
        return p.build();
    }

    // ------------------------------------------------------------ Diana Stats

    static HudWidget.Content stats(DianaTrackerFeature f, boolean preview) {
        DianaSince since = f.since();
        Panel p = new Panel("Diana Stats", PURPLE, "Lifetime", null);
        boolean any = false;
        for (DianaSince.Counter c : DianaSince.COUNTERS) {
            long cur = since.current(c.id()), last = since.last(c.id());
            if (cur > 0 || last >= 0) any = true;
            p.line(c.label(), c.color(), String.format(Locale.ROOT, "%,d", cur), WHITE,
                    last >= 0 ? "LS " + String.format(Locale.ROOT, "%,d", last) : "", GRAY);
        }
        if (!any && !preview) return null;
        return p.build();
    }

    // ------------------------------------------------------------ Crown of Avarice

    static HudWidget.Content crown(DianaTrackerFeature f, ItemStack icon, boolean preview) {
        boolean term = "Mayor Term".equals(f.crownView.get());
        Summary s = term ? f.termSummary() : f.sessionSummary();
        Panel p = new Panel("Crown of Avarice", ORANGE, term ? "Term" : "Session", icon);

        List<CrownLine> crowns = s.crowns().stream().filter(c -> c.gained() > 0 || c.equipped()).toList();
        CrownLine worn = crowns.stream().filter(CrownLine::equipped).findFirst().orElse(null);
        long wornTotal = f.currentCrown() != null ? f.currentCrownCoins() : worn != null ? worn.total() : -1;

        if (crowns.isEmpty() && wornTotal < 0) {
            if (!preview) return null;
            p.bar(0.079, "7.9%", ORANGE)
             .line("Coins", LABEL, "", WHITE, "79.4M / 1B", WHITE)
             .line("Earned", LABEL, "15.8M", WHITE, "695.3K/h", GRAY)
             .line("Maxed in", LABEL, "", WHITE, "55d 3h 53m", WHITE);
            return p.build();
        }

        if (wornTotal >= 0) {
            double frac = (double) wornTotal / DianaTracker.CROWN_MAX;
            p.bar(frac, String.format(Locale.ROOT, "%.1f%%", frac * 100), frac >= 1 ? GREEN : ORANGE);
        }

        if (crowns.size() <= 1) {
            if (wornTotal >= 0) p.line("Coins", LABEL, "", WHITE, coins(wornTotal) + " / 1B", WHITE);
        } else {
            // more than one crown: one row each, the one on your head green, the others red
            for (CrownLine c : crowns) {
                int col = c.equipped() ? GREEN : RED;
                String total = c.total() >= 0 ? coins(c.total()) + " / 1B" : "";
                String gain = "+" + coins(c.gained()) + (c.wornMs() >= 60_000 ? "  " + coins(c.perHour()) + "/h" : "");
                p.line(c.label(), col, total, col, gain, col);
            }
            p.divider();
        }

        p.line("Earned", LABEL, coins(s.crownCoins()), WHITE, rate(s, s.crownCoins(), true), GRAY);
        if (wornTotal >= DianaTracker.CROWN_MAX) {
            p.line("Maxed in", LABEL, "", WHITE, "MAXED", GREEN);
        } else if (wornTotal >= 0) {
            double r = worn != null ? worn.perHour() : 0;
            p.line("Maxed in", LABEL, "", WHITE, r > 0 ? longDuration((long) ((DianaTracker.CROWN_MAX - wornTotal) / r * 3_600_000)) : "-", WHITE);
        }
        return p.build();
    }

    // ------------------------------------------------------------ formatting

    private static String rate(Summary s, double amount, boolean money) {
        if (s.activeMs() < 60_000) return "";
        double r = s.perHour(amount);
        return (money ? coins(r) : String.format(Locale.ROOT, r >= 100 ? "%,.0f" : "%.1f", r)) + "/h";
    }

    /** 55d 3h 53m / 1h 5m / 4m 10s */
    static String longDuration(long ms) {
        long s = ms / 1000, d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (d > 0) return d + "d " + h + "h " + m + "m";
        if (h > 0) return h + "h " + m + "m";
        return m + "m " + sec + "s";
    }
}
