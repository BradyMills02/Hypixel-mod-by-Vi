package vi.modid.diana;

/** The Hub's warps and where they put you. */
public enum HubWarp {
    HUB("Hub", "hub", 0, 77, 0, 0),
    CASTLE("Castle", "castle", -250, 130, 45, 0),
    WIZARD("Wizard", "wizard", 44, 119, 93, 0),
    STONKS("Stonks", "stonks", -37, 70, -82, 0),
    MUSEUM("Museum", "museum", 29, 72, 1, 0),
    CRYPT("Crypt", "crypt", -161, 62, -107, 10),
    TAYLOR("Taylor", "taylor", 29, 73, -42, 0),
    DARK_AUCTION("Dark Auction", "da", 91, 75, 173, 0);

    private static final double NEAR = 12;

    public final String label, command;
    private final double x, y, z, extra; // extra: blocks lost getting out of there

    HubWarp(String label, String command, double x, double y, double z, double extra) {
        this.label = label; this.command = command; this.x = x; this.y = y; this.z = z; this.extra = extra;
    }

    /** How far this block is from where the warp puts you. */
    public double distance(Spot s) { return s.distance(x, y, z); }

    double extra() { return extra; }

    /** The warp that puts you here, or null. */
    public static HubWarp at(double px, double py, double pz) {
        for (HubWarp w : values())
            if ((px - w.x) * (px - w.x) + (py - w.y) * (py - w.y) + (pz - w.z) * (pz - w.z) < NEAR * NEAR) return w;
        return null;
    }
}
