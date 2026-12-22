package vi.modid.hunting.planner;

/** What the player has chosen on the screen. {@code sub} is a sub-filter of the tab, or null for all. */
public record Options(Goal goal, boolean toMax, boolean instantBuy, Sort sort, String search, boolean hideMaxed,
                      String sub, Show show) {
    /** Which shards to list: all of them (Shard Planner), or those cheaper to fuse (Fusion Planner). */
    public enum Show { ALL, CHEAPER_TO_FUSE }
    public enum Sort {
        BEST_VALUE("Best value"), BIGGEST("Biggest upgrade"), CHEAPEST("Cheapest"), CLOSEST("Closest to max"),
        FEWEST("Fewest shards"), RARITY("Rarity"), NAME("Name");

        public final String label;

        Sort(String label) { this.label = label; }
    }
}
