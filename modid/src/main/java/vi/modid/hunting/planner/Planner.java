package vi.modid.hunting.planner;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import vi.modid.hunting.FusionSolver;
import vi.modid.hunting.ShardData;
import vi.modid.hunting.ShardOwnership;
import vi.modid.hunting.ShardRarity;
import vi.modid.lodestone.attributes.AttributeShardProgress;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.ItemPricer;

/** The single door between the screen and the data. */
public final class Planner {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final long CHECK_MS = 500;

    private static Map<String, ShardEffect> bundled;
    private static final Map<Options, List<Row>> CACHE = new LinkedHashMap<>();
    private static FusionSolver instantFusion, orderFusion;
    private static long version, lastCheck, solvedFor = -1;
    private static int signature;

    private Planner() {}

    /** Ranked rows for these choices. Cheap enough to call when a choice changes, not every frame. */
    public static List<Row> rows(Options options) {
        check();
        List<Row> rows = CACHE.get(options);
        if (rows == null) {
            if (CACHE.size() > 40) CACHE.clear(); // every search keystroke is a new entry
            rows = List.copyOf(Ranking.rank(items(), options, PlayerStats.current(), Planner::cost));
            CACHE.put(options, rows);
        }
        return rows;
    }

    /** The smaller filters inside a tab, for {@link Options#sub()}. Empty when there are none. */
    public static List<String> subFilters(Goal goal) {
        return SubFilters.names(goal);
    }

    /** E.g. "210 of 326 attributes read from your Attribute Menu". */
    public static String coverage() {
        int read = AttributeShardProgress.all().size();
        return read + " of " + items().size() + " attributes read from your Attribute Menu";
    }

    /** E.g. "Using your 939 Strength and 1010 Crit Damage", or a note that defaults are used. */
    public static String statsNote() {
        return PlayerStats.note();
    }

    /** Goes up whenever progress or prices change, so the screen knows to ask again. */
    public static long version() {
        check();
        return version;
    }

    /** The cheapest way to get this many of a shard (fusions and what to buy), or null without prices. */
    public static FusionSolver.Node plan(String shardId, int amount, boolean instant) {
        ShardData data = ShardData.get();
        ShardData.Shard shard = data.byId(shardId);
        if (shard == null || amount <= 0 || !ItemPricer.bazaar().isLoaded()) return null;
        FusionSolver solver = solver(data, instant);
        FusionSolver.Node fused = solver.planByFusing(shard, amount);
        if (fused != null) return fused;
        return solver.obtainable(shard) ? solver.plan(shard, amount) : null;
    }

    /** Keeps prices fresh, and drops the cached rows when anything they were built from has changed. */
    private static void check() {
        ItemPricer.tickShared();
        long now = System.currentTimeMillis();
        if (now - lastCheck < CHECK_MS) return;
        lastCheck = now;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) PlayerStats.read(mc);

        int h = Objects.hash(ItemPricer.bazaar().lastOk(), ShardData.version(), PlayerStats.current());
        for (var e : AttributeShardProgress.all().entrySet()) {
            AttributeShardProgress.Entry p = e.getValue();
            h = 31 * h + Objects.hash(e.getKey(), p.level, p.remainingToMax, p.effect);
        }
        for (ShardData.Shard s : ShardData.get().shards()) {
            if (!ShardOwnership.known(s.id)) continue;
            ShardOwnership.Entry o = ShardOwnership.get(s.id);
            h = 31 * h + Objects.hash(s.id, o.syphoned, o.inBox);
        }
        if (h == signature && version > 0) return;
        signature = h;
        version++;
        CACHE.clear();
    }

    private static Map<String, ShardEffect> bundled() {
        if (bundled != null) return bundled;
        bundled = new LinkedHashMap<>();
        try (Reader r = new InputStreamReader(Objects.requireNonNull(
                Planner.class.getResourceAsStream("/assets/modbyvi/hunting/shard_effects.json")),
                StandardCharsets.UTF_8)) {
            List<ShardEffect> list = new Gson().fromJson(r, new TypeToken<List<ShardEffect>>() {}.getType());
            for (ShardEffect e : list) bundled.put(e.id(), e);
        } catch (Exception e) {
            LOGGER.warn("Could not load shard effects", e);
        }
        return bundled;
    }

    /** Every attribute we have heard of (bundled data, shard data, your menu) with your progress. */
    private static List<Ranking.Item> items() {
        ShardData data = ShardData.get();
        Map<String, AttributeShardProgress.Entry> read = AttributeShardProgress.all();
        Map<String, ShardEffect> known = bundled();
        Set<String> ids = new LinkedHashSet<>();
        for (ShardData.Shard s : data.shards()) ids.add(s.id);
        ids.addAll(known.keySet());
        ids.addAll(read.keySet());

        List<Ranking.Item> out = new ArrayList<>(ids.size());
        for (String id : ids) out.add(item(id, data.byId(id), read.get(id), known.get(id)));
        return out;
    }

    private static Ranking.Item item(String id, ShardData.Shard shard, AttributeShardProgress.Entry p,
                                     ShardEffect info) {
        String live = p == null || p.effect == null ? "" : p.effect;
        boolean isNew = info == null;
        if (isNew) {
            String shardName = shard != null ? shard.name
                    : p != null && p.sourceShardName != null ? p.sourceShardName.replaceFirst(" Shard$", "") : id;
            String name = p != null && p.displayName != null ? p.displayName
                    : shard != null && !shard.ability.isEmpty() ? shard.ability : shardName;
            String rarity = shard != null ? shard.rarity.name() : p != null && p.rarity != null ? p.rarity : "COMMON";
            String bazaar = shard != null ? shard.bazaarId
                    : "SHARD_" + shardName.toUpperCase(Locale.ROOT).replace(' ', '_');
            info = EffectRules.classify(id, name, shardName, bazaar, rarity, live,
                    p != null && p.category != null ? p.category : "", p != null ? p.level : 1);
        }
        ShardRarity rarity = shard != null ? shard.rarity : ShardRarity.parse(info.rarity());
        ShardOwnership.Entry owned = ShardOwnership.known(id) ? ShardOwnership.get(id) : null;
        ProgressView view = ProgressView.of(rarity, p == null ? null : p.level, p == null ? 0 : p.remainingToMax,
                owned == null ? 0 : owned.syphoned);
        double ratio = live.isEmpty() || isNew ? 1 : EffectRules.liveRatio(info.text(), live, p.level);
        return new Ranking.Item(info, shard != null ? shard.name : info.shard(), rarity.name(), view.level(),
                view.needNext(), view.needMax(), owned == null ? 0 : owned.inBox, ratio,
                live.isEmpty() ? info.text() : live, isNew, shard != null && shard.fusionOnly());
    }

    /** Cheapest of buying on the Bazaar and fusing from Bazaar shards. */
    private static Ranking.Cost cost(Ranking.Item item, int amount, boolean instant) {
        BazaarPrices bazaar = ItemPricer.bazaar();
        if (!bazaar.isLoaded()) return Ranking.Cost.UNKNOWN;
        ShardData data = ShardData.get();
        ShardData.Shard shard = data.byId(item.info().id());
        String product = shard != null ? shard.bazaarId : item.info().bazaarId();
        double unit = instant ? bazaar.instantBuy(product) : bazaar.buyOrder(product);
        double direct = unit > 0 ? unit * amount : Double.POSITIVE_INFINITY;
        double fused = Double.POSITIVE_INFINITY;
        if (shard != null) {
            FusionSolver solver = solver(data, instant);
            // working out a fusion tree is slow, so remember each answer until prices change
            String key = shard.bazaarId + ' ' + amount + ' ' + instant;
            Double known = fusedCosts.get(key);
            if (known == null) {
                known = solver.source(shard) == FusionSolver.Source.FUSE
                        ? solver.plan(shard, amount).totalCost() : Double.POSITIVE_INFINITY;
                fusedCosts.put(key, known);
            }
            fused = known;
        }
        double best = Math.min(direct, fused);
        return Double.isFinite(best) ? new Ranking.Cost(best, fused < direct) : Ranking.Cost.UNKNOWN;
    }

    private static final java.util.Map<String, Double> fusedCosts = new java.util.HashMap<>();

    private static FusionSolver solver(ShardData data, boolean instant) {
        BazaarPrices b = ItemPricer.bazaar();
        long key = Objects.hash(b.lastOk(), ShardData.version());
        if (key != solvedFor) {
            solvedFor = key;
            instantFusion = orderFusion = null;
            fusedCosts.clear();
        }
        if (instant) {
            if (instantFusion == null) {
                instantFusion = new FusionSolver(data, FusionSolver.Mode.COINS, s -> b.instantBuy(s.bazaarId));
            }
            return instantFusion;
        }
        if (orderFusion == null) {
            orderFusion = new FusionSolver(data, FusionSolver.Mode.COINS, s -> b.buyOrder(s.bazaarId));
        }
        return orderFusion;
    }
}
