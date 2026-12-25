package vi.modid.client;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.diana.DianaSince;
import vi.modid.diana.DianaTracker;
import vi.modid.diana.DianaTrackerFeature;
import vi.modid.diana.DianaTrackerFeature.CrownLine;
import vi.modid.diana.DianaTrackerFeature.ItemLine;
import vi.modid.diana.DianaTrackerFeature.Summary;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.tracker.TrackerUi;

import java.util.List;
import java.util.Locale;

import static vi.modid.diana.DianaTrackerFeature.coins;
import static vi.modid.hud.Panel.*;

/**
 * The three Diana HUD panels: Diana Loot, Diana Stats and Crown of Avarice.
 * Loot and Crown have the grey view word under them (Session, Daily, Total, Event).
 */
public final class DianaHud {
    private static ItemStack spade;

    private DianaHud() {}

    // ------------------------------------------------------------ Diana Loot

    static HudWidget.Content loot(DianaTrackerFeature f, boolean preview) {
        if (spade == null) spade = new ItemStack(Items.GOLDEN_SHOVEL);
        Summary s = f.summaryFor(f.lootView.get());
        Panel p = new Panel("Diana Loot", ORANGE, spade);

        if (!s.started()) {
            if (preview) {
                p.line("Chimera", 0xFFFF55FF, "x2", AQUA, "72.7M", ORANGE)
                 .line("Griffin Feather", 0xFF5555FF, "x51", AQUA, "8.1M", ORANGE)
                 .line("Crochet Tiger Plushie", 0xFFAA00AA, "x2", AQUA, "500.0K npc", ORANGE)
                 .divider()
                 .line("Burrows", LABEL, "366", WHITE, "333/h", GRAY)
                 .line("Profit", LABEL, "88.4M", GREEN, "81.3M/h", GRAY)
                 .line("Time", LABEL, "1h 5m", WHITE, "", GRAY);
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
            p.line(l.name(), f.rarityColor(l.name()), "x" + String.format(Locale.ROOT, "%,d", l.count()), AQUA,
                    l.priced() ? coins(l.value()) + (l.npc() ? " npc" : "") : "n/a", l.priced() ? ORANGE : RED);
        }
        if (items.size() > max && max > 0) p.line("+" + (items.size() - max) + " more", GRAY, "", GRAY, "", GRAY);
        if (!items.isEmpty()) p.divider();

        p.line("Burrows", LABEL, String.format(Locale.ROOT, "%,d", s.burrows()), WHITE, rate(s, s.burrows(), false), GRAY);
        if (s.mobsDug() > 0) p.line("Mobs", LABEL, String.format(Locale.ROOT, "%,d", s.mobsDug()), WHITE, rate(s, s.mobsDug(), false), GRAY);
        if (s.burrowCoins() > 0) p.line("Coins", LABEL, coins(s.burrowCoins()), ORANGE, rate(s, s.burrowCoins(), true), GRAY);
        if (s.crownCoins() > 0) p.line("Crown", LABEL, coins(s.crownCoins()), ORANGE, rate(s, s.crownCoins(), true), GRAY);
        p.line("Profit", LABEL, coins(s.profit()), GREEN, rate(s, s.profit(), true), GRAY);
        p.line("Time", LABEL, longDuration(s.activeMs()), WHITE, f.paused() ? "Paused" : "", GRAY);
        if (!f.pricesLoaded()) p.note(f.priceStatus(), GRAY);
        return TrackerUi.footer(p, f.lootView, f.resetArm, f::resetSession).build();
    }

    // ------------------------------------------------------------ Diana Stats

    static HudWidget.Content stats(DianaTrackerFeature f, boolean preview) {
        DianaSince since = f.since();
        Panel p = new Panel("Diana Stats", PURPLE, ItemStack.EMPTY).tag("Lifetime", null);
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
        Panel p = new Panel("Crown of Avarice", ORANGE, icon);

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
