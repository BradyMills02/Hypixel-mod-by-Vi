package vi.modid.hunting.planner;

import java.util.List;

/** The single door between the screen and the data. */
public final class Planner {
    private Planner() {}

    /** Ranked rows for these choices. Cheap enough to call when a choice changes, not every frame. */
    public static List<Row> rows(Options options) {
        return List.of();
    }

    /** E.g. "210 of 326 attributes read from your Attribute Menu". */
    public static String coverage() {
        return "";
    }

    /** E.g. "Using your 939 Strength and 1010 Crit Damage", or a note that defaults are used. */
    public static String statsNote() {
        return "";
    }

    /** Goes up whenever progress or prices change, so the screen knows to ask again. */
    public static long version() {
        return 0;
    }
}
