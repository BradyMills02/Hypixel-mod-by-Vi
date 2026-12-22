package vi.modid.hunting.planner;

import java.util.List;

/**
 * One attribute as the planner knows it: the shape of hunting/shard_effects.json (built by
 * tools/gen_shard_effects.py from the NotEnoughUpdates repo). Values are per level (level I).
 */
record ShardEffect(String id, String name, String shard, String bazaarId, String rarity, boolean consumable,
                   String text, List<Effect> effects, Echo echo, List<Goal> goals) {

    /** {@code unit} is "flat" or "%"; {@code factor} scales down gains that only work some of the time. */
    record Effect(String stat, double value, String unit, String condition, double factor, List<Goal> goals) {}

    /** "Your X Attributes are +N% stronger": boosts the attributes listed in {@code members}. */
    record Echo(String family, double value, List<String> members) {}
}
