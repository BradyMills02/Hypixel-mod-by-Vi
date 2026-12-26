package vi.modid.kuudra;

/** The Kuudra pet's extra Crimson Essence, which grows with its rarity and level. No game classes. */
public final class KuudraPet {
    private KuudraPet() {}

    /** Percent, 0 if the rarity is not known. */
    public static double bonus(String tier, int level) {
        int top = switch (tier) {
            case "COMMON" -> 10;
            case "UNCOMMON", "RARE" -> 15;
            case "EPIC", "LEGENDARY" -> 20;
            default -> 0;
        };
        return Math.round(top * Math.max(0, Math.min(level, 100))) / 100.0;
    }
}
