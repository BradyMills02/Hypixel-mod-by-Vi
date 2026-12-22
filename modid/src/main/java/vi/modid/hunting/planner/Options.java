package vi.modid.hunting.planner;

/** What the player has chosen on the screen. */
public record Options(Goal goal, boolean toMax, boolean instantBuy, Sort sort, String search, boolean hideMaxed) {
    public enum Sort {
        BEST_VALUE("Best value"), BIGGEST("Biggest upgrade"), CHEAPEST("Cheapest"), CLOSEST("Closest to max");

        public final String label;

        Sort(String label) { this.label = label; }
    }
}
