package vi.modid.client;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.diana.DianaSince;
import vi.modid.diana.DianaStats;
import vi.modid.diana.DianaTracker;
import vi.modid.diana.DianaTrackerFeature;
import vi.modid.diana.DianaTrackerFeature.CrownLine;
import vi.modid.diana.DianaTrackerFeature.ItemLine;
import vi.modid.diana.DianaTrackerFeature.MobLine;
import vi.modid.diana.DianaTrackerFeature.Summary;
import vi.modid.diana.DianaTrackerFeature.TreasureLine;
import vi.modid.diana.DianaTrackerFeature.Treasures;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.tracker.TrackerUi;

import java.util.List;
import java.util.Locale;

import static vi.modid.diana.DianaTrackerFeature.coins;
import static vi.modid.hud.Panel.*;

/**
 * The Diana HUD panels: Diana Loot, Diana Mobs, Diana Treasures, Diana Stats and Crown of Avarice.
 * All but Stats have the grey view word under them (Session, Daily, Total, Event).
 */
public final class DianaHud {
    private static final int MOBS_TITLE = 0xFFFF6B6B;
    private static ItemStack spade;

    private DianaHud() {}

    // ------------------------------------------------------------ Diana Loot

    static HudWidget.Content loot(DianaTrackerFeature f, boolean preview) {
        if (spade == null) spade = new ItemStack(Items.GOLDEN_SHOVEL);
        Summary s = f.summaryFor(f.lootView.get());
        Panel p = new Panel("Diana Loot", ORANGE, spade).box(f.darkBox.get());

        if (!s.started()) {
            if (preview) {
                wide(p, "Chimera I", 0xFFFF55FF, "x2", "8.3%", "72.7M", ORANGE);
                wide(p, "Griffin Feather", 0xFF5555FF, "x51", "", "8.1M", ORANGE);
                wide(p, "Crochet Tiger Plushie", 0xFFAA00AA, "x2", "", "500.0K npc", ORANGE);
                p.divider();
                total(p, "Burrows", "366", WHITE, "333/h");
                total(p, "Profit", "88.4M", GREEN, "81.3M/h");
                total(p, "Per Burrow", "241.5K", GREEN, "");
                total(p, "Time", "1h 5m", WHITE, "");
            } else if (HudManager.interactiveFrame()) {
                p.note("Nothing dug yet.", GRAY);
            } else {
                return null;
            }
            return TrackerUi.footer(p, f.lootView, f.resetArm, f::resetSession).build();
        }

        int max = (int) Math.round(f.maxLines.get());
        List<ItemLine> items = s.items();
        for (int i = 0; i < items.size() && i < max; i++) {
            ItemLine l = items.get(i);
            wide(p, l.name(), f.rarityColor(l.name()), "x" + count(l.count()), l.chance() >= 0 ? percent(l.chance()) : "",
                    l.priced() ? coins(l.value()) + (l.npc() ? " npc" : "") : "n/a", l.priced() ? ORANGE : RED);
        }
        if (items.size() > max && max > 0) p.note("+" + (items.size() - max) + " more", GRAY);
        if (!items.isEmpty()) p.divider();

        total(p, "Burrows", count(s.burrows()), WHITE, rate(s, s.burrows(), false));
        if (s.mobsDug() > 0) total(p, "Mobs", count(s.mobsDug()), WHITE, rate(s, s.mobsDug(), false));
        if (s.burrowCoins() > 0) total(p, "Coins", coins(s.burrowCoins()), ORANGE, rate(s, s.burrowCoins(), true));
        if (s.bonusCoins() > 0) total(p, "Bonus Coins", coins(s.bonusCoins()), ORANGE, rate(s, s.bonusCoins(), true));
        if (s.crownCoins() > 0) total(p, "Crown", coins(s.crownCoins()), ORANGE, rate(s, s.crownCoins(), true));
        total(p, "Profit", coins(s.profit()), GREEN, rate(s, s.profit(), true));
        if (s.burrows() > 0) total(p, "Per Burrow", coins(s.profit() / s.burrows()), GREEN, "");
        total(p, "Time", longDuration(s.activeMs()), WHITE, f.paused() ? "Paused" : "");
        if (!f.pricesLoaded()) p.note(f.priceStatus(), GRAY);
        return TrackerUi.footer(p, f.lootView, f.resetArm, f::resetSession).build();
    }

    // ------------------------------------------------------------ Diana Mobs

    static HudWidget.Content mobs(DianaTrackerFeature f, boolean preview) {
        Summary s = f.summaryFor(f.mobsView.get());
        Panel p = new Panel("Diana Mobs", MOBS_TITLE, ItemStack.EMPTY).box(f.darkBox.get());
        if (s.mobs().isEmpty()) {
            if (preview) {
                mob(p, "King Minos", 7, 0.005);
                mob(p, "Minos Inquisitor", 24, 0.017);
                mob(p, "Minos Hunter", 233, 0.165);
                p.divider().line("Mobs", LABEL, "264", WHITE, "128/h", GRAY);
            } else if (HudManager.interactiveFrame()) {
                p.note("No mobs dug out yet.", GRAY);
            } else {
                return null;
            }
            return TrackerUi.footer(p, f.mobsView, null, null).build();
        }
        for (MobLine m : s.mobs()) mob(p, m.name(), m.count(), m.share());
        p.divider().line("Mobs", LABEL, count(s.mobsDug()), WHITE, rate(s, s.mobsDug(), false), GRAY);
        return TrackerUi.footer(p, f.mobsView, null, null).build();
    }

    private static void mob(Panel p, String name, long n, double share) {
        p.line(name, mobColor(name), count(n), WHITE, percent(share), GRAY);
    }

    private static int mobColor(String mob) {
        return switch (mob) {
            case "King Minos", "Manticore" -> 0xFFFF5555;
            case "Minos Inquisitor", "Sphinx" -> 0xFFFF55FF;
            case "Minos Champion" -> PURPLE;
            case "Minotaur" -> ORANGE;
            default -> GREEN;
        };
    }

    // ------------------------------------------------------------ Diana Treasures

    static HudWidget.Content treasures(DianaTrackerFeature f, boolean preview) {
        Treasures t = f.summaryFor(f.treasuresView.get()).treasures();
        Panel p = new Panel("Diana Treasures", GOLD, ItemStack.EMPTY).box(f.darkBox.get());
        if (t.total() == 0) {
            if (preview) {
                wide(p, "Griffin Feather", 0xFF5555FF, "51", "68.0%", "8.1M", ORANGE);
                wide(p, "1.00M Coins", GOLD, "1", "1.3%", "1.00M", ORANGE);
                wide(p, "10.0K Coins", GOLD, "23", "30.7%", "230.0K", ORANGE);
                p.divider();
                total(p, "Treasures", "75", WHITE, "68.2/h");
                total(p, "Coins", "1.23M", ORANGE, "1.12M/h");
                total(p, "Worth", "9.33M", GREEN, "8.48M/h");
            } else if (HudManager.interactiveFrame()) {
                p.note("No treasures dug out yet.", GRAY);
            } else {
                return null;
            }
            return TrackerUi.footer(p, f.treasuresView, null, null).build();
        }
        for (TreasureLine l : t.lines()) {
            wide(p, l.name(), l.isCoins() ? GOLD : f.rarityColor(l.name()), count(l.count()), percent(l.share()),
                    l.priced() ? coins(l.value()) : "n/a", l.priced() ? ORANGE : RED);
        }
        p.divider();
        total(p, "Treasures", count(t.total()), WHITE, rate(t.activeMs(), t.total(), false));
        if (t.coins() > 0) total(p, "Coins", coins(t.coins()), ORANGE, rate(t.activeMs(), t.coins(), true));
        total(p, "Worth", coins(t.value()), GREEN, rate(t.activeMs(), t.value(), true));
        return TrackerUi.footer(p, f.treasuresView, null, null).build();
    }

    // ------------------------------------------------------------ rows

    /** Name, how many, percent and coins. */
    private static void wide(Panel p, String name, int color, String count, String percent, String value, int valueColor) {
        p.row(new int[]{color, WHITE, GRAY, valueColor}, name, count, percent, value);
    }

    /** A line under the divider: its number lines up with the counts and its rate with the coins. */
    private static void total(Panel p, String label, String value, int color, String rate) {
        p.row(new int[]{LABEL, color, GRAY, GRAY}, label, value, "", rate);
    }

    // ------------------------------------------------------------ Diana Stats

    static HudWidget.Content stats(DianaTrackerFeature f, boolean preview) {
        DianaSince since = f.since();
        Panel p = new Panel("Diana Stats", PURPLE, ItemStack.EMPTY).tag("Lifetime", null).box(f.darkBox.get());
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
        Summary s = f.summaryFor(f.crownView.get());
        Panel p = new Panel("Crown of Avarice", ORANGE, icon).box(f.darkBox.get());

        List<CrownLine> crowns = s.crowns().stream().filter(c -> c.gained() > 0 || c.equipped()).toList();
        CrownLine worn = crowns.stream().filter(CrownLine::equipped).findFirst().orElse(null);
        long wornTotal = f.currentCrown() != null ? f.currentCrownCoins() : worn != null ? worn.total() : -1;

        if (crowns.isEmpty() && wornTotal < 0) {
            if (!preview) {
                return HudManager.interactiveFrame()
                        ? TrackerUi.footer(p.note("No crown coins yet.", GRAY), f.crownView, null, null).build() : null;
            }
            p.bar(0.079, "7.9%", ORANGE)
             .line("Coins", LABEL, "", WHITE, "79.4M / 1B", WHITE)
             .line("Earned", LABEL, "15.8M", WHITE, "695.3K/h", GRAY)
             .line("Maxed in", LABEL, "", WHITE, "55d 3h 53m", WHITE);
            return TrackerUi.footer(p, f.crownView, null, null).build();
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
        return TrackerUi.footer(p, f.crownView, null, null).build();
    }

    // ------------------------------------------------------------ formatting

    private static String rate(Summary s, double amount, boolean money) {
        return rate(s.activeMs(), amount, money);
    }

    private static String rate(long activeMs, double amount, boolean money) {
        if (activeMs < 60_000) return "";
        double r = DianaStats.perHour(amount, activeMs);
        return (money ? coins(r) : String.format(Locale.ROOT, r >= 100 ? "%,.0f" : "%.1f", r)) + "/h";
    }

    private static String count(long n) { return String.format(Locale.ROOT, "%,d", n); }

    private static String percent(double share) { return String.format(Locale.ROOT, share < 0.01 ? "%.2f%%" : "%.1f%%", share * 100); }

    /** 55d 3h 53m / 1h 5m / 4m 10s */
    static String longDuration(long ms) {
        long s = ms / 1000, d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (d > 0) return d + "d " + h + "h " + m + "m";
        if (h > 0) return h + "h " + m + "m";
        return m + "m " + sec + "s";
    }
}
