package vi.modid.hunting.planner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

/** The smaller filters inside each tab. No Minecraft imports. */
final class SubFilters {
    private SubFilters() {}

    private static final Map<Goal, Map<String, BiPredicate<ShardEffect, ShardEffect.Effect>>> ALL =
            new LinkedHashMap<>();

    private static void add(Goal goal, String name, BiPredicate<ShardEffect, ShardEffect.Effect> test) {
        ALL.computeIfAbsent(goal, g -> new LinkedHashMap<>()).put(name, test);
    }

    /** Everything in the tab that no other filter takes. */
    private static void other(Goal goal) {
        List<BiPredicate<ShardEffect, ShardEffect.Effect>> rest = new ArrayList<>(ALL.get(goal).values());
        add(goal, "Other", (s, e) -> rest.stream().noneMatch(t -> t.test(s, e)));
    }

    private static boolean stat(ShardEffect.Effect e, String regex) {
        return Pattern.matches(regex, e.stat());
    }

    private static boolean says(ShardEffect s, String regex) {
        return Pattern.compile(regex).matcher(s.name() + ": " + s.text()).find();
    }

    private static boolean mobOnly(ShardEffect.Effect e) {
        return e.condition().startsWith("vs ");
    }

    static {
        // melee and bow take what works on any target; mob specific ones are under Mobs
        add(Goal.DAMAGE, "Melee", (s, e) -> !mobOnly(e) && !stat(e, "Intelligence")
                && !e.condition().equals("ranged") && !e.condition().startsWith("Dragon Shortbow"));
        add(Goal.DAMAGE, "Bow", (s, e) -> !mobOnly(e) && !stat(e, "Intelligence|Attack Speed")
                && !e.condition().equals("melee") && !says(s, "Axe"));
        add(Goal.DAMAGE, "Magic", (s, e) -> stat(e, "Intelligence"));
        // zombie, spider, wolf, enderman and blaze slayers, and bosses
        add(Goal.DAMAGE, "Slayer", (s, e) -> mobOnly(e)
                && e.condition().matches("vs (Undead|Arthropod|Animal|Ender|Infernal|bosses).*"));
        add(Goal.DAMAGE, "Mobs", (s, e) -> mobOnly(e));

        add(Goal.DEFENSE, "Health", (s, e) -> stat(e, "Health"));
        add(Goal.DEFENSE, "Defense", (s, e) -> stat(e, "Defense|True Defense") && !mobOnly(e));
        add(Goal.DEFENSE, "Healing", (s, e) -> stat(e, "Health Regen|Vitality") || says(s, "Heals for"));
        add(Goal.DEFENSE, "Mobs", (s, e) -> mobOnly(e));
        other(Goal.DEFENSE);

        add(Goal.MANA, "Intelligence", (s, e) -> stat(e, "Intelligence"));
        add(Goal.MANA, "Regen and cost", (s, e) -> !stat(e, "Intelligence"));

        add(Goal.MAGIC_FIND, "Anywhere", (s, e) -> stat(e, "Magic Find") && e.condition().isEmpty());
        add(Goal.MAGIC_FIND, "Mobs", (s, e) -> mobOnly(e));
        add(Goal.MAGIC_FIND, "Islands", (s, e) -> e.condition().startsWith("in "));
        other(Goal.MAGIC_FIND);

        add(Goal.FARMING, "Fortune", (s, e) -> stat(e, "Farming Fortune|Overbloom"));
        add(Goal.FARMING, "Pests", (s, e) -> says(s, "Pest"));
        add(Goal.FARMING, "Visitors", (s, e) -> says(s, "Visitor"));
        other(Goal.FARMING);

        add(Goal.MINING, "Fortune", (s, e) -> stat(e, ".*Fortune"));
        add(Goal.MINING, "Speed", (s, e) -> stat(e, "Mining Speed") || says(s, "Pickaxe Ability"));
        add(Goal.MINING, "Spread", (s, e) -> stat(e, ".*Spread"));
        add(Goal.MINING, "Powder and HOTM", (s, e) -> says(s, "Powder|HOTM|Heart of the Mountain"));
        other(Goal.MINING);

        add(Goal.FORAGING, "Fortune", (s, e) -> stat(e, ".*Fortune"));
        add(Goal.FORAGING, "Sweep", (s, e) -> stat(e, "Sweep|Timber") || says(s, "Sweep|Toughness"));
        add(Goal.FORAGING, "Honey", (s, e) -> says(s, "Honey"));
        add(Goal.FORAGING, "Tree Gifts", (s, e) -> says(s, "Tree Gifts"));
        other(Goal.FORAGING);

        add(Goal.FISHING, "Speed", (s, e) -> stat(e, "Fishing Speed"));
        add(Goal.FISHING, "Sea creatures", (s, e) -> says(s, "Sea Creature|Double Hook"));
        add(Goal.FISHING, "Treasure and trophy", (s, e) -> says(s, "Treasure|Trophy|OUTSTANDING|GREAT"));
        other(Goal.FISHING);

        add(Goal.HUNTING, "Fortune", (s, e) -> stat(e, "Hunting Fortune"));
        add(Goal.HUNTING, "Tracking", (s, e) -> stat(e, "Tracking"));
        other(Goal.HUNTING);

        add(Goal.DUNGEONS, "Catacombs", (s, e) -> says(s, "Catacombs|Dungeon|Kuudra"));
        add(Goal.DUNGEONS, "Slayer", (s, e) -> says(s, "Slayer"));
        add(Goal.DUNGEONS, "Essence", (s, e) -> says(s, "Essence"));
        other(Goal.DUNGEONS);

        add(Goal.MISC, "Wisdom", (s, e) -> stat(e, ".*Wisdom"));
        add(Goal.MISC, "Pets", (s, e) -> says(s, "\\bpets?\\b|\\bPet\\b"));
        add(Goal.MISC, "Rabbits and chocolate", (s, e) -> says(s, "Rabbit|Chocolate|Hoppity"));
        other(Goal.MISC);
    }

    static List<String> names(Goal goal) {
        Map<String, ?> m = goal == null ? null : ALL.get(goal);
        return m == null ? List.of() : List.copyOf(m.keySet());
    }

    /** True when the attribute belongs under this filter. An echo does when something it boosts does. */
    static boolean matches(ShardEffect info, Goal goal, String sub, Map<String, Ranking.Item> all) {
        if (goal == null || sub == null) return true;
        BiPredicate<ShardEffect, ShardEffect.Effect> test = ALL.getOrDefault(goal, Map.of()).get(sub);
        return test == null || matches(info, goal, test, all, 0);
    }

    private static boolean matches(ShardEffect info, Goal goal, BiPredicate<ShardEffect, ShardEffect.Effect> test,
                                   Map<String, Ranking.Item> all, int depth) {
        if (info.echo() != null) {
            if (depth > 1) return false;
            for (String id : info.echo().members()) {
                Ranking.Item m = all.get(id);
                if (m != null && matches(m.info(), goal, test, all, depth + 1)) return true;
            }
            return false;
        }
        for (ShardEffect.Effect e : info.effects()) {
            if (e.goals().contains(goal) && test.test(info, e)) return true;
        }
        return false;
    }
}
