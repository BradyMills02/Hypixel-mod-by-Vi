package vi.modid.diana;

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
import vi.modid.skyblock.LowestBinPrices;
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

    // five HUD panels, each with its own switch; all but stats have a Session / Daily / Total / Event view
    public final Setting.Bool showLoot = add(new Setting.Bool("show_loot", "Show Diana Loot Panel", true));
    public final Setting.Choice lootView = add(TrackerUi.eventView("loot_view"));
    public final Setting.Bool showMobs = add(new Setting.Bool("show_mobs", "Show Diana Mobs Panel", true));
    public final Setting.Choice mobsView = add(TrackerUi.eventView("mobs_view"));
    public final Setting.Bool showTreasures = add(new Setting.Bool("show_treasures", "Show Diana Treasures Panel", true));
    public final Setting.Choice treasuresView = add(TrackerUi.eventView("treasures_view"));
    public final Setting.Bool showCrown = add(new Setting.Bool("show_crown_panel", "Show Crown of Avarice Panel", true));
    public final Setting.Choice crownView = add(TrackerUi.eventView("crown_view"));
    public final ResetArm resetArm = new ResetArm();
    public final Setting.Bool showStats = add(new Setting.Bool("show_stats", "Show Diana Stats Panel", true));
    public final Setting.Bool darkBox = add(new Setting.Bool("dark_box", "Dark Box Behind Diana Panels", true));
    public static final String BY_VALUE = "Highest Value", BY_COUNT = "Most First", BY_RARITY = "Rarest First";
    public final Setting.Choice lootSort = add(new Setting.Choice("loot_sort", "Loot Order", List.of(BY_VALUE, BY_COUNT), BY_VALUE));
    public final Setting.Choice mobSort = add(new Setting.Choice("mob_sort", "Mobs Order", List.of(BY_RARITY, BY_COUNT), BY_RARITY));
    public final Setting.Choice treasureSort = add(new Setting.Choice("treasure_sort", "Treasures Order", List.of(BY_VALUE, BY_COUNT), BY_VALUE));
    public final Setting.Bool splitCoins = add(new Setting.Bool("split_coins", "Treasures: One Line per Coin Size", true));
    public final Setting.Bool crownAsProfit = add(new Setting.Bool("crown_profit", "Count Crown Coins as Profit", true));
    public final Setting.Slider idle = add(TrackerUi.idleSlider());
    public final Setting.Choice priceMode = add(new Setting.Choice("price_mode", "Price Mode",
            List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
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
    public final Setting.Slider mobsX = inLayout(new Setting.Slider("mobs_x", "Mobs Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider mobsY = inLayout(new Setting.Slider("mobs_y", "Mobs Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider mobsScale = inLayout(new Setting.Slider("mobs_scale", "Mobs Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Slider treasuresX = inLayout(new Setting.Slider("treasures_x", "Treasures Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider treasuresY = inLayout(new Setting.Slider("treasures_y", "Treasures Panel Y (%)", 100, 0, 100, 1));
    public final Setting.Slider treasuresScale = inLayout(new Setting.Slider("treasures_scale", "Treasures Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Slider statsX = inLayout(new Setting.Slider("stats_x", "Stats Panel X (%)", 40, 0, 100, 1));
    public final Setting.Slider statsY = inLayout(new Setting.Slider("stats_y", "Stats Panel Y (%)", 0, 0, 100, 1));
    public final Setting.Slider statsScale = inLayout(new Setting.Slider("stats_scale", "Stats Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Slider crownX = inLayout(new Setting.Slider("crown_x", "Crown Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider crownY = inLayout(new Setting.Slider("crown_y", "Crown Panel Y (%)", 0, 0, 100, 1));
    public final Setting.Slider crownScale = inLayout(new Setting.Slider("crown_scale", "Crown Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Action refresh = add(new Setting.Action("refresh_prices", "Prices (Bazaar + Auction + manual file)", "Refresh Now", this::refreshPrices));
    public final Setting.Action crownSources = add(new Setting.Action("crown_sources", "Crown Coin Sources", "Open",
            () -> vi.modid.client.gui.CrownSourcesScreen.open(this)));
    public final Setting.Action history = add(new Setting.Action("history", "Past Diana Events", "Open",
            () -> vi.modid.client.gui.DianaEventsScreen.open(this, false)));
    public final Setting.Action sboImport = add(new Setting.Action("sbo_import", "Past Events and Totals from SBO", "Import",
            () -> vi.modid.client.gui.DianaEventsScreen.open(this, true)));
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
                "Loot, mobs, treasures, Crown of Avarice coins and profit per hour - Session, Daily, Total and per mayor term.",
                Category.EVENTS, "Diana");
    }

    // ---- lifecycle ----------------------------------------------------------------------

    public void init(Path configDir) {
        prices.init(configDir);
        Profiles.store(this::saveOnExit, this::load);
    }

    private void load() {
        file = Profiles.file("skyhub_diana.json");
        Map<Integer, DianaStats> terms = new LinkedHashMap<>();
        Map<Integer, DianaStats> loaded = SafeFiles.readJson(file, GSON, new TypeToken<Map<Integer, DianaStats>>() {}.getType(), LOGGER);
        if (loaded != null) terms.putAll(loaded);
        terms.values().removeIf(java.util.Objects::isNull);
        tracker = new DianaTracker(terms);
        periodsFile = Profiles.file("skyhub_diana_periods.json");
        tracker.load(SafeFiles.readJson(periodsFile, GSON, new TypeToken<Periods<DianaStats>>() {}.getType(), LOGGER));

        sinceFile = Profiles.file("skyhub_diana_since.json");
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
        if (e == null) {
            if (isEnabled()) otherLine(plain);
            return;
        }
        // Burrow lines only happen while digging in the Hub. Remembered even with the tracker off,
        // so other features (Mining Profit) can tell you're doing Diana.
        if (e.kind() != DianaChat.Kind.DROP || e.dugOut()) { lastDigMs = System.currentTimeMillis(); leftMs = 0; }
        if (!isEnabled()) return;
        if (debug.get()) LOGGER.info("[diana chat] '{}' -> {}", plain, e);
        if (debug.get() && e.kind() == DianaChat.Kind.DROP && !DianaDrops.counts(e))
            LOGGER.info("[diana chat] not counted, not a known Diana drop: '{}'", e.item());
        long now = System.currentTimeMillis();
        if (e.kind() == DianaChat.Kind.MOB) since.onMob(e.item());
        // a drop from someone else's mob does not end your own "since" streak
        if (e.kind() == DianaChat.Kind.DROP && DianaDrops.counts(e) && !tracker.shared(e, now)
                && (e.dugOut() || tracker.dianaRecentlyNow(now)))
            since.onDrop(e.item());
        tracker.onChat(e, now);
    }

    /** Lines that are not a dig, mob or drop themselves but change what a drop means. */
    private void otherLine(String plain) {
        long now = System.currentTimeMillis();
        if (DianaChat.isLootShare(plain)) {
            if (debug.get()) LOGGER.info("[diana chat] loot share: '{}'", plain);
            tracker.onLootShare(now);
            return;
        }
        DianaChat.Helmet helmet = DianaChat.helmet(plain);
        if (helmet == null) {
            if (debug.get() && (plain.contains("JACKPOT!") || plain.contains("WOMP WOMP!")))
                LOGGER.info("[diana helmet] line not understood: '{}'", plain);
            return;
        }
        DianaTracker.MobDrop drop = tracker.onArchfiend(helmet, now);
        if (debug.get()) LOGGER.info("[diana helmet] '{}' -> {}", plain, drop == null ? "no Diana drop to change" : drop);
        // a deleted drop never happened, so its "since" streak goes on
        if (drop != null && !helmet.doubled() && !drop.shared()) since.onDropDeleted(drop.item());
    }

    public void onSackItem(String name, long amount) {
        if (!isEnabled()) return;
        long now = System.currentTimeMillis();
        if (debug.get() && amount > 0 && tracker.dianaRecentlyNow(now) && !DianaDrops.isDianaItem(name))
            LOGGER.info("[diana sack] not counted, not a known Diana drop: {} x{}", name, amount);
        tracker.onSackItem(name, amount, now);
    }

    public void onHelmet(String crownUuid, long coins) {
        if (!isEnabled()) return;
        if (debug.get() && crownUuid != null && coins != tracker.currentCrownCoins())
            LOGGER.info("[diana crown] {} collected_coins={}", crownUuid, coins);
        tracker.onHelmet(crownUuid, coins, System.currentTimeMillis());
    }

    // ---- numbers for the HUD --------------------------------------------------------------

    /** chance: how often the mob that drops it dropped it (0.05 = 5%), or -1 if it isn't one mob's drop. */
    public record ItemLine(String name, long count, double value, boolean priced, boolean npc, double chance) {}

    public record MobLine(String name, long count, double share) {}

    /** One kind of treasure: an item, or coins (coin size 0 = every size together, -1 = an item). */
    public record TreasureLine(String name, long coinSize, long count, double share, double value, boolean priced) {
        public boolean isCoins() { return coinSize >= 0; }
    }

    public record Treasures(List<TreasureLine> lines, long total, long coins, double value, long activeMs) {}

    /** One Crown of Avarice within a session/term: what it gained, how long it was worn, where its coins came from. */
    public record CrownLine(String uuid, String label, long total, long gained, long wornMs, boolean equipped,
                            Map<String, Long> sources, Map<String, Long> sourceCounts) {
        public double perHour() { return DianaStats.perHour(gained, wornMs); }
    }

    public record Summary(String label, boolean started, long activeMs, long burrows,
                          long crownCoins, long burrowCoins, long bonusCoins, double itemValue, double profit,
                          List<ItemLine> items, int crownsUsed, List<CrownLine> crowns, long mobsDug,
                          List<MobLine> mobs, Treasures treasures) {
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

    /** The numbers for a view: Event (the current mayor term), Total, Session, or Daily for the Profit Summary. */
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
        double taxF = vi.modid.core.Features.MOD_SETTINGS.taxFraction(), itemValue = 0;
        List<ItemLine> lines = new ArrayList<>();
        // "Chimera 1" and "Enchanted Book (Chimera 1)" are the same drop, so they share a line
        Map<String, Long> items = new LinkedHashMap<>();
        s.items.forEach((k, v) -> items.merge(prices.lookupName(k), v, Long::sum));
        for (var e : items.entrySet()) {
            DianaPrices.Price p = prices.price(e.getKey(), this::usesNpcPrice, offer, taxF, auctionPrices.get());
            double v = p.known() ? p.each() * e.getValue() : 0;
            itemValue += v;
            lines.add(new ItemLine(e.getKey(), e.getValue(), v, p.known(), p.source() == DianaPrices.Source.NPC,
                    dropChance(e.getKey(), e.getValue(), s)));
        }
        // a rare drop with no price goes first: sorted by its value of 0 it would be cut off by Max Item Lines
        lines.sort(Comparator.comparing((ItemLine l) -> l.priced() || !prices.isRareDrop(l.name()))
                .thenComparing(BY_COUNT.equals(lootSort.get()) ? Comparator.comparingLong(ItemLine::count).reversed()
                        : Comparator.comparingDouble(ItemLine::value).reversed()).thenComparing(ItemLine::name));
        double profit = itemValue + s.burrowCoins + s.bonusCoins + (crownAsProfit.get() ? s.crownCoins : 0);
        List<CrownLine> crowns = new ArrayList<>();
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(s.crownGains.keySet());
        ids.addAll(s.crownTotals.keySet());
        String worn = tracker.currentCrown();
        for (String id : ids) {
            crowns.add(new CrownLine(id, crownLabel(id), s.crownTotals.getOrDefault(id, -1L),
                    s.crownGains.getOrDefault(id, 0L), s.crownMs.getOrDefault(id, 0L), id.equals(worn),
                    s.crownSources.getOrDefault(id, Map.of()), s.crownSourceCounts.getOrDefault(id, Map.of())));
        }
        return new Summary(label, s.started(), s.activeMs + (s.started() ? pendingMs : 0), s.burrows, s.crownCoins, s.burrowCoins, s.bonusCoins,
                itemValue, profit, lines, s.crownGains.size(), crowns, s.mobTotal(), mobLines(s),
                treasures(s, s.treasureMs + (s.treasureTotal() > 0 ? pendingMs : 0), offer, taxF));
    }

    /** Drops per mob dug out, for items that only one mob drops ("Chimera" from Minos Inquisitors). */
    private static double dropChance(String item, long count, DianaStats s) {
        String n = item.toLowerCase(Locale.ROOT);
        for (DianaSince.Counter c : DianaSince.COUNTERS) {
            if (c.resetDrop() == null || !n.contains(c.resetDrop())) continue;
            long mobs = s.mobs.getOrDefault(c.counts(), 0L);
            // a drop from someone else's mob says nothing about yours
            long own = count - s.lootShared.entrySet().stream().filter(e -> e.getKey().toLowerCase(Locale.ROOT).contains(c.resetDrop()))
                    .mapToLong(Map.Entry::getValue).sum();
            return mobs > 0 ? (double) Math.max(0, own) / mobs : -1;
        }
        return -1;
    }

    /** Diana mobs, rarest first. */
    public static final List<String> MOB_ORDER = List.of("King Minos", "Manticore", "Minos Inquisitor", "Sphinx", "Minos Champion",
            "Minotaur", "Gaia Construct", "Harpy", "Cretan Bull", "Stranded Nymph", "Siamese Lynx", "Minos Hunter");

    private List<MobLine> mobLines(DianaStats s) {
        double total = Math.max(1, s.mobTotal());
        List<MobLine> out = new ArrayList<>();
        for (String mob : MOB_ORDER) {
            long n = s.mobs.getOrDefault(mob, 0L);
            if (n > 0) out.add(new MobLine(mob, n, n / total));
        }
        if (BY_COUNT.equals(mobSort.get())) out.sort(Comparator.comparingLong(MobLine::count).reversed());
        return out;
    }

    private Treasures treasures(DianaStats s, long ms, boolean offer, double taxF) {
        long total = s.treasureTotal();
        double all = Math.max(1, total), value = 0;
        List<TreasureLine> out = new ArrayList<>();
        for (var e : s.treasures.entrySet()) {
            DianaPrices.Price p = prices.price(e.getKey(), this::usesNpcPrice, offer, taxF, auctionPrices.get());
            double v = p.known() ? p.each() * e.getValue() : 0;
            value += v;
            out.add(new TreasureLine(e.getKey(), -1, e.getValue(), e.getValue() / all, v, p.known()));
        }
        long coins = s.treasureCoins();
        value += coins;
        if (splitCoins.get()) {
            for (var e : s.coinFinds.entrySet()) {
                long size = Long.parseLong(e.getKey()), n = e.getValue();
                out.add(new TreasureLine(coins(size) + " Coins", size, n, n / all, (double) size * n, true));
            }
        } else if (coins > 0) {
            long n = s.coinFinds.values().stream().mapToLong(Long::longValue).sum();
            out.add(new TreasureLine("Coins", 0, n, n / all, coins, true));
        }
        out.sort(BY_COUNT.equals(treasureSort.get()) ? Comparator.comparingLong(TreasureLine::count).reversed()
                : Comparator.comparingDouble(TreasureLine::value).reversed());
        return new Treasures(out, total, coins, value, ms);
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

    // ---- past events and the SBO import ----------------------------------------------------

    /** One mayor term for the Past Diana Events screen. */
    public record PastEvent(int year, boolean current, long startMs, long endMs, String source, Summary summary) {}

    private List<PastEvent> pastEvents = List.of();
    private long pastEventsAt;

    /** Every term with Diana in it, newest first. Worked out once a second, as it prices every drop again. */
    public List<PastEvent> pastEvents() {
        long now = System.currentTimeMillis();
        if (now - pastEventsAt < 1000) return pastEvents;
        pastEventsAt = now;
        if (!isEnabled()) { // the tracker loads the prices itself while it's on
            prices.tick();
            if (auctionPrices.get()) LowestBinPrices.SHARED.tick();
        }
        int current = SkyBlockTime.electionYear(now);
        List<PastEvent> out = new ArrayList<>();
        synchronized (tracker) {
            for (var e : new TreeMap<>(tracker.terms()).descendingMap().entrySet()) {
                DianaStats s = e.getValue();
                int year = e.getKey();
                if (!s.started()) continue;
                out.add(new PastEvent(year, year == current, SkyBlockTime.termEndMs(year - 1), SkyBlockTime.termEndMs(year),
                        !s.sbo ? "Mod by Vi" : s.sboOnly && year != current ? "SBO" : "Mod by Vi + SBO",
                        summarize("Year " + year, s, year == current ? tracker.pendingMs(now) : 0)));
            }
        }
        return pastEvents = out;
    }

    /**
     * Merges the Diana events SBO saved for this account into ours (see SboImport).
     * @return one line that says what happened, for the screen
     */
    public String importSbo(String accountUuid) {
        if (file == null) return "The Diana Tracker isn't ready yet.";
        Path dir = SboImport.folder(file.getParent(), accountUuid);
        if (dir == null) return "No SBO Diana data found for this account.";
        SboImport.Found found;
        try {
            found = SboImport.read(dir, System.currentTimeMillis());
        } catch (Exception e) {
            LOGGER.warn("Could not read SBO's Diana files in {}", dir, e);
            return "SBO's files couldn't be read, so nothing was changed.";
        }
        if (found.events().isEmpty()) return "SBO has no Diana events saved for this account.";
        save();
        try {
            // the numbers from before the first import, in case you want them back
            Path before = Profiles.file("skyhub_diana.before-sbo.json");
            if (Files.exists(file) && !Files.exists(before)) Files.copy(file, before);
        } catch (java.io.IOException e) {
            LOGGER.warn("Could not back up {}", file, e);
            return "Your own numbers couldn't be backed up, so nothing was changed.";
        }
        synchronized (tracker) {
            // SBO's streaks are only the better ones if it saw at least as much of your latest event
            int latest = found.events().lastKey();
            int ourLatest = tracker.terms().entrySet().stream().filter(e -> e.getValue().burrows > 0)
                    .mapToInt(Map.Entry::getKey).max().orElse(0);
            DianaStats ours = tracker.terms().get(latest);
            if (latest >= ourLatest && (ours == null || found.events().get(latest).burrows >= ours.burrows)) since.take(found.since());
            tracker.importSbo(found.events(), prices::lookupName);
        }
        save();
        pastEventsAt = 0;
        termCache.stats = totalCache.stats = null;
        int n = found.events().size();
        return "Imported " + n + (n == 1 ? " event" : " events") + " from SBO. Nothing is counted twice.";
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
