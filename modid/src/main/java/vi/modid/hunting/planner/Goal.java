package vi.modid.hunting.planner;

/** The tabs along the top of the Shard Planner. MISC takes anything that fits nowhere else. */
public enum Goal {
    DAMAGE("Damage", "⚔"), DEFENSE("Defense", "❈"), MANA("Mana", "✎"), MAGIC_FIND("Magic Find", "✯"),
    FARMING("Farming", "☘"), MINING("Mining", "⛏"), FORAGING("Foraging", "♣"), FISHING("Fishing", "≈"),
    HUNTING("Hunting", "➶"), DUNGEONS("Dungeons", "☠"), MISC("Misc", "•");

    public final String label, icon;

    Goal(String label, String icon) {
        this.label = label;
        this.icon = icon;
    }
}
