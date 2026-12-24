package vi.modid.fishing;

import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.skyblock.ItemPricer;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Fishing Tracker: profit, sea creatures, bait, trophy fish / frogs and treasure, split by area and fishing type,
 * for this session and for all time. All-time numbers are saved to config/skyhub_fishing.json.
 */
public class FishingFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long SAVE_EVERY_MS = 30_000;

    public static final String AUTO = "Auto";
    public static final List<String> TYPES = List.of("Water", "Lava", "Treasure", "Trophy Fish", "Trophy Frogs");
    public static final List<String> VIEWS = List.of("Session", "Total");

    public final Setting.Bool showProfit = add(new Setting.Bool("show_profit", "Show Fishing Profit Panel", true));
    public final Setting.Bool showCreatures = add(new Setting.Bool("show_creatures", "Show Sea Creatures & Bait Panel", true));
    public final Setting.Choice view = add(new Setting.Choice("view", "Panels Show (click the tag in your inventory)", VIEWS, "Session"));
    public final Setting.Choice type = add(new Setting.Choice("type", "Fishing Type", withAuto(), AUTO));
    public final Setting.Slider pauseAfter = add(new Setting.Slider("pause_after", "Pause After (min idle)", 2, 1, 15, 1));
    public final Setting.Choice priceMode = add(new Setting.Choice("price_mode", "Price Mode", List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
    public final Setting.Slider tax = add(new Setting.Slider("tax", "Bazaar Tax (%)", 1.25, 0, 5, 0.25));
    public final Setting.Bool npcFallback = add(new Setting.Bool("npc_fallback", "Use NPC Price When Not On Bazaar", true));
    public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Max Item Lines", 8, 0, 25, 1));
    public final Setting.Slider maxCreatures = add(new Setting.Slider("max_creatures", "Max Sea Creature Lines", 10, 3, 30, 1));
    public final Setting.Action openStats = add(new Setting.Action("open_stats", "Fishing Stats (every area)", "Open",
            () -> vi.modid.client.gui.FishingStatsScreen.open(this)));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Positions & Sizes"));
    public final Setting.Slider profitX = inLayout(new Setting.Slider("profit_x", "Profit Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider profitY = inLayout(new Setting.Slider("profit_y", "Profit Panel Y (%)", 35, 0, 100, 1));
    public final Setting.Slider profitScale = inLayout(new Setting.Slider("profit_scale", "Profit Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Slider creatureX = inLayout(new Setting.Slider("creature_x", "Creature Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider creatureY = inLayout(new Setting.Slider("creature_y", "Creature Panel Y (%)", 35, 0, 100, 1));
    public final Setting.Slider creatureScale = inLayout(new Setting.Slider("creature_scale", "Creature Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Action refresh = add(new Setting.Action("refresh", "Prices + Sea Creature List", "Refresh Now", this::refreshData));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Fishing Chat / Bait / Items (debug)", false));
    public final Setting.Action resetSession = add(new Setting.Action("reset_session", "Session (every area)", "Reset", this::resetSession));
    public final Setting.Action resetHere = add(new Setting.Action("reset_here", "All-Time: Current Area & Type", "Reset", this::resetCurrentTotal).askFirst());
    public final Setting.Action resetAll = add(new Setting.Action("reset_all", "All-Time: Every Area", "Reset", this::resetAllTotals).askFirst());

    private final ItemPricer pricer = new ItemPricer();
    private FishingTracker tracker = new FishingTracker(null);
    private Path file;
    private long lastSave;

    public FishingFeature() {
        super("fishing_tracker", "Fishing Tracker",
                "Profit/hr, sea creatures & their rates, bait used, trophy fish/frogs and treasure - per area and fishing type, session or all-time.",
                Category.FISHING);
    }

    private static List<String> withAuto() {
        List<String> l = new ArrayList<>();
        l.add(AUTO);
        l.addAll(TYPES);
        return l;
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    // ------------------------------------------------------------------ lifecycle

    public void init(Path configDir) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("Sponge", "npc");
        pricer.init(configDir, "skyhub_fishing_prices.json", defaults);
        SeaCreatureData.init(configDir);
        file = configDir.resolve("skyhub_fishing.json");
        Map<String, FishingStats> saved = new LinkedHashMap<>();
        Map<String, FishingStats> loaded = SafeFiles.readJson(file, GSON, new TypeToken<Map<String, FishingStats>>() {}.getType(), LOGGER);
        if (loaded != null) saved.putAll(loaded);
        saved.values().removeIf(java.util.Objects::isNull);
        tracker = new FishingTracker(saved);
    }

    public void save() {
        if (file == null) return;
        try { SafeFiles.write(file, GSON.toJson(new TreeMap<>(tracker.totalAll()))); }
        catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
    }

    public void tick() {
        if (!isEnabled()) return;
        long now = System.currentTimeMillis();
        ItemPricer.tickShared();
        tracker.tick(now, pauseMs());
        if (now - lastSave > SAVE_EVERY_MS && tracker.takeDirty()) { lastSave = now; save(); }
    }

    public FishingTracker tracker() { return tracker; }
    public long pauseMs() { return (long) (pauseAfter.get() * 60_000); }

    /**
     * True while you're fishing (cast or catch within the pause window, and for a moment after leaving that island).
     * Other trackers use it to leave your loot alone.
     */
    public boolean active() { return isEnabled() && tracker.claimsLoot(System.currentTimeMillis(), pauseMs()); }

    public boolean showingTotal() { return "Total".equals(view.get()); }
    public void toggleView() { view.cycle(); vi.modid.core.ConfigManager.save(); }
    public void cycleType() { type.cycle(); vi.modid.core.ConfigManager.save(); }

    /**
     * Picks the fishing type for new catches.
     *  - A type chosen in the settings (or by clicking the panel) always wins.
     *  - Auto: Trophy Fish when lava fishing on the Crimson Isle with Trophy Hunter / Ember armor or after a trophy fish
     *    in the last 10 minutes; Trophy Frogs on the Lotus Atoll after a trophy frog in the last 10 minutes;
     *    otherwise Water or Lava from where your bobber is.
     */
    public String resolveType(boolean lava, boolean crimsonIsle, boolean lotusAtoll, boolean trophyArmor,
                              boolean recentTrophyFish, boolean recentTrophyFrog) {
        String chosen = type.get();
        if (!AUTO.equals(chosen)) return chosen;
        if (crimsonIsle && lava && (trophyArmor || recentTrophyFish)) return "Trophy Fish";
        if (lotusAtoll && !lava && recentTrophyFrog) return "Trophy Frogs";
        return lava ? "Lava" : "Water";
    }

    // ------------------------------------------------------------------ numbers for HUD / screen

    public record ItemLine(String name, long count, double value, boolean priced, boolean npc) {}

    public record Summary(String key, FishingStats stats, double itemValue, double profit, List<ItemLine> items) {}

    public Summary summarize(String key, FishingStats s) {
        boolean offer = "Sell Offer".equals(priceMode.get());
        double taxF = tax.get() / 100.0, value = 0;
        List<ItemLine> lines = new ArrayList<>();
        for (var e : s.items.entrySet()) {
            ItemPricer.Price p = pricer.price(e.getKey(), offer, taxF, npcFallback.get());
            double v = p.known() ? p.each() * e.getValue() : 0;
            value += v;
            lines.add(new ItemLine(e.getKey(), e.getValue(), v, p.known(), p.source() == ItemPricer.Source.NPC));
        }
        lines.sort(Comparator.comparingDouble(ItemLine::value).reversed().thenComparing(ItemLine::name));
        return new Summary(key, s, value, value + s.coins, lines);
    }

    /** The pile the HUD panels show right now: the current area/type, session or all-time. */
    public Summary current() {
        String key = tracker.bucket();
        FishingStats s = showingTotal() ? tracker.total(key) : tracker.session(key);
        long now = System.currentTimeMillis();
        // the HUD asks every frame; pricing once a second is enough. A reset or view change gives a new stats object.
        if (cached == null || cached.stats() != s || !cached.key().equals(key) || now - cachedAt >= 1000) {
            cached = summarize(key, s);
            cachedAt = now;
        }
        return cached;
    }

    private Summary cached;
    private long cachedAt;
    private final Map<String, Double> baitPrices = new java.util.HashMap<>();
    private long baitPricesAt;

    /** Price of one bait (for the bait cost line), 0 if unknown. */
    public double baitPrice(String bait) {
        long now = System.currentTimeMillis();
        if (now - baitPricesAt >= 1000) { baitPrices.clear(); baitPricesAt = now; }
        return baitPrices.computeIfAbsent(bait, b -> {
            ItemPricer.Price p = pricer.price(b, false, 0, false);
            return p.known() ? p.each() : 0.0;
        });
    }

    // ------------------------------------------------------------------ buttons

    public void refreshData() { pricer.refreshNow(); SeaCreatureData.refresh(true); }
    public void resetSession() { tracker.resetSession(); }
    public void resetCurrentTotal() { tracker.resetTotal(tracker.bucket()); save(); }
    public void resetAllTotals() { tracker.resetAllTotals(); save(); }
}
