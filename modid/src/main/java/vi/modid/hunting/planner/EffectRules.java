package vi.modid.hunting.planner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The stat table, reading the numbers out of effect text, and sorting attributes that are not in the bundled data.
 * No Minecraft imports, so it can be tested on its own.
 */
final class EffectRules {
    private EffectRules() {}

    /**
     * A stat's tab, and a rough amount a player already has of it. A flat +N is worth about N / base of that stat,
     * which is how different stats in one tab are compared. These bases are assumptions, not game data.
     */
    record Stat(Goal goal, double base) {}

    static final Map<String, Stat> STATS = new LinkedHashMap<>();

    private static void stat(Goal goal, double base, String... names) {
        for (String n : names) STATS.put(n, new Stat(goal, base));
    }

    static {
        stat(Goal.DEFENSE, 3000, "Health");
        stat(Goal.DEFENSE, 1100, "Defense");
        stat(Goal.DEFENSE, 200, "True Defense", "Health Regen");
        stat(Goal.DEFENSE, 150, "Vitality");
        stat(Goal.DAMAGE, 100, "Strength", "Crit Damage", "Attack Speed");
        stat(Goal.MANA, 1100, "Intelligence");
        stat(Goal.MANA, 100, "Mana per hit");
        stat(Goal.MAGIC_FIND, 300, "Magic Find");
        stat(Goal.FARMING, 1000, "Farming Fortune");
        stat(Goal.FARMING, 150, "Farming Wisdom");
        stat(Goal.FARMING, 100, "Overbloom", "Bonus Pest Chance", "Crop Growth");
        stat(Goal.MINING, 2000, "Mining Speed");
        stat(Goal.MINING, 1000, "Mining Fortune");
        stat(Goal.MINING, 500, "Gemstone Fortune", "Ore Fortune", "Block Fortune");
        stat(Goal.MINING, 150, "Mining Wisdom");
        stat(Goal.MINING, 100, "Mining Spread", "Gemstone Spread", "Cold Resistance", "Heat Resistance");
        stat(Goal.FORAGING, 500, "Fig Fortune", "Mangrove Fortune", "Helix Fortune", "Foraging Fortune");
        stat(Goal.FORAGING, 400, "Sweep");
        stat(Goal.FORAGING, 150, "Foraging Wisdom");
        stat(Goal.FORAGING, 20, "Timber");
        stat(Goal.FISHING, 300, "Fishing Speed");
        stat(Goal.FISHING, 150, "Fishing Wisdom");
        stat(Goal.FISHING, 100, "Pressure Resistance");
        stat(Goal.FISHING, 50, "Sea Creature Chance", "Trophy Chance");
        stat(Goal.FISHING, 30, "Double Hook Chance", "Respiration");
        stat(Goal.FISHING, 20, "Treasure Chance");
        stat(Goal.HUNTING, 100, "Hunting Fortune");
        stat(Goal.HUNTING, 150, "Hunting Wisdom");
        stat(Goal.HUNTING, 50, "Tracking");
        stat(Goal.HUNTING, 10, "Charm Chance");
        stat(Goal.MISC, 150, "Combat Wisdom", "Taming Wisdom", "Enchanting Wisdom", "Social Wisdom");
        stat(Goal.MISC, 400, "Speed");
        stat(Goal.MISC, 100, "Pet Growth", "Tuning Points");
        stat(Goal.MISC, 20, "Coin");
    }

    /** A number that grows with the attribute level: "+2.5%" or "by 0.5". */
    private static final Pattern SCALING =
            Pattern.compile("(?<!every )(?<!Limit of )(\\+|\\bby )(\\d[\\d,]*(?:\\.\\d+)?)");

    static List<Double> numbers(String text) {
        List<Double> out = new ArrayList<>();
        Matcher m = SCALING.matcher(text);
        while (m.find()) out.add(Double.parseDouble(m.group(2).replace(",", "")));
        return out;
    }

    /** The text with every scaling number multiplied by {@code times}. */
    static String scale(String text, double times) {
        Matcher m = SCALING.matcher(text);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            double v = Double.parseDouble(m.group(2).replace(",", "")) * times;
            m.appendReplacement(b, Matcher.quoteReplacement(m.group(1) + format(v)));
        }
        m.appendTail(b);
        return b.toString();
    }

    static String format(double v) {
        String s = String.format(Locale.ROOT, "%.3f", v);
        return s.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    /** Menu and lore text without colour codes and icon characters. */
    static String clean(String s) {
        return s.replaceAll("\u00a7.", "").replaceAll("[^\\x20-\\x7e]", "").replaceAll(" {2,}", " ").trim();
    }

    /**
     * How the live Attribute Menu text (which shows the value at {@code level}) compares with the bundled level I
     * text: 1 when the game agrees that level N is N times level I, or when the two cannot be compared.
     */
    static double liveRatio(String bundled, String live, int level) {
        List<Double> a = numbers(bundled), b = numbers(live);
        if (a.isEmpty() || a.size() != b.size() || a.get(0) <= 0) return 1;
        double ratio = b.get(0) / (a.get(0) * Math.max(1, level));
        return ratio > 0.34 && ratio < 3 ? ratio : 1;
    }

    private static final String[][] KEYWORDS = {
            {"DAMAGE", "damage|strength"}, {"DEFENSE", "defense|health"}, {"MANA", "mana|intelligence"},
            {"DUNGEONS", "dungeon|catacombs|kuudra|slayer"}, {"MAGIC_FIND", "magic find"},
            {"FARMING", "farm|garden|crop|pest|visitor"}, {"MINING", "mining|mine|gemstone|powder|ore\\b"},
            {"FORAGING", "forag|tree|log\\b|sweep|honey"}, {"FISHING", "fish|sea creature|bait|trophy"},
            {"HUNTING", "hunt|shard|tracking|trap|lasso"},
    };

    /** An attribute that is not in the bundled data: by its effect text, then its menu category, else Misc. */
    static ShardEffect classify(String id, String name, String shard, String bazaarId, String rarity,
                                String text, String category, int level) {
        int at = Math.max(1, level);
        List<ShardEffect.Effect> effects = new ArrayList<>();
        String lower = text.toLowerCase(Locale.ROOT);
        double factor = lower.contains(" mobs") ? 0.1 : lower.contains(" while ") ? 0.4 : 1;
        for (Map.Entry<String, Stat> e : STATS.entrySet()) {
            Matcher m = Pattern.compile("\\+([\\d.]*\\d)(%?) " + e.getKey() + "\\b").matcher(text);
            if (m.find()) {
                effects.add(new ShardEffect.Effect(e.getKey(), Double.parseDouble(m.group(1)) / at,
                        m.group(2).isEmpty() ? "flat" : "%", "", factor, List.of(e.getValue().goal())));
            }
        }
        if (effects.isEmpty()) {
            Goal goal = keywordGoal(lower);
            String cat = category.toLowerCase(Locale.ROOT);
            if (goal == null) goal = keywordGoal(cat);
            if (goal == null && cat.contains("combat")) goal = Goal.DAMAGE;
            if (goal == null) goal = Goal.MISC;
            List<Double> n = numbers(text);
            double v = n.isEmpty() ? 0 : n.get(0) / at;
            effects.add(new ShardEffect.Effect(goal == Goal.DAMAGE ? "Damage" : "", v,
                    text.contains("%") ? "%" : "flat", "", factor, List.of(goal)));
        }
        List<Goal> goals = effects.stream().flatMap(e -> e.goals().stream()).distinct().toList();
        // the text stored here is the level I form, like the bundled data
        return new ShardEffect(id, name, shard, bazaarId, rarity, true, scale(text, 1.0 / at), effects, null, goals);
    }

    private static Goal keywordGoal(String lower) {
        for (String[] k : KEYWORDS) {
            if (Pattern.compile("\\b(?:" + k[1] + ")").matcher(lower).find()) return Goal.valueOf(k[0]);
        }
        return null;
    }
}
