package vi.modid.client;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.fishing.FishingFeature;
import vi.modid.fishing.FishingFeature.ItemLine;
import vi.modid.fishing.FishingFeature.Summary;
import vi.modid.fishing.FishingStats;
import vi.modid.fishing.FishingTracker;
import vi.modid.fishing.SeaCreatureData;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static vi.modid.hud.Panel.*;

/** The two fishing HUD panels. Over an open inventory their header tags are buttons (Session/Total, fishing type). */
public final class FishingHud {
    private static ItemStack rodIcon;

    private FishingHud() {}

    private static ItemStack rod() {
        if (rodIcon == null) rodIcon = new ItemStack(Items.FISHING_ROD);
        return rodIcon;
    }

    private static Panel header(FishingFeature f, String title, int color, boolean withType) {
        Panel p = new Panel(title, color, withType ? rod() : null);
        if (withType) p.tag(FishingClient.typeLabel(), AQUA, f::cycleType);
        p.tag(f.showingTotal() ? "Total" : "Session", f::toggleView);
        return p;
    }

    // ------------------------------------------------------------------ profit

    static HudWidget.Content profit(FishingFeature f, boolean preview) {
        Summary s = f.current();
        FishingStats st = s.stats();
        Panel p = header(f, "Fishing Profit", BLUE, true);
        p.note(FishingTracker.areaOf(s.key()) + (f.tracker().isPaused(System.currentTimeMillis(), f.pauseMs()) && st.started() ? "  (paused)" : ""), GRAY);

        if (!st.started()) {
            if (preview) {
                p.line("Enchanted Raw Salmon", 0xFF55FF55, "128", WHITE, "1.92M", ORANGE)
                 .line("Magmafish", 0xFF5555FF, "640", WHITE, "960K", ORANGE)
                 .divider()
                 .line("Profit", LABEL, "2.88M", GREEN, "4.1M/h", GRAY)
                 .line("Time", LABEL, "", WHITE, "42m 10s", WHITE);
                return p.build();
            }
            p.note("Cast your rod to start tracking.", GRAY);
            if (HudManager.interactiveFrame()) p.note("Click the tags to switch type / view.", GRAY);
            return p.build();
        }

        int max = (int) Math.round(f.maxLines.get());
        List<ItemLine> items = s.items();
        for (int i = 0; i < items.size() && i < max; i++) {
            ItemLine l = items.get(i);
            p.line(l.name(), Text.rarityColor(ItemPricer.tier(l.name())), Text.count(l.count()), WHITE,
                    l.priced() ? Text.coins(l.value()) + (l.npc() ? " npc" : "") : "n/a", l.priced() ? ORANGE : RED);
        }
        if (items.size() > max && max > 0) p.line("+" + (items.size() - max) + " more", GRAY, "", GRAY, "", GRAY);
        if (!items.isEmpty()) p.divider();
        if (!ItemPricer.pricesLoaded()) p.note(ItemPricer.priceStatus(), RED);

        if (st.coins > 0) p.line("Treasure Coins", LABEL, Text.coins(st.coins), ORANGE, Text.rate(st.coins, st.activeMs, true), GRAY);
        p.line("Profit", LABEL, Text.coins(s.profit()), GREEN, Text.rate(s.profit(), st.activeMs, true), GRAY);
        p.line("Casts", LABEL, Text.count(st.casts), WHITE, Text.rate(st.casts, st.activeMs, false), GRAY);
        p.line("Time", LABEL, "", WHITE, Text.duration(st.activeMs), WHITE);
        return p.build();
    }

    // ------------------------------------------------------------------ creatures, bait, trophies

    static HudWidget.Content creatures(FishingFeature f, boolean preview) {
        Summary s = f.current();
        FishingStats st = s.stats();
        Panel p = header(f, "Sea Creatures", PURPLE, false);

        if (!st.started()) {
            if (!preview) return HudManager.interactiveFrame() ? p.note("No sea creatures yet.", GRAY).build() : null;
            p.row(new int[]{0xFF55FFFF, WHITE, GRAY, GRAY}, "Bogged", "212", "48.1%", "301/h")
             .row(new int[]{0xFF55FF55, WHITE, GRAY, GRAY}, "Wetwing", "121", "27.4%", "172/h")
             .row(new int[]{0xFFFFAA00, WHITE, GRAY, GRAY}, "The Loch Emperor", "2", "0.5%", "2.8/h")
             .divider()
             .line("Total", LABEL, "441", WHITE, "627/h", GRAY)
             .divider()
             .line("Whale Bait", 0xFF5555FF, "512", WHITE, "728/h", GRAY)
             .line("Bait per creature", LABEL, "", WHITE, "1.16", WHITE);
            return p.build();
        }

        long total = st.creatureTotal();
        List<Map.Entry<String, Long>> list = new ArrayList<>(st.creatures.entrySet());
        list.sort(Map.Entry.<String, Long>comparingByValue().reversed());
        int max = (int) Math.round(f.maxCreatures.get());
        for (int i = 0; i < list.size() && i < max; i++) {
            var e = list.get(i);
            SeaCreatureData.SeaCreature sc = SeaCreatureData.byName(e.getKey());
            int color = sc != null ? Text.rarityColor(sc.rarity()) : WHITE;
            p.row(new int[]{color, WHITE, GRAY, GRAY}, e.getKey(), Text.count(e.getValue()),
                    pct(e.getValue(), total), Text.rate(e.getValue(), st.activeMs, false));
        }
        if (list.size() > max) p.line("+" + (list.size() - max) + " more", GRAY, "", GRAY, "", GRAY);
        if (total > 0) {
            p.divider();
            p.line("Total", LABEL, Text.count(total), WHITE, Text.rate(total, st.activeMs, false), GRAY);
            if (st.casts > 0) p.line("Creature per cast", LABEL, "", WHITE, pct(total, st.casts), WHITE);
            if (st.doubleHooks > 0) p.line("Double Hooks", LABEL, Text.count(st.doubleHooks), WHITE, pct(st.doubleHooks, total), GRAY);
        } else {
            p.note("No sea creatures yet.", GRAY);
        }

        // bait
        if (!st.bait.isEmpty()) {
            p.divider();
            long baitTotal = 0;
            double baitCost = 0;
            for (var e : st.bait.entrySet()) {
                baitTotal += e.getValue();
                baitCost += f.baitPrice(e.getKey()) * e.getValue();
                p.line(e.getKey(), Text.rarityColor(ItemPricer.tier(e.getKey())), Text.count(e.getValue()), WHITE,
                        Text.rate(e.getValue(), st.activeMs, false), GRAY);
            }
            if (total > 0) p.line("Bait per creature", LABEL, "", WHITE, String.format(Locale.ROOT, "%.2f", (double) baitTotal / total), WHITE);
            if (baitCost > 0) p.line("Bait cost", LABEL, Text.coins(baitCost), RED, Text.rate(baitCost, st.activeMs, true), GRAY);
        }

        // trophies
        if (!st.trophies.isEmpty()) {
            p.divider();
            String what = FishingTracker.typeOf(s.key()).equals("Trophy Frogs") ? "Trophy Frogs" : "Trophies";
            p.line(what, LABEL, Text.count(st.trophyTotal()), WHITE, Text.rate(st.trophyTotal(), st.activeMs, false), GRAY);
            List<Map.Entry<String, Long>> tl = new ArrayList<>(st.trophies.entrySet());
            tl.sort((a, b) -> Integer.compare(tierRank(b.getKey()), tierRank(a.getKey())) != 0
                    ? Integer.compare(tierRank(b.getKey()), tierRank(a.getKey())) : Long.compare(b.getValue(), a.getValue()));
            for (int i = 0; i < tl.size() && i < 6; i++) {
                String[] k = tl.get(i).getKey().split("\\|");
                p.line(k[0], WHITE, k.length > 1 ? k[1] : "", tierColor(k.length > 1 ? k[1] : ""), Text.count(tl.get(i).getValue()), WHITE);
            }
            if (tl.size() > 6) p.line("+" + (tl.size() - 6) + " more", GRAY, "", GRAY, "", GRAY);
        }

        // treasure
        if (st.treasureCatches > 0) {
            p.divider();
            p.line("Treasure", LABEL, Text.count(st.treasureCatches), WHITE, Text.rate(st.treasureCatches, st.activeMs, false), GRAY);
            for (String t : new String[]{"OUTSTANDING", "GREAT", "GOOD"}) {
                long n = st.treasureTiers.getOrDefault(t, 0L);
                if (n > 0) p.line("  " + Text.titleCase(t), tierColor(t), Text.count(n), WHITE, pct(n, st.treasureCatches), GRAY);
            }
        }
        return p.build();
    }

    static String pct(long part, long whole) {
        return whole <= 0 ? "" : String.format(Locale.ROOT, "%.1f%%", 100.0 * part / whole);
    }

    static int tierRank(String key) {
        String t = key.contains("|") ? key.substring(key.indexOf('|') + 1) : key;
        return switch (t) { case "DIAMOND" -> 4; case "GOLD" -> 3; case "SILVER" -> 2; case "BRONZE" -> 1; default -> 0; };
    }

    static int tierColor(String t) {
        return switch (t) {
            case "DIAMOND", "OUTSTANDING" -> 0xFF55FFFF;
            case "GOLD", "GREAT" -> 0xFFFFAA00;
            case "SILVER" -> 0xFFC0C0C0;
            case "BRONZE" -> 0xFFCD7F32;
            case "GOOD" -> 0xFF55FF55;
            default -> WHITE;
        };
    }
}
