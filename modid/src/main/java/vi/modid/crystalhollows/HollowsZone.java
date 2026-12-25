package vi.modid.crystalhollows;

/**
 * The areas of the Crystal Hollows. The four quarters, the nucleus in the middle and the Magma Fields under all of
 * them are in the same place in every lobby; only the structures inside them move. Plain Java.
 */
public enum HollowsZone {
    NUCLEUS("Crystal Nucleus", 0xFFE0E0E0, null),
    JUNGLE("Jungle", 0xFFB45CFF, "Amethyst"),
    MITHRIL("Mithril Deposits", 0xFF55FF7F, "Jade"),
    GOBLIN("Goblin Holdout", 0xFFFFAA00, "Amber"),
    PRECURSOR("Precursor Remnants", 0xFF55C8FF, "Sapphire"),
    MAGMA("Magma Fields", 0xFFFF6A3D, "Topaz");

    /** The whole map is a square from MIN to MAX, split at MIDDLE both ways. Below HEAT it is all Magma Fields. */
    public static final double MIN = 202, MAX = 824, MIDDLE = 513, HEAT = 64, TOP = 189;
    public static final double CORE_X0 = 463, CORE_X1 = 560, CORE_Z0 = 460, CORE_Z1 = 563;

    public final String label;
    public final int color;
    /** The crystal found in this area, null for the nucleus. */
    public final String crystal;

    HollowsZone(String label, int color, String crystal) {
        this.label = label;
        this.color = color;
        this.crystal = crystal;
    }

    public static HollowsZone at(double x, double y, double z) {
        if (y < HEAT) return MAGMA;
        if (x >= CORE_X0 && x <= CORE_X1 && z >= CORE_Z0 && z <= CORE_Z1) return NUCLEUS;
        return quarter(x, z);
    }

    /** The quarter this spot is in, whatever its height. */
    public static HollowsZone quarter(double x, double z) {
        if (x < MIDDLE) return z < MIDDLE ? JUNGLE : GOBLIN;
        return z < MIDDLE ? MITHRIL : PRECURSOR;
    }

    public static boolean inside(double x, double y, double z) {
        return x >= MIN && x <= MAX && z >= MIN && z <= MAX && y >= 31 && y <= TOP;
    }
}
