package vi.modid.client;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.minions.MinionProfitFeature;
import vi.modid.minions.MinionStore;
import vi.modid.minions.MinionStore.Minion;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static vi.modid.hud.Panel.*;

/**
 * Reads a minion's storage while its menu is open (called from {@link MinionClient}, which knows which minion it is).
 * Storage going UP between two looks = items the minion made. Storage going down (you collected, or a hopper sold
 * them) just moves the baseline, so it never counts as profit. Items only you can move are never counted.
 */
public final class MinionProfitClient {
    /** Storage area of Hypixel's minion menu: rows 2-5, columns 4-8 (unconfirmed; the debug toggle logs it). */
    private static final int FIRST_ROW = 1, LAST_ROW = 4, FIRST_COL = 3, LAST_COL = 7;
    private static final long MIN_WATCH = 60 * 60_000L;

    private static MinionProfitFeature feature;
    private static final ItemPricer PRICER = new ItemPricer();
    private static ItemStack icon;
    private static String lastLog = "";

    private MinionProfitClient() {}

    public static void register(MinionProfitFeature f, Path configDir) {
        feature = f;
        PRICER.init(configDir, "skyhub_minion_prices.json", new LinkedHashMap<>());
        f.onRefresh = PRICER::refreshNow;
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (f.isEnabled()) ItemPricer.tickShared();
        });
        HudManager.register(new HudWidget("Minion Profit", f.x, f.y, f.scale,
                () -> f.isEnabled() && hasData() && (!f.onlyOnIsland.get() || onIsland()), MinionProfitClient::panel)
                .where(HudWidget.Where.PRIVATE_ISLAND).when(HudWidget.When.ALWAYS));
    }

    public static boolean enabled() { return feature != null && feature.isEnabled(); }

    private static boolean onIsland() { return SkyBlockLocation.is("Private Island"); }

    private static boolean hasData() {
        for (Minion m : MinionStore.all()) if (m.lastStorage != null) return true;
        return false;
    }

    /** Reads the open minion's storage. Returns true if anything was saved that needs writing to disk. */
    static boolean read(AbstractContainerScreen<?> cs, String key, String name, String tier) {
        Map<String, Integer> cur = new TreeMap<>();
        StringBuilder log = feature.debug.get() ? new StringBuilder() : null;
        for (Slot s : cs.getMenu().slots) {
            if (s.container instanceof Inventory) continue;
            int row = s.index / 9, col = s.index % 9;
            if (row < FIRST_ROW || row > LAST_ROW || col < FIRST_COL || col > LAST_COL) continue;
            ItemStack st = s.getItem();
            if (!isProduct(st)) {
                if (log != null && !st.isEmpty()) log.append("\n  skip slot ").append(s.index).append(" '").append(Text.name(st)).append('\'');
                continue;
            }
            cur.merge(Text.name(st), st.getCount(), Integer::sum);
            if (log != null) log.append("\n  slot ").append(s.index).append(" '").append(Text.name(st)).append("' x").append(st.getCount());
        }

        long now = System.currentTimeMillis();
        Minion m = MinionStore.getOrCreate(key, name, tier);
        boolean changed = false;
        if (m.lastStorage == null) {
            m.profitSince = now;      // first look: just remember what's there
            changed = true;
        } else {
            for (Map.Entry<String, Integer> e : cur.entrySet()) {
                int before = m.lastStorage.getOrDefault(e.getKey(), 0);
                if (e.getValue() > before) {
                    m.produced.merge(e.getKey(), (long) (e.getValue() - before), Long::sum);
                    changed = true;
                }
            }
            if (!cur.equals(m.lastStorage)) changed = true;
        }
        m.lastStorage = cur;
        m.storageReadAt = now;

        if (log != null) {
            String s = log.toString();
            if (!s.equals(lastLog)) {
                lastLog = s;
                SkyHubClient.LOGGER.info("[minion profit] '{} {}' at {}{}\n  -> made so far: {}", name, tier, key, s, m.produced);
            }
        }
        return changed;
    }

    /** A real item in storage, not a glass pane filler, a locked slot or a button. */
    private static boolean isProduct(ItemStack st) {
        if (st.isEmpty() || st.is(Items.BARRIER)) return false;
        if (BuiltInRegistries.ITEM.getKey(st.getItem()).getPath().endsWith("glass_pane")) return false;
        for (String l : Text.lore(st)) {
            String low = l.toLowerCase(Locale.ROOT);
            if (low.startsWith("click") || low.contains("click to") || low.contains("right-click") || low.contains("left-click")) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ prices + panel

    private static double each(String item) {
        String mode = feature.priceMode.get();
        if (mode.equals("NPC Sell")) {
            var info = ItemPricer.items().find(item);
            if (info != null && info.npcPrice() > 0) return info.npcPrice();
        }
        return PRICER.price(item, mode.equals("Sell Offer"), feature.tax.get() / 100.0, feature.npcFallback.get()).each();
    }

    private static double value(Minion m) {
        double v = 0;
        for (Map.Entry<String, Long> e : m.produced.entrySet()) v += each(e.getKey()) * e.getValue();
        return v;
    }

    private static String perPeriod(double value, long watched) {
        if (watched < MIN_WATCH) return "watching…";
        boolean day = feature.rate.get().equals("Day");
        double r = value / watched * (day ? 86_400_000.0 : 3_600_000.0);
        return Text.coins(r) + (day ? "/day" : "/h");
    }

    private static ItemStack icon() {
        if (icon == null) icon = new ItemStack(Items.GOLD_INGOT);
        return icon;
    }

    private record Row(Minion m, double value) {}

    /** One kind of drop: how many were made and how many per millisecond (summed over the minions making it). */
    private static final class Drop {
        long count;
        double perMs;
        boolean rated;
    }

    private static double periodMs() { return feature.rate.get().equals("Day") ? 86_400_000.0 : 3_600_000.0; }

    private static String suffix() { return feature.rate.get().equals("Day") ? "/day" : "/h"; }

    /** Count, rate and coins for one drop: "Crude Gabagool  x3,210  1.2K/day  640K". */
    private static void dropLine(Panel p, String indent, String item, long count, double perMs, boolean rated) {
        String rate = rated ? Text.coins(perMs * periodMs()) + suffix() : "";
        p.row(new int[]{Text.rarityColor(ItemPricer.tier(item)), WHITE, GOLD, AQUA},
                indent + item, "x" + Text.count(count), Text.coins(each(item) * count), rate);
    }

    private static HudWidget.Content panel(boolean preview) {
        Panel p = new Panel("Minion Profit", GOLD, icon());
        if (preview) {
            p.tag("2.4M/day", GOLD, null);
            p.row(new int[]{LABEL, WHITE, WHITE, GREEN}, "Inferno XI", "", "1.1M", "820K/day");
            p.row(new int[]{LABEL, WHITE, WHITE, GREEN}, "Snow XI", "", "54K", "41K/day");
            p.divider();
            p.row(new int[]{GRAY}, "Drops (all minions)");
            p.row(new int[]{WHITE, WHITE, GOLD, AQUA}, "Crude Gabagool", "x3,210", "640K", "1.2K/day");
            p.row(new int[]{WHITE, WHITE, GOLD, AQUA}, "Snow Block", "x8,400", "54K", "6.3K/day");
            return p.build();
        }

        List<Row> rows = new ArrayList<>();
        double totalRate = 0;
        boolean anyRate = false;
        Map<String, Drop> drops = new HashMap<>();
        for (Minion m : MinionStore.all()) {
            if (m.lastStorage == null) continue;
            double v = value(m);
            rows.add(new Row(m, v));
            long w = m.watchedMs();
            boolean rated = w >= MIN_WATCH;
            if (rated) { totalRate += v / w; anyRate = true; }
            for (Map.Entry<String, Long> e : m.produced.entrySet()) {
                Drop d = drops.computeIfAbsent(e.getKey(), k -> new Drop());
                d.count += e.getValue();
                if (rated) { d.perMs += (double) e.getValue() / w; d.rated = true; }
            }
        }
        rows.sort((a, b) -> Double.compare(rate(b), rate(a)));

        if (anyRate) p.tag(Text.coins(totalRate * periodMs()) + suffix(), GOLD, null);
        if (!ItemPricer.pricesLoaded()) p.note("Prices: " + ItemPricer.priceStatus(), GRAY);

        int max = (int) Math.round(feature.maxRows.get()), shown = 0;
        for (Row r : rows) {
            if (shown++ >= max) break;
            long w = r.m().watchedMs();
            p.row(new int[]{LABEL, WHITE, WHITE, w >= MIN_WATCH ? GREEN : GRAY},
                    r.m().shortName(), "", Text.coins(r.value()), perPeriod(r.value(), w));
            if (feature.perMinionDrops.get()) {
                r.m().produced.entrySet().stream()
                        .sorted((a, b) -> Double.compare(each(b.getKey()) * b.getValue(), each(a.getKey()) * a.getValue()))
                        .forEach(e -> dropLine(p, "  ", e.getKey(), e.getValue(),
                                w > 0 ? (double) e.getValue() / w : 0, w >= MIN_WATCH));
            }
        }
        if (rows.size() > max && max > 0) p.note("+" + (rows.size() - max) + " more", GRAY);

        int top = (int) Math.round(feature.topItems.get());
        if (top > 0 && !drops.isEmpty()) {
            p.divider();
            p.row(new int[]{GRAY}, "Drops (all minions)");
            drops.entrySet().stream()
                    .sorted((a, b) -> Double.compare(each(b.getKey()) * b.getValue().count, each(a.getKey()) * a.getValue().count))
                    .limit(top)
                    .forEach(e -> dropLine(p, "", e.getKey(), e.getValue().count, e.getValue().perMs, e.getValue().rated));
            if (drops.size() > top) p.note("+" + (drops.size() - top) + " more drops", GRAY);
        }
        if (rows.isEmpty()) p.note("Open a minion to start counting", GRAY);
        return p.build();
    }

    private static double rate(Row r) {
        long w = r.m().watchedMs();
        return w <= 0 ? 0 : r.value() / w;
    }
}
