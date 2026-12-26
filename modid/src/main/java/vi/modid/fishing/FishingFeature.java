package vi.modid.fishing;

import vi.modid.core.Profiles;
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
import vi.modid.tracker.Periods;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;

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
 * for this session, today and all time. All-time numbers are saved to config/skyhub_fishing.json,
 * Session and Daily to config/skyhub_fishing_periods.json.
 */
public class FishingFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long SAVE_EVERY_MS = 30_000;

    public static final String AUTO = "Auto";
    public static final List<String> TYPES = List.of("Water", "Lava", "Treasure", "Trophy Fish", "Trophy Frogs");
    /** How long after a cast or catch loot still counts as fishing (other trackers leave it alone). */
    private static final long LOOT_WINDOW_MS = 120_000;

    public final Setting.Bool showProfit = add(new Setting.Bool("show_profit", "Show Fishing Profit Panel", true));
    public final Setting.Bool showCreatures = add(new Setting.Bool("show_creatures", "Show Sea Creatures & Bait Panel", true));
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    public final ResetArm resetArm = new ResetArm();
    public final Setting.Choice type = add(new Setting.Choice("type", "Fishing Type", withAuto(), AUTO));
    public final Setting.Slider idle = add(TrackerUi.idleSlider());
    public final Setting.Choice priceMode = add(new Setting.Choice("price_mode", "Price Mode", List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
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
    private Path file, periodsFile;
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
        Profiles.store(this::saveOnExit, this::load);
    }

    private void load() {
        file = Profiles.file("skyhub_fishing.json");
        Map<String, FishingStats> saved = new LinkedHashMap<>();
        Map<String, FishingStats> loaded = SafeFiles.readJson(file, GSON, new TypeToken<Map<String, FishingStats>>() {}.getType(), LOGGER);
        if (loaded != null) saved.putAll(loaded);
        saved.values().removeIf(java.util.Objects::isNull);
        tracker = new FishingTracker(saved);
        periodsFile = Profiles.file("skyhub_fishing_periods.json");
        tracker.load(SafeFiles.readJson(periodsFile, GSON, new TypeToken<Periods<Map<String, FishingStats>>>() {}.getType(), LOGGER));
    }

    public void save() {
        if (file == null) return;
        synchronized (tracker) {
            try {
                SafeFiles.write(file, GSON.toJson(new TreeMap<>(tracker.totalAll())));
                SafeFiles.write(periodsFile, GSON.toJson(tracker.periods()));
            } catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
        }
    }

    public void saveOnExit() {
        tracker.flush();
        save();
    }

    public void tick() {
        if (!isEnabled()) return;
        long now = System.currentTimeMillis();
        ItemPricer.tickShared();
        tracker.tick(now, TrackerUi.ms(idle));
        if (now - lastSave > SAVE_EVERY_MS && tracker.takeDirty()) { lastSave = now; save(); }
    }

    public FishingTracker tracker() { return tracker; }
    public long lootWindowMs() { return LOOT_WINDOW_MS; }

    /**
     * True while you're fishing (cast or catch in the last 2 minutes, and for a moment after leaving that island).
     * Other trackers use it to leave your loot alone.
     */
    public boolean active() { return isEnabled() && tracker.claimsLoot(System.currentTimeMillis(), lootWindowMs()); }

    public boolean showingTotal() { return Views.TOTAL.equals(view.get()); }
    public void cycleType() { type.cycle(); vi.modid.core.ConfigManager.save(); }

    /**
     * The fishing type Auto picks for new catches (a type chosen in the settings or by clicking the panel wins over it):
     * Trophy Fish when lava fishing on the Crimson Isle with Trophy Hunter / Ember armor or after a trophy fish
     * in the last 10 minutes; Trophy Frogs on the Lotus Atoll after a trophy frog in the last 10 minutes;
     * otherwise Water or Lava from where your bobber is.
     */
    public String autoType(boolean lava, boolean crimsonIsle, boolean lotusAtoll, boolean trophyArmor,
                           boolean recentTrophyFish, boolean recentTrophyFrog) {
        if (crimsonIsle && lava && (trophyArmor || recentTrophyFish)) return "Trophy Fish";
        if (lotusAtoll && !lava && recentTrophyFrog) return "Trophy Frogs";
        return lava ? "Lava" : "Water";
    }

    // ------------------------------------------------------------------ numbers for HUD / screen

    public record ItemLine(String name, long count, double value, boolean priced, boolean npc) {}

    public record Summary(String key, FishingStats stats, double itemValue, double profit, List<ItemLine> items) {}

    public Summary summarize(String key, FishingStats s) {
        boolean offer = "Sell Offer".equals(priceMode.get());
        double taxF = vi.modid.core.Features.MOD_SETTINGS.taxFraction(), value = 0;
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

    /** The pile the HUD panels show right now: the current area/type, Session, Daily or Total. */
    public Summary current() {
        String key = tracker.bucket();
        FishingStats s = showingTotal() ? tracker.total(key)
                : Views.DAILY.equals(view.get()) ? tracker.daily(key) : tracker.session(key);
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
