package vi.modid.foraging;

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
 * Foraging Tracker: logs and drops, Tree Gifts, whispers and profit per hour, separately for Galatea,
 * Torrhus Canyon and The Park, for this session and all time (config/skyhub_foraging.json).
 */
public class ForagingFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long SAVE_EVERY_MS = 30_000;

    public static final String GALATEA = "Galatea", TORRHUS = "Torrhus Canyon", PARK = "The Park";

    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    public final ResetArm resetArm = new ResetArm();
    public final Setting.Bool galatea = add(new Setting.Bool("galatea", "Track on Galatea", true));
    public final Setting.Bool torrhus = add(new Setting.Bool("torrhus", "Track in Torrhus Canyon", true));
    public final Setting.Bool park = add(new Setting.Bool("park", "Track in The Park", true));
    public final Setting.Slider idle = add(TrackerUi.idleSlider());
    public final Setting.Choice priceMode = add(new Setting.Choice("price_mode", "Price Mode", List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
    public final Setting.Bool npcFallback = add(new Setting.Bool("npc_fallback", "Use NPC Price When Not On Bazaar", true));
    public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Max Item Lines", 8, 0, 25, 1));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider hudX = inLayout(new Setting.Slider("hud_x", "Panel X (%)", 100, 0, 100, 1)); // Fishing Profit is on the left
    public final Setting.Slider hudY = inLayout(new Setting.Slider("hud_y", "Panel Y (%)", 100, 0, 100, 1));
    public final Setting.Slider hudScale = inLayout(new Setting.Slider("hud_scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Action refresh = add(new Setting.Action("refresh", "Prices", "Refresh Now", this::refreshPrices));
    public final Setting.Action history = add(new Setting.Action("history", "All-Time Per Island", "Print to Chat", this::printTotals));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Tree Gift Chat (debug)", false));
    public final Setting.Action resetSession = add(new Setting.Action("reset_session", "Session (every island)", "Reset", this::resetSession));
    public final Setting.Action resetHere = add(new Setting.Action("reset_here", "All-Time: This Island", "Reset", this::resetCurrentTotal).askFirst());
    public final Setting.Action resetAll = add(new Setting.Action("reset_all", "All-Time: Every Island", "Reset", this::resetAllTotals).askFirst());

    private final ItemPricer pricer = new ItemPricer();
    private ForagingTracker tracker = new ForagingTracker(null);
    private Path file, periodsFile;
    private long lastSave;
    private String lastIsland = GALATEA;

    public ForagingFeature() {
        super("foraging_tracker", "Foraging Tracker",
                "Logs, drops, Tree Gifts, whispers and profit/hr - separately for Galatea, Torrhus Canyon and The Park, session or all-time.",
                Category.FORAGING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    public void init(Path configDir) {
        pricer.init(configDir, "skyhub_foraging_prices.json", Map.of());
        Profiles.store(this::saveOnExit, this::load);
    }

    private void load() {
        file = Profiles.file("skyhub_foraging.json");
        Map<String, ForagingStats> saved = new LinkedHashMap<>();
        Map<String, ForagingStats> loaded = SafeFiles.readJson(file, GSON, new TypeToken<Map<String, ForagingStats>>() {}.getType(), LOGGER);
        if (loaded != null) saved.putAll(loaded);
        saved.values().removeIf(java.util.Objects::isNull);
        tracker = new ForagingTracker(saved);
        periodsFile = Profiles.file("skyhub_foraging_periods.json");
        tracker.load(SafeFiles.readJson(periodsFile, GSON, new TypeToken<Periods<Map<String, ForagingStats>>>() {}.getType(), LOGGER));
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

    public ForagingTracker tracker() { return tracker; }
    /** How long after chopping loot still counts as foraging. */
    public long lootWindowMs() { return 120_000; }

    /** The island name to track under, or "" if this island isn't one we track. */
    public String trackedIsland(boolean isGalatea, boolean isTorrhus, boolean isPark) {
        String i = isGalatea && galatea.get() ? GALATEA : isTorrhus && torrhus.get() ? TORRHUS : isPark && park.get() ? PARK : "";
        if (!i.isEmpty()) lastIsland = i;
        return i;
    }

    /** True while you're foraging. Other trackers (Mining Profit) use it to leave your logs alone. */
    public boolean active() {
        return isEnabled() && !tracker.island().isEmpty() && tracker.recently(System.currentTimeMillis(), lootWindowMs());
    }

    
    public record ItemLine(String name, long count, double value, boolean priced, boolean npc) {}

    public record Summary(String island, ForagingStats stats, double profit, List<ItemLine> items) {}

    /** What the panel shows: the island you're on (or were last on), Session, Daily or Total. */
    public Summary current() {
        String island = tracker.island().isEmpty() ? lastIsland : tracker.island();
        ForagingStats s = Views.TOTAL.equals(view.get()) ? tracker.total(island)
                : Views.DAILY.equals(view.get()) ? tracker.daily(island) : tracker.session(island);
        long now = System.currentTimeMillis();
        // the HUD asks every frame; pricing once a second is enough. A reset, another view or island is another stats object.
        if (cached == null || cached.stats() != s || now - cachedAt >= 1000) {
            cached = summarize(island, s);
            cachedAt = now;
        }
        return cached;
    }

    private Summary cached;
    private long cachedAt;

    public Summary summarize(String island, ForagingStats s) {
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
        return new Summary(island, s, value, lines);
    }

    public void refreshPrices() { pricer.refreshNow(); }
    public void resetSession() { tracker.resetSession(); }
    public void resetCurrentTotal() { tracker.resetTotal(tracker.island().isEmpty() ? lastIsland : tracker.island()); save(); }
    public void resetAllTotals() { tracker.resetAllTotals(); save(); }

    public void printTotals() {
        boolean any = false;
        for (String island : List.of(GALATEA, TORRHUS, PARK)) {
            ForagingStats s = tracker.totalAll().get(island);
            if (s == null || !s.started()) continue;
            any = true;
            Summary sum = summarize(island, s);
            vi.modid.client.Chat.say(String.format(java.util.Locale.ROOT, "§a%s§r: %s foraging, %,d tree gifts, profit %s (%s)",
                    island, vi.modid.skyblock.Text.duration(s.activeMs), s.gifts, vi.modid.skyblock.Text.coins(sum.profit()),
                    vi.modid.skyblock.Text.rate(sum.profit(), s.activeMs, true)));
        }
        if (!any) vi.modid.client.Chat.say("No foraging tracked yet.");
    }
}
