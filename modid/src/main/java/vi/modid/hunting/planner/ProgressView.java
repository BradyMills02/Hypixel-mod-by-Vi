package vi.modid.hunting.planner;

import vi.modid.hunting.ShardRarity;

/**
 * One view of the two progress stores: AttributeShardProgress (exact level, preferred) and ShardOwnership
 * (syphoned and Hunting Box counts). Read only. No Minecraft imports.
 */
record ProgressView(int level, int needNext, int needMax) {

    /**
     * @param level     from the Attribute Menu, or null if never read
     * @param remaining "shards to max" from the Attribute Menu; 0 or less means unknown unless maxed
     * @param syphoned  from ShardOwnership, 0 if never read
     */
    static ProgressView of(ShardRarity rarity, Integer level, long remaining, int syphoned) {
        int lvl = level != null ? Math.max(0, Math.min(level, ShardRarity.MAX_LEVEL)) : rarity.levelFor(syphoned);
        if (lvl >= ShardRarity.MAX_LEVEL) return new ProgressView(lvl, 0, 0);
        int floor = rarity.shardsForLevel(lvl), ceil = rarity.shardsForLevel(lvl + 1);
        boolean exact = level != null && remaining > 0;
        int have;
        if (exact) {
            have = (int) Math.max(floor, Math.min(ceil - 1, rarity.maxShards() - remaining));
        } else {
            have = syphoned >= floor && syphoned < ceil ? syphoned : floor;
        }
        int needMax = exact ? (int) remaining : rarity.maxShards() - have;
        return new ProgressView(lvl, Math.max(1, Math.min(ceil - have, needMax)), needMax);
    }
}
