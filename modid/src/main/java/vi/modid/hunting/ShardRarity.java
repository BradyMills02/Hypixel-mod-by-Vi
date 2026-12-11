package vi.modid.hunting;

import java.util.Locale;

/** Attribute shard rarities and how many shards each attribute level costs (Hypixel SkyBlock Wiki, Attributes page). */
public enum ShardRarity {
    COMMON(0xFFFFFFFF, 1, 3, 5, 6, 7, 8, 10, 14, 18, 24),       // 96 to max
    UNCOMMON(0xFF55FF55, 1, 2, 3, 4, 5, 6, 7, 8, 12, 16),       // 64
    RARE(0xFF5555FF, 1, 2, 3, 3, 4, 4, 5, 6, 8, 12),            // 48
    EPIC(0xFFAA00AA, 1, 1, 2, 2, 3, 3, 4, 4, 5, 7),             // 32
    LEGENDARY(0xFFFFAA00, 1, 1, 1, 2, 2, 2, 3, 3, 4, 5);        // 24

    public final int color;
    private final int[] perLevel;
    private final int[] cumulative;

    ShardRarity(int color, int... perLevel) {
        this.color = color;
        this.perLevel = perLevel;
        this.cumulative = new int[perLevel.length];
        int sum = 0;
        for (int i = 0; i < perLevel.length; i++) cumulative[i] = sum += perLevel[i];
    }

    public static final int MAX_LEVEL = 10;

    public int maxShards() { return cumulative[MAX_LEVEL - 1]; }

    /** Shards syphoned in total to reach {@code level} (0 for level 0). */
    public int shardsForLevel(int level) {
        if (level <= 0) return 0;
        return cumulative[Math.min(level, MAX_LEVEL) - 1];
    }

    /** Shards needed to go from {@code level} to {@code level + 1}. */
    public int shardsForNext(int level) {
        return level >= MAX_LEVEL ? 0 : perLevel[Math.max(0, level)];
    }

    /** Attribute level reached with {@code shards} syphoned. */
    public int levelFor(int shards) {
        int lvl = 0;
        while (lvl < MAX_LEVEL && shards >= cumulative[lvl]) lvl++;
        return lvl;
    }

    public static ShardRarity parse(String s) {
        try {
            return valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            return COMMON;
        }
    }

    public String display() {
        return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT);
    }
}
