package vi.modid.hunting.planner;

/**
 * One shard on the planner screen.
 *
 * @param level       current attribute level, 0 if none
 * @param maxLevel    normally 10
 * @param gainText    what you gain for this upgrade, e.g. "+5 Strength" (effect text if no number is known)
 * @param estimated   true when the gain or damage figure is an estimate
 * @param shards      shards still to buy for this upgrade, after the ones you already have
 * @param have        shards in your Hunting Box that count toward this upgrade
 * @param need        shards this upgrade takes in total
 * @param instaCost   total coins for the shards still to buy, buying instantly, or NaN when there is no price
 * @param orderCost   total coins for the shards still to buy, with a buy order, or NaN when there is no price
 * @param source      "Bazaar", "Fusion", "Ready" (enough already) or "" when unknown
 * @param strength    0 to 1, this row's score against the best row in the list (for the bar)
 * @param lead        how many times better than the row below, NaN for the last row or when it cannot be told
 * @param isNew       not in the data that ships with the mod
 */
public record Row(String id, String shardName, String attributeName, String rarity, String effect,
                  int level, int maxLevel, String gainText, boolean estimated, int shards, int have, int need,
                  double instaCost, double orderCost,
                  String source, double strength, double lead, boolean isNew) {}
