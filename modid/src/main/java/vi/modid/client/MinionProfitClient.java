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

    private static HudWidget.Content panel(boolean preview) {
        Panel p = new Panel("Minion Profit", GOLD, icon());
        if (preview) {
            p.tag("2.4M/day", null);
            p.line("Inferno XI", LABEL, "1.1M", WHITE, "820K/day", GREEN);
            p.line("Snow XI", LABEL, "54K", WHITE, "41K/day", GREEN);
            p.divider();
            p.line("Crude Gabagool", LABEL, "x3,210", WHITE, "640K", GOLD);
            return p.build();
        }

        List<Row> rows = new ArrayList<>();
        double totalRate = 0;
        boolean anyRate = false;
        Map<String, Long> items = new HashMap<>();
        for (Minion m : MinionStore.all()) {
            if (m.lastStorage == null) continue;
            double v = value(m);
            rows.add(new Row(m, v));
            long w = m.watchedMs();
            if (w >= MIN_WATCH) { totalRate += v / w; anyRate = true; }
            for (Map.Entry<String, Long> e : m.produced.entrySet()) items.merge(e.getKey(), e.getValue(), Long::sum);
        }
        rows.sort((a, b) -> Double.compare(rate(b), rate(a)));

        boolean day = feature.rate.get().equals("Day");
        if (anyRate) p.tag(Text.coins(totalRate * (day ? 86_400_000.0 : 3_600_000.0)) + (day ? "/day" : "/h"), GOLD, null);
        if (!ItemPricer.pricesLoaded()) p.note("Prices: " + ItemPricer.priceStatus(), GRAY);

        int max = (int) Math.round(feature.maxRows.get()), shown = 0;
        for (Row r : rows) {
            if (shown++ >= max) break;
            p.line(r.m().shortName(), LABEL, Text.coins(r.value()), WHITE, perPeriod(r.value(), r.m().watchedMs()),
                    r.m().watchedMs() >= MIN_WATCH ? GREEN : GRAY);
        }
        if (rows.size() > max && max > 0) p.note("+" + (rows.size() - max) + " more", GRAY);

        int top = (int) Math.round(feature.topItems.get());
        if (top > 0 && !items.isEmpty()) {
            p.divider();
            items.entrySet().stream()
                    .sorted((a, b) -> Double.compare(each(b.getKey()) * b.getValue(), each(a.getKey()) * a.getValue()))
                    .limit(top)
                    .forEach(e -> p.line(e.getKey(), Text.rarityColor(ItemPricer.tier(e.getKey())), "x" + Text.count(e.getValue()), WHITE,
                            Text.coins(each(e.getKey()) * e.getValue()), GOLD));
        }
        if (rows.isEmpty()) p.note("Open a minion to start counting", GRAY);
        return p.build();
    }

    private static double rate(Row r) {
        long w = r.m().watchedMs();
        return w <= 0 ? 0 : r.value() / w;
    }
}
