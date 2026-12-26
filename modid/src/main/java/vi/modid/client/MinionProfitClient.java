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
 * Items a Super Compactor turned into something better are taken off again, see {@link vi.modid.minions.MinionOutput}.
 */
public final class MinionProfitClient {
    /** Storage area of Hypixel's minion menu: rows 2-5, columns 4-8 (unconfirmed; the debug toggle logs it). */
    private static final int FIRST_ROW = 1, LAST_ROW = 4, FIRST_COL = 3, LAST_COL = 7;
    private static final long MIN_WATCH = 60 * 60_000L;

    private static MinionProfitFeature feature;
    private static final ItemPricer PRICER = new ItemPricer();
    private static ItemStack icon, infernoIcon;
    private static String lastLog = "";

    private MinionProfitClient() {}

    public static void register(MinionProfitFeature f, Path configDir) {
        feature = f;
        PRICER.init(configDir, "skyhub_minion_prices.json", new LinkedHashMap<>());
        f.onRefresh = PRICER::refreshNow;
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (f.isEnabled()) ItemPricer.tickShared();
        });
        // Main panel: drawn on top of the minion menu (interactive = drawn over chest screens), so by default it only
        // shows while a minion's menu is open. Inferno minions get their own panel that can stay up all the time.
        HudManager.register(new HudWidget("Minion Profit", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.showPanel.get() && (!f.onlyOnIsland.get() || onIsland()) && (MinionClient.minionMenuOpen()
                        ? f.onlyOpened.get() || hasData(false)
                        : !f.onlyInMenu.get() && hasData(false)),
                preview -> !preview && MinionClient.minionMenuOpen() && f.onlyOpened.get()
                        ? openedPanel() : panel(preview, false))
                .interactive()
                .where(HudWidget.Where.PRIVATE_ISLAND).when(HudWidget.When.ALWAYS));
        HudManager.register(new HudWidget("Minion Profit (Inferno)", f.infernoX, f.infernoY, f.infernoScale,
                () -> f.isEnabled() && f.showInferno.get() && f.separateInferno.get() && hasData(true) && (!f.onlyOnIsland.get() || onIsland()),
                preview -> panel(preview, true))
                .where(HudWidget.Where.PRIVATE_ISLAND).when(HudWidget.When.ALWAYS));
    }

    /** True if this minion belongs on the Inferno panel rather than the main one. */
    private static boolean onInfernoPanel(Minion m) {
        return feature.separateInferno.get() && skill(m.name).equals("Inferno");
    }

    public static boolean enabled() { return feature != null && feature.isEnabled(); }

    private static boolean onIsland() { return SkyBlockLocation.is("Private Island"); }

    /** inferno=true: any Inferno minion with data (for the Inferno panel); false: any other minion with data. */
    private static boolean hasData(boolean inferno) {
        for (Minion m : MinionStore.all()) if (m.lastStorage != null && onInfernoPanel(m) == inferno) return true;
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

        Minion m = MinionStore.getOrCreate(key, name, tier);
        boolean changed = m.look(cur, System.currentTimeMillis());

        if (log != null) {
            String s = log.toString();
            if (!s.equals(lastLog)) {
                lastLog = s;
                SkyHubClient.LOGGER.info("[minion profit] '{} {}' at {}{}\n  -> made so far: {}", name, tier, key, s, m.produced);
            }
        }
        return changed;
    }

    /** The menu of this minion was closed. Returns true if that needs writing to disk. */
    static boolean closed(String key, long opened) {
        Minion m = MinionStore.get(key);
        return m != null && m.closed(opened);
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

    private static final long PRICES_FOR_MS = 1000;
    private static final Map<String, Double> EACH = new HashMap<>();
    private static long pricedAt;

    /** Coins for one of this item. The panels ask for it many times a frame, so it is looked up once a second. */
    private static double each(String item) { return EACH.computeIfAbsent(item, MinionProfitClient::lookUp); }

    /** Call it before building a panel, never during: a price that changes halfway through a sort breaks the sort. */
    private static void refreshPrices() {
        long now = System.currentTimeMillis();
        if (now - pricedAt < PRICES_FOR_MS) return;
        pricedAt = now;
        EACH.clear();
    }

    private static double lookUp(String item) {
        String mode = feature.priceMode.get();
        if (mode.equals("NPC Sell")) {
            var info = ItemPricer.items().find(item);
            if (info != null && info.npcPrice() > 0) return info.npcPrice();
        }
        return PRICER.price(item, mode.equals("Sell Offer"), vi.modid.core.Features.MOD_SETTINGS.taxFraction(), feature.npcFallback.get()).each();
    }

    /** Coins of everything it made. Items used up by compacting count below 0, but a minion never makes a loss. */
    private static double value(Minion m) {
        double v = 0;
        for (Map.Entry<String, Long> e : m.produced.entrySet()) v += each(e.getKey()) * e.getValue();
        return Math.max(0, v);
    }

    /** The items it made, worth most first. */
    private static List<Map.Entry<String, Long>> made(Minion m) {
        return m.produced.entrySet().stream().filter(e -> e.getValue() > 0)
                .sorted((x, y) -> Double.compare(each(y.getKey()) * y.getValue(), each(x.getKey()) * x.getValue())).toList();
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
        String rate = rated && perMs > 0 ? Text.coins(perMs * periodMs()) + suffix() : "";
        p.row(new int[]{Text.rarityColor(ItemPricer.tier(item)), WHITE, GOLD, AQUA},
                indent + item, "x" + Text.count(count), Text.coins(each(item) * count), rate);
    }

    private static ItemStack infernoIcon() {
        if (infernoIcon == null) infernoIcon = new ItemStack(Items.BLAZE_POWDER);
        return infernoIcon;
    }

    /** The panel while a minion's menu is open: just that minion, its coins, rate and every drop it made. */
    private static HudWidget.Content openedPanel() {
        refreshPrices();
        Panel p = new Panel("Minion Profit", GOLD, icon());
        String key = MinionClient.openMinionKey();
        Minion m = key == null ? null : MinionStore.get(key);
        if (m == null || m.lastStorage == null) {
            p.note(key == null ? "Look at the minion, then open it" : "First look: counting starts next visit", GRAY);
            return p.build();
        }
        double v = value(m);
        long w = m.watchedMs();
        boolean rated = w >= MIN_WATCH;
        if (rated) p.tag(perPeriod(v, w), GOLD, null);
        if (!ItemPricer.pricesLoaded()) p.note("Prices: " + ItemPricer.priceStatus(), GRAY);
        p.divider();
        p.row(new int[]{groupColor(skill(m.name)), WHITE, WHITE, rated ? GREEN : GRAY},
                m.shortName(), "", Text.coins(v), perPeriod(v, w));
        List<Map.Entry<String, Long>> made = made(m);
        if (made.isEmpty()) {
            p.note("  Nothing new since your last look", GRAY);
        } else {
            p.row(new int[]{GRAY}, "  Drops");
            made.forEach(e -> dropLine(p, "    ", e.getKey(), e.getValue(), w > 0 ? (double) e.getValue() / w : 0, rated));
        }
        return p.build();
    }

    /** inferno=true builds the Inferno-only panel; false builds the main panel (everything else). */
    private static HudWidget.Content panel(boolean preview, boolean inferno) {
        Panel p = inferno ? new Panel("Minion Profit (Inferno)", RED, infernoIcon()) : new Panel("Minion Profit", GOLD, icon());
        if (preview && inferno) {
            p.tag("820K/day", GOLD, null);
            p.divider();
            p.row(new int[]{RED, WHITE, WHITE, GREEN}, "Inferno", "", "1.1M", "820K/day");
            p.row(new int[]{LABEL, WHITE, WHITE, GREEN}, "  Inferno XI", "", "1.1M", "820K/day");
            p.row(new int[]{GRAY}, "  Drops");
            p.row(new int[]{WHITE, WHITE, GOLD, AQUA}, "    Crude Gabagool", "x3,210", "640K", "1.2K/day");
            return p.build();
        }
        if (preview && feature.separateInferno.get()) {
            p.tag("1.6M/day", GOLD, null);
            p.divider();
            p.row(new int[]{AQUA, WHITE, WHITE, GREEN}, "Mining", "", "54K", "41K/day");
            p.row(new int[]{LABEL, WHITE, WHITE, GREEN}, "  Snow XI", "", "54K", "41K/day");
            p.row(new int[]{GRAY}, "  Drops");
            p.row(new int[]{WHITE, WHITE, GOLD, AQUA}, "    Snow Block", "x8,400", "54K", "6.3K/day");
            return p.build();
        }
        if (preview) {
            p.tag("2.4M/day", GOLD, null);
            p.divider();
            p.row(new int[]{RED, WHITE, WHITE, GREEN}, "Inferno", "", "1.1M", "820K/day");
            p.row(new int[]{LABEL, WHITE, WHITE, GREEN}, "  Inferno XI", "", "1.1M", "820K/day");
            p.row(new int[]{GRAY}, "  Drops");
            p.row(new int[]{WHITE, WHITE, GOLD, AQUA}, "    Crude Gabagool", "x3,210", "640K", "1.2K/day");
            p.divider();
            p.row(new int[]{AQUA, WHITE, WHITE, GREEN}, "Mining", "", "54K", "41K/day");
            p.row(new int[]{LABEL, WHITE, WHITE, GREEN}, "  Snow XI", "", "54K", "41K/day");
            p.row(new int[]{GRAY}, "  Drops");
            p.row(new int[]{WHITE, WHITE, GOLD, AQUA}, "    Snow Block", "x8,400", "54K", "6.3K/day");
            return p.build();
        }

        refreshPrices();
        Map<String, List<Row>> groups = new LinkedHashMap<>();
        for (String g : GROUP_ORDER) groups.put(g, new ArrayList<>());
        double totalRate = 0;
        boolean anyRate = false;
        boolean bySkill = feature.groupBySkill.get();
        for (Minion m : MinionStore.all()) {
            if (m.lastStorage == null || onInfernoPanel(m) != inferno) continue;
            double v = value(m);
            String group = inferno ? "Inferno" : bySkill ? skill(m.name) : "All Minions";
            groups.computeIfAbsent(group, k -> new ArrayList<>()).add(new Row(m, v));
            long w = m.watchedMs();
            if (w >= MIN_WATCH) { totalRate += v / w; anyRate = true; }
        }

        if (anyRate) p.tag(Text.coins(totalRate * periodMs()) + suffix(), GOLD, null);
        if (!ItemPricer.pricesLoaded()) p.note("Prices: " + ItemPricer.priceStatus(), GRAY);

        int max = (int) Math.round(feature.maxRows.get());
        int top = (int) Math.round(feature.topItems.get());
        boolean any = false;
        for (Map.Entry<String, List<Row>> g : groups.entrySet()) {
            List<Row> rows = g.getValue();
            if (rows.isEmpty()) continue;
            any = true;
            rows.sort((a, b) -> Double.compare(rate(b), rate(a)));
            p.divider();

            double gValue = 0, gRate = 0;
            boolean gRated = false;
            Map<String, Drop> drops = new HashMap<>();
            for (Row r : rows) {
                gValue += r.value();
                long w = r.m().watchedMs();
                boolean rated = w >= MIN_WATCH;
                if (rated) { gRate += r.value() / w; gRated = true; }
                for (Map.Entry<String, Long> e : r.m().produced.entrySet()) {
                    Drop d = drops.computeIfAbsent(e.getKey(), k -> new Drop());
                    d.count += e.getValue();
                    if (rated) { d.perMs += (double) e.getValue() / w; d.rated = true; }
                }
            }
            drops.values().removeIf(d -> d.count <= 0);
            p.row(new int[]{groupColor(g.getKey()), WHITE, WHITE, GREEN}, g.getKey(), "", Text.coins(gValue),
                    gRated ? Text.coins(gRate * periodMs()) + suffix() : "");

            int shown = 0;
            for (Row r : rows) {
                if (shown++ >= max) break;
                long w = r.m().watchedMs();
                p.row(new int[]{LABEL, WHITE, WHITE, w >= MIN_WATCH ? GREEN : GRAY},
                        "  " + r.m().shortName(), "", Text.coins(r.value()), perPeriod(r.value(), w));
                if (feature.perMinionDrops.get()) {
                    made(r.m()).forEach(e -> dropLine(p, "    ", e.getKey(), e.getValue(),
                            w > 0 ? (double) e.getValue() / w : 0, w >= MIN_WATCH));
                }
            }
            if (rows.size() > max && max > 0) p.note("  +" + (rows.size() - max) + " more minions", GRAY);

            if (top > 0 && !drops.isEmpty()) {
                p.row(new int[]{GRAY}, "  Drops");
                drops.entrySet().stream()
                        .sorted((x, y) -> Double.compare(each(y.getKey()) * y.getValue().count, each(x.getKey()) * x.getValue().count))
                        .limit(top)
                        .forEach(e -> dropLine(p, "    ", e.getKey(), e.getValue().count, e.getValue().perMs, e.getValue().rated));
                if (drops.size() > top) p.note("    +" + (drops.size() - top) + " more drops", GRAY);
            }
        }
        if (!any) p.note("Open a minion to start counting", GRAY);
        return p.build();
    }

    // ------------------------------------------------------------------ skill groups

    private static final List<String> GROUP_ORDER = List.of("Inferno", "Farming", "Mining", "Combat", "Foraging", "Fishing", "Other");
    private static final Map<String, String> SKILL = new HashMap<>();
    static {
        put("Farming", "wheat", "carrot", "potato", "pumpkin", "melon", "mushroom", "cocoa beans", "cactus", "sugar cane",
                "nether wart", "flower", "sunflower", "chicken", "cow", "pig", "sheep", "rabbit");
        put("Mining", "cobblestone", "obsidian", "glowstone", "gravel", "sand", "red sand", "ice", "snow", "coal", "iron",
                "gold", "diamond", "lapis", "redstone", "emerald", "quartz", "end stone", "mithril", "hard stone", "mycelium");
        put("Combat", "zombie", "revenant", "voidling", "vampire", "skeleton", "creeper", "spider", "tarantula",
                "cave spider", "blaze", "magma cube", "enderman", "ghast", "slime");
        put("Foraging", "oak", "birch", "spruce", "dark oak", "acacia", "jungle", "mangrove", "fig");
        put("Fishing", "fishing", "clay");
    }

    private static void put(String skill, String... types) { for (String t : types) SKILL.put(t, skill); }

    /** "Inferno Minion" -> "Inferno", "Snow Minion" -> "Mining", unknown -> "Other". */
    static String skill(String minionName) {
        String t = minionName.toLowerCase(Locale.ROOT).replace(" minion", "").trim();
        if (t.equals("inferno")) return "Inferno";
        return SKILL.getOrDefault(t, "Other");
    }

    private static int groupColor(String g) {
        return switch (g) {
            case "Inferno" -> RED;
            case "Farming" -> LIME;
            case "Mining" -> AQUA;
            case "Combat" -> ORANGE;
            case "Foraging" -> GREEN;
            case "Fishing" -> BLUE;
            default -> PURPLE;
        };
    }

    private static double rate(Row r) {
        long w = r.m().watchedMs();
        return w <= 0 ? 0 : r.value() / w;
    }
}
