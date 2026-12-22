package vi.modid.hunting.planner;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import vi.modid.hunting.ShardRarity;

/**
 * The ranking maths. No Minecraft imports, so it can be tested on its own.
 *
 * Every upgrade gets a "score": roughly how many percent better it makes you at the thing the tab is about.
 *  - Damage follows the wiki formula (5 + weapon) x (1 + Str/100) x (1 + CD/100) x (1 + additive/100):
 *    +S Strength is S / (100 + your Strength), +C Crit Damage is C / (100 + your Crit Damage). Attribute damage
 *    bonuses ("+p% damage") are additive, so they are p / (100 + additive), taking {@link #ADDITIVE} as the bonus
 *    you already have. +1 Attack Speed counts as 0.5%.
 *  - Other tabs: a flat +N is N / (a typical amount of that stat, see {@link EffectRules}); percentages count as is.
 *  - Anything that only works some of the time (one mob type, one island, night...) is scaled by its factor.
 * Value at level N is assumed to be N times level I.
 */
final class Ranking {
    private Ranking() {}

    /** Assumed additive damage bonus from enchantments, pets and so on (percent). */
    static final double ADDITIVE = 200;

    record Stats(double strength, double critDamage) {
        static final Stats DEFAULT = new Stats(500, 500);
    }

    /** One attribute with the player's progress. {@code box} is unsyphoned shards already owned. */
    record Item(ShardEffect info, String shardName, String rarity, int level, int needNext, int needMax, int box,
                double ratio, String text, boolean isNew, boolean fusionOnly) {}

    /** Coins for a number of shards (NaN if there is no price) and whether fusing them is cheaper than buying. */
    record Cost(double coins, boolean fusion) {
        static final Cost UNKNOWN = new Cost(Double.NaN, false);
        static final Cost NOTHING = new Cost(0, false);
    }

    interface Prices {
        Cost cost(Item item, int amount, boolean instant);
    }

    /** Percent gained per level from one effect. */
    static double percent(ShardEffect.Effect e, Stats stats) {
        double v = e.value();
        boolean percent = "%".equals(e.unit());
        double p = switch (e.stat()) {
            case "Strength" -> (percent ? v * stats.strength() : v * 100) / (100 + stats.strength());
            case "Crit Damage" -> (percent ? v * stats.critDamage() : v * 100) / (100 + stats.critDamage());
            case "Damage" -> v * 100 / (100 + ADDITIVE);
            case "Attack Speed" -> v * 0.5;
            default -> {
                if (percent) yield v;
                EffectRules.Stat s = EffectRules.STATS.get(e.stat());
                // no known stat: a plain count such as "+1 slot", worth about a percent each
                yield s == null ? v : v / s.base() * 100;
            }
        };
        return p * e.factor();
    }

    /** Percent gained per level of one attribute in one tab (null = its best tab). */
    static double perLevel(Item item, Goal goal, Stats stats, Map<String, Item> all, int depth) {
        if (goal == null) {
            double best = 0;
            for (Goal g : item.info().goals()) best = Math.max(best, perLevel(item, g, stats, all, depth));
            return best;
        }
        ShardEffect.Echo echo = item.info().echo();
        if (echo != null) {
            if (depth > 1) return 0;
            double family = 0;
            for (String id : echo.members()) {
                Item m = all.get(id);
                if (m != null) family += m.level() * perLevel(m, goal, stats, all, depth + 1);
            }
            return echo.value() / 100 * family;
        }
        double sum = 0;
        for (ShardEffect.Effect e : item.info().effects()) {
            if (e.goals().contains(goal)) sum += percent(e, stats);
        }
        return sum * item.ratio();
    }

    private record Scored(Item item, int need, int shards, Cost insta, Cost order, double score, boolean maxed,
                          int levels, double key) {}

    static List<Row> rank(List<Item> items, Options o, Stats stats, Prices prices) {
        Map<String, Item> all = new HashMap<>();
        for (Item i : items) all.put(i.info().id(), i);
        String search = o.search() == null ? "" : o.search().trim().toLowerCase(Locale.ROOT);
        boolean ordered = o.sort() == Options.Sort.NAME || o.sort() == Options.Sort.RARITY;

        List<Scored> list = new ArrayList<>();
        for (Item i : items) {
            ShardEffect info = i.info();
            if (!info.consumable()) continue;
            if (o.show() == Options.Show.FUSION_ONLY && !i.fusionOnly()) continue;
            if (o.goal() != null && !info.goals().contains(o.goal())) continue;
            if (!SubFilters.matches(info, o.goal(), o.sub(), all)) continue;
            if (!search.isEmpty() && !(i.shardName() + " " + info.name() + " " + i.text())
                    .toLowerCase(Locale.ROOT).contains(search)) continue;
            boolean maxed = i.level() >= ShardRarity.MAX_LEVEL;
            if (maxed && o.hideMaxed()) continue;

            int levels = maxed ? 0 : o.toMax() ? ShardRarity.MAX_LEVEL - i.level() : 1;
            int need = maxed ? 0 : o.toMax() ? i.needMax() : i.needNext();
            int shards = Math.max(0, need - i.box());
            Cost insta = shards == 0 ? Cost.NOTHING : prices.cost(i, shards, true);
            Cost order = shards == 0 ? Cost.NOTHING : prices.cost(i, shards, false);
            double score = perLevel(i, o.goal(), stats, all, 0) * levels;
            if (o.show() == Options.Show.CHEAPER_TO_FUSE && !(o.instantBuy() ? insta : order).fusion()) continue;
            double coins = (o.instantBuy() ? insta : order).coins();
            double key = maxed ? Double.NaN : switch (o.sort()) {
                case BEST_VALUE -> shards == 0 ? Double.POSITIVE_INFINITY : score / coins;
                case CHEAPEST -> shards == 0 ? Double.POSITIVE_INFINITY : 1 / coins;
                case CLOSEST -> 1.0 / Math.max(1, i.needMax() - i.box());
                case FEWEST -> shards == 0 ? Double.POSITIVE_INFINITY : 1.0 / shards;
                case BIGGEST, RARITY, NAME -> score;
            };
            list.add(new Scored(i, need, shards, insta, order, score, maxed, levels, key));
        }

        Comparator<Scored> byName = Comparator.comparing(s -> s.item().shardName(), String.CASE_INSENSITIVE_ORDER);
        // rows without a key (no price) go after the rest, then the biggest key; ties by upgrade size
        Comparator<Scored> byKey = Comparator.<Scored, Boolean>comparing(s -> Double.isNaN(s.key()))
                .thenComparing(s -> Double.isNaN(s.key()) ? 0 : -s.key())
                .thenComparing(s -> -s.score())
                .thenComparing(byName);
        Comparator<Scored> chosenOrder = switch (o.sort()) {
            case NAME -> byName;
            case RARITY -> Comparator.<Scored>comparingInt(s -> -ShardRarity.parse(s.item().rarity()).ordinal())
                    .thenComparing(byKey);
            default -> byKey;
        };
        list.sort(Comparator.<Scored, Boolean>comparing(Scored::maxed).thenComparing(chosenOrder));

        double best = 0;
        for (Scored s : list) if (Double.isFinite(s.key())) best = Math.max(best, s.key());

        List<Row> rows = new ArrayList<>(list.size());
        for (int n = 0; n < list.size(); n++) {
            Scored s = list.get(n);
            Item i = s.item();
            double strength = Double.isInfinite(s.key()) ? 1
                    : Double.isNaN(s.key()) || best <= 0 ? 0 : s.key() / best;
            double next = n + 1 < list.size() ? list.get(n + 1).key() : Double.NaN;
            double lead = !ordered && Double.isFinite(s.key()) && Double.isFinite(next) && next > 0
                    ? s.key() / next : Double.NaN;
            Cost chosen = o.instantBuy() ? s.insta() : s.order();
            String source = s.maxed() ? "" : s.shards() == 0 ? "Ready"
                    : Double.isNaN(chosen.coins()) ? "" : chosen.fusion() ? "Fusion" : "Bazaar";
            boolean estimated = !s.maxed() && (i.level() + s.levels() > 1 || o.goal() == Goal.DAMAGE);
            rows.add(new Row(i.info().id(), i.shardName(), i.info().name(), i.rarity(), i.text(), i.level(),
                    ShardRarity.MAX_LEVEL, gainText(s, o.goal()), estimated, s.shards(),
                    Math.min(i.box(), s.need()), s.need(), s.insta().coins(), s.order().coins(), source, strength,
                    lead, i.isNew()));
        }
        return rows;
    }

    /** Plain wording: "+22.5% melee damage", "+5 Strength while on Foraging Islands". */
    private static String gainText(Scored s, Goal goal) {
        if (s.maxed()) return "Maxed";
        Item i = s.item();
        ShardEffect info = i.info();
        if (info.echo() != null) {
            return "Boosts your " + info.echo().family() + " shards" + (s.score() <= 0 ? " (none yet)" : "");
        }
        ShardEffect.Effect shown = null;
        for (ShardEffect.Effect e : info.effects()) {
            if (goal == null || e.goals().contains(goal)) {
                shown = e;
                break;
            }
        }
        String text;
        if (shown == null || shown.stat() == null || shown.stat().isEmpty() || shown.value() == 0) {
            boolean number = !EffectRules.numbers(info.text()).isEmpty();
            text = number ? EffectRules.scale(info.text(), s.levels() * i.ratio()) : info.text();
            text = text.replaceFirst("^Grants (a )?", "").replaceFirst("\\.$", "");
            return text.isEmpty() ? "Unknown effect" : text;
        }
        String amount = "+" + plain(shown.value() * s.levels() * i.ratio()) + ("%".equals(shown.unit()) ? "%" : "");
        String where = shown.condition() == null ? "" : shown.condition();
        if (shown.stat().equals("Damage") && (where.equals("melee") || where.equals("ranged"))) {
            return amount + " " + where + " damage";
        }
        if (where.startsWith("vs ")) return amount + " " + shown.stat().toLowerCase(Locale.ROOT) + " to " + where.substring(3);
        if (where.startsWith("in ")) return amount + " " + shown.stat() + " while on " + where.substring(3);
        return amount + " " + shown.stat() + (where.isEmpty() ? "" : " " + where);
    }

    /** 22.5, 9, 1.47: no trailing zeros. */
    private static String plain(double v) {
        return new java.math.BigDecimal(String.format(Locale.ROOT, v < 10 ? "%.2f" : "%.1f", v))
                .stripTrailingZeros().toPlainString();
    }
}
