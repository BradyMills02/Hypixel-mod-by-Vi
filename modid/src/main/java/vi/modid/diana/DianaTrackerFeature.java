package vi.modid.diana;

import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.client.Chat;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.tracker.Periods;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;
import vi.modid.skyblock.LowestBinPrices;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Diana Tracker: time spent, burrows, Crown of Avarice coins and loot value, per session and per
 * mayor term. Term totals are saved to config/skyhub_diana.json so they survive restarts.
 */
public class DianaTrackerFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long SAVE_EVERY_MS = 30_000;

    // three HUD panels, each with its own switch; loot and crown have a Session / Daily / Total / Event view
    public final Setting.Bool showLoot = add(new Setting.Bool("show_loot", "Show Diana Loot Panel", true));
    public final Setting.Choice lootView = add(TrackerUi.eventView("loot_view"));
    public final Setting.Bool showCrown = add(new Setting.Bool("show_crown_panel", "Show Crown of Avarice Panel", true));
    public final Setting.Choice crownView = add(TrackerUi.eventView("crown_view"));
    public final ResetArm resetArm = new ResetArm();
    public final Setting.Bool showStats = add(new Setting.Bool("show_stats", "Show Diana Stats Panel", true));
    public final Setting.Bool crownAsProfit = add(new Setting.Bool("crown_profit", "Count Crown Coins as Profit", true));
    public final Setting.Slider idle = add(TrackerUi.idleSlider());
    public final Setting.Choice priceMode = add(new Setting.Choice("price_mode", "Price Mode",
            List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
    public final Setting.Slider tax = add(new Setting.Slider("tax", "Bazaar Tax (%)", 1.25, 0, 5, 0.25));
    public final Setting.Bool auctionPrices = add(new Setting.Bool("auction_prices", "Use Auction Prices (Lowest BIN)", true));
    /** Drops you can switch to NPC sell price. Pet items and the Hilt start on. */
    private static final String[][] NPC_DROPS = {
            {"Crochet Tiger Plushie", "Pet Item"}, {"Antique Remedies", "Pet Item"},
            {"Dwarf Turtle Shelmet", "Pet Item"}, {"Minos Relic", "Pet Item"},
            {"Hilt of Revelations", "Handle"},
            {"Daedalus Stick", ""}, {"Washed-up Souvenir", ""}, {"Cretan Urn", ""},
            {"Crown of Greed", ""}, {"Shimmering Wool", ""}, {"Enchanted Ancient Claw", ""}};
    private final Map<String, Setting.Bool> npcToggles = new LinkedHashMap<>();
    {
        for (String[] d : NPC_DROPS) {
            String key = DianaChat.norm(d[0]);
            boolean def = !d[1].isEmpty();
            String label = "NPC Price" + (d[1].isEmpty() ? "" : " (" + d[1] + ")") + ": " + d[0];
            npcToggles.put(key, add(new Setting.Bool("npc_" + key.replace(' ', '_'), label, def)));
        }
    }
    public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Max Item Lines", 6, 0, 20, 1));
    // positions & sizes, tucked in a dropdown (you can also drag them with Mod Settings > Edit HUD)
    public final Setting.Group panelLayout = add(new Setting.Group("panel_layout", "Panel Positions & Sizes"));
    public final Setting.Slider lootX = inLayout(new Setting.Slider("hud_x", "Loot Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider lootY = inLayout(new Setting.Slider("hud_y", "Loot Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider lootScale = inLayout(new Setting.Slider("hud_scale", "Loot Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Slider statsX = inLayout(new Setting.Slider("stats_x", "Stats Panel X (%)", 40, 0, 100, 1));
    public final Setting.Slider statsY = inLayout(new Setting.Slider("stats_y", "Stats Panel Y (%)", 0, 0, 100, 1));
    public final Setting.Slider statsScale = inLayout(new Setting.Slider("stats_scale", "Stats Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Slider crownX = inLayout(new Setting.Slider("crown_x", "Crown Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider crownY = inLayout(new Setting.Slider("crown_y", "Crown Panel Y (%)", 0, 0, 100, 1));
    public final Setting.Slider crownScale = inLayout(new Setting.Slider("crown_scale", "Crown Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Action refresh = add(new Setting.Action("refresh_prices", "Prices (Bazaar + Auction + manual file)", "Refresh Now", this::refreshPrices));
    public final Setting.Action crownSources = add(new Setting.Action("crown_sources", "Crown Coin Sources", "Open",
            () -> vi.modid.client.gui.CrownSourcesScreen.open(this)));
    public final Setting.Action history = add(new Setting.Action("history", "Past Mayor Terms", "Print to Chat", this::printHistory));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Diana Chat / Crown Reads (debug)", false));
    public final Setting.Action resetSession = add(new Setting.Action("reset_session", "Session", "Reset", this::resetSession));
    public final Setting.Action resetTerm = add(new Setting.Action("reset_term", "This Mayor Term", "Reset", this::resetTerm).askFirst());
    public final Setting.Action resetSince = add(new Setting.Action("reset_since", "Diana Stats (mobs since...)", "Reset", this::resetSince).askFirst());

    private DianaSince since = new DianaSince(null);
    private Path sinceFile;

    private final DianaPrices prices = new DianaPrices();
    private DianaTracker tracker = new DianaTracker(null);
    private Path file, periodsFile;
    private long lastSave;
    private volatile long lastDigMs, leftMs; // leftMs: when you left the island you dug on, 0 = still there
    private String lastIsland = "";

    /** How long after the last burrow we still treat sack gains as Diana loot ([Sacks] lags up to ~30s). */
    public static final long DIGGING_WINDOW_MS = 120_000;

    /** True while you're digging Diana burrows in the Hub (a burrow line in the last 2 minutes), and for a moment after leaving. */
    public boolean diggingInHub() {
        long now = System.currentTimeMillis();
        return lastDigMs != 0 && now - lastDigMs <= DIGGING_WINDOW_MS && (leftMs == 0 || now - leftMs <= DianaTracker.LATE_SACK_MS);
    }

    /** The island you're on, "" while it isn't known. Going to another one ends Diana until you dig again. */
    public void onIsland(String island) {
        if (island.isEmpty()) return;
        if (!lastIsland.isEmpty() && !island.equals(lastIsland)) {
            long now = System.currentTimeMillis();
            if (leftMs == 0) leftMs = now;
            tracker.left(now);
        }
        lastIsland = island;
    }

    private <S extends Setting<?>> S inLayout(S setting) {
        setting.setGroup(panelLayout);
        return add(setting);
    }

    public DianaTrackerFeature() {
        super("diana_tracker", "Diana Tracker",
                "Time, burrows, Crown of Avarice coins/hr and profit/hr - Session, Daily, Total and per mayor term.",
                Category.EVENTS, "Diana");
    }

    // ---- lifecycle ----------------------------------------------------------------------

    public void init(Path configDir) {
        prices.init(configDir);
        file = configDir.resolve("skyhub_diana.json");
        Map<Integer, DianaStats> terms = new LinkedHashMap<>();
        Map<Integer, DianaStats> loaded = SafeFiles.readJson(file, GSON, new TypeToken<Map<Integer, DianaStats>>() {}.getType(), LOGGER);
        if (loaded != null) terms.putAll(loaded);
        terms.values().removeIf(java.util.Objects::isNull);
        tracker = new DianaTracker(terms);
        periodsFile = configDir.resolve("skyhub_diana_periods.json");
        tracker.load(SafeFiles.readJson(periodsFile, GSON, new TypeToken<Periods<DianaStats>>() {}.getType(), LOGGER));

        sinceFile = configDir.resolve("skyhub_diana_since.json");
        DianaSince.Data sd = SafeFiles.readJson(sinceFile, GSON, DianaSince.Data.class, LOGGER);
        since = new DianaSince(sd);
    }

    public void save() {
        if (file == null) return;
        synchronized (tracker) {
            try {
                SafeFiles.write(file, GSON.toJson(new TreeMap<>(tracker.terms())));
                SafeFiles.write(periodsFile, GSON.toJson(tracker.periods()));
            } catch (Exception e) {
                LOGGER.warn("Could not save {}", file, e);
            }
        }
        if (sinceFile != null) {
            try { SafeFiles.write(sinceFile, GSON.toJson(since.data())); }
            catch (Exception e) { LOGGER.warn("Could not save {}", sinceFile, e); }
        }
    }

    public void saveOnExit() {
        tracker.flush(System.currentTimeMillis());
        save();
    }

    public void tick() {
        if (!isEnabled()) return;
        long now = System.currentTimeMillis();
        prices.tick();
        if (auctionPrices.get()) LowestBinPrices.SHARED.tick();
        tracker.tick(now, TrackerUi.ms(idle));
        if (now - lastSave > SAVE_EVERY_MS && tracker.takeDirty()) {
            lastSave = now;
            save();
        }
    }

    // ---- inputs from DianaClient ----------------------------------------------------------

    public void onChat(String plain) {
        DianaChat.Event e = DianaChat.parse(plain);
        if (e == null) return;
        // Burrow lines only happen while digging in the Hub. Remembered even with the tracker off,
        // so other features (Mining Profit) can tell you're doing Diana.
        if (e.kind() != DianaChat.Kind.DROP) { lastDigMs = System.currentTimeMillis(); leftMs = 0; }
        if (!isEnabled()) return;
        if (debug.get()) LOGGER.info("[diana chat] '{}' -> {}", plain, e);
        long now = System.currentTimeMillis();
        if (e.kind() == DianaChat.Kind.MOB) since.onMob(e.item());
        if (e.kind() == DianaChat.Kind.DROP && tracker.dianaRecentlyNow(now)) since.onDrop(e.item());
        tracker.onChat(e, now);
    }

    public void onSackItem(String name, long amount) {
        if (isEnabled()) tracker.onSackItem(name, amount, System.currentTimeMillis());
    }

    public void onHelmet(String crownUuid, long coins) {
        if (!isEnabled()) return;
        if (debug.get() && crownUuid != null && coins != tracker.currentCrownCoins())
            LOGGER.info("[diana crown] {} collected_coins={}", crownUuid, coins);
        tracker.onHelmet(crownUuid, coins, System.currentTimeMillis());
    }

    // ---- numbers for the HUD --------------------------------------------------------------

    public record ItemLine(String name, long count, double value, boolean priced, boolean npc) {}

    /** One Crown of Avarice within a session/term: what it gained, how long it was worn, where its coins came from. */
    public record CrownLine(String uuid, String label, long total, long gained, long wornMs, boolean equipped,
                            Map<String, Long> sources, Map<String, Long> sourceCounts) {
        public double perHour() { return DianaStats.perHour(gained, wornMs); }
    }

    public record Summary(String label, boolean started, long activeMs, long burrows,
                          long crownCoins, long burrowCoins, double itemValue, double profit,
                          List<ItemLine> items, int crownsUsed, List<CrownLine> crowns, long mobsDug) {
        public double perHour(double v) { return DianaStats.perHour(v, activeMs); }
    }

    /** The HUD asks every frame; pricing once a second is enough. A reset gives a new stats object. */
    private static final class Cache {
        DianaStats stats;
        Summary summary;
        long at;
    }

    private final Cache sessionCache = new Cache(), dailyCache = new Cache(), termCache = new Cache(), totalCache = new Cache();

    public Summary sessionSummary() { return cached(sessionCache, "Session", tracker.session()); }

    public Summary termSummary() {
        long now = System.currentTimeMillis();
        return cached(termCache, "Year " + SkyBlockTime.electionYear(now) + " Term", tracker.term(now));
    }

    /** The numbers for a panel view: Session, Daily, Total or Event (the current mayor term). */
    public Summary summaryFor(String view) {
        long now = System.currentTimeMillis();
        return switch (view) {
            case Views.DAILY -> cached(dailyCache, view, tracker.daily(now));
            case Views.EVENT -> termSummary();
            case Views.TOTAL -> {
                // adding up every term makes a new pile, so only do it once a second
                if (totalCache.stats == null || now - totalCache.at >= 1000) yield cached(totalCache, view, tracker.total());
                yield totalCache.summary;
            }
            default -> sessionSummary();
        };
    }

    private Summary cached(Cache c, String label, DianaStats s) {
        long now = System.currentTimeMillis();
        if (c.stats != s || now - c.at >= 1000) {
            c.stats = s;
            c.summary = summarize(label, s, tracker.pendingMs(now));
            c.at = now;
        }
        return c.summary;
    }

    private Summary summarize(String label, DianaStats s, long pendingMs) {
        boolean offer = "Sell Offer".equals(priceMode.get());
        double taxF = tax.get() / 100.0, itemValue = 0;
        List<ItemLine> lines = new ArrayList<>();
        for (var e : s.items.entrySet()) {
            DianaPrices.Price p = prices.price(e.getKey(), this::usesNpcPrice, offer, taxF, auctionPrices.get());
            double v = p.known() ? p.each() * e.getValue() : 0;
            itemValue += v;
            lines.add(new ItemLine(e.getKey(), e.getValue(), v, p.known(), p.source() == DianaPrices.Source.NPC));
        }
        // a rare drop with no price goes first: sorted by its value of 0 it would be cut off by Max Item Lines
        lines.sort(Comparator.comparing((ItemLine l) -> l.priced() || !prices.isRareDrop(l.name()))
                .thenComparing(Comparator.comparingDouble(ItemLine::value).reversed()).thenComparing(ItemLine::name));
        double profit = itemValue + s.burrowCoins + (crownAsProfit.get() ? s.crownCoins : 0);
        List<CrownLine> crowns = new ArrayList<>();
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(s.crownGains.keySet());
        ids.addAll(s.crownTotals.keySet());
        String worn = tracker.currentCrown();
        for (String id : ids) {
            crowns.add(new CrownLine(id, crownLabel(id), s.crownTotals.getOrDefault(id, -1L),
                    s.crownGains.getOrDefault(id, 0L), s.crownMs.getOrDefault(id, 0L), id.equals(worn),
                    s.crownSources.getOrDefault(id, Map.of()), s.crownSourceCounts.getOrDefault(id, Map.of())));
        }
        return new Summary(label, s.started(), s.activeMs + (s.started() ? pendingMs : 0), s.burrows, s.crownCoins, s.burrowCoins,
                itemValue, profit, lines, s.crownGains.size(), crowns, s.mobTotal());
    }

    /** True if this drop (normalised name) should be valued at its NPC sell price. */
    private boolean usesNpcPrice(String key) {
        Setting.Bool own = npcToggles.get(key);
        return own != null && own.get(); // anything else: put "npc" next to it in skyhub_diana_prices.json
    }

    /** Short, stable name for a crown: the last 4 characters of its item UUID. */
    public static String crownLabel(String uuid) {
        String hex = uuid.replace("-", "");
        return "Crown " + hex.substring(Math.max(0, hex.length() - 4)).toUpperCase(Locale.ROOT);
    }

    public boolean paused() { return tracker.isPaused(System.currentTimeMillis()); }
    public String currentCrown() { return tracker.currentCrown(); }
    public long currentCrownCoins() { return tracker.currentCrownCoins(); }
    public boolean pricesLoaded() { return prices.loaded(); }
    public String priceStatus() { return prices.status(); }

    // ---- buttons --------------------------------------------------------------------------

    public void resetSession() { tracker.resetSession(); }

    public void resetSince() { since.resetAll(); save(); }

    public DianaSince since() { return since; }

    /** Display colour (ARGB) for an item's SkyBlock rarity. */
    public int rarityColor(String item) {
        return switch (prices.tier(item)) {
            case "UNCOMMON" -> 0xFF55FF55;
            case "RARE" -> 0xFF5555FF;
            case "EPIC" -> 0xFFAA00AA;
            case "LEGENDARY" -> 0xFFFFAA00;
            case "MYTHIC" -> 0xFFFF55FF;
            case "DIVINE" -> 0xFF55FFFF;
            case "SPECIAL", "VERY_SPECIAL" -> 0xFFFF5555;
            default -> 0xFFFFFFFF;
        };
    }

    public void resetTerm() {
        tracker.resetTerm(System.currentTimeMillis());
        save();
    }

    public void refreshPrices() { prices.refreshNow(); }

    public void printHistory() {
        Map<Integer, DianaStats> terms = new TreeMap<>(tracker.terms());
        if (terms.values().stream().noneMatch(DianaStats::started)) { Chat.say("No Diana terms recorded yet."); return; }
        for (var e : terms.entrySet()) {
            DianaStats s = e.getValue();
            if (!s.started()) continue;
            Summary sum = summarize("Year " + e.getKey(), s, 0);
            Chat.say(String.format(Locale.ROOT, "§eYear %d§r: %s active, %,d burrows, crown %s (%s/h), profit %s (%s/h)",
                    e.getKey(), duration(sum.activeMs()), sum.burrows(),
                    coins(sum.crownCoins()), coins(sum.perHour(sum.crownCoins())),
                    coins(sum.profit()), coins(sum.perHour(sum.profit()))));
        }
    }

    public static String coins(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.ROOT, "%.1fK", v / 1e3);
        return String.valueOf(Math.round(v));
    }

    public static String duration(long ms) {
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) : String.format(Locale.ROOT, "%d:%02d", m, sec);
    }
}
