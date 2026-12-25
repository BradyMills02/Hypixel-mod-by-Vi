package vi.modid.diana;

import java.util.Collection;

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

    public final String label, command;
    private final double x, y, z, extra; // extra: blocks lost getting out of there

    HubWarp(String label, String command, double x, double y, double z, double extra) {
        this.label = label; this.command = command; this.x = x; this.y = y; this.z = z; this.extra = extra;
    }

    /** The warp that saves the most, or null if it saves less than minSaved or you are already closer than minAway. */
    public static HubWarp best(Spot target, double px, double py, double pz, Collection<HubWarp> allowed, double minSaved, double minAway) {
        double walk = target.distance(px, py, pz);
        if (walk <= minAway) return null;
        HubWarp best = null;
        double bestCost = walk - minSaved;
        for (HubWarp w : allowed) {
            double cost = target.distance(w.x, w.y, w.z) + w.extra;
            if (cost < bestCost) { bestCost = cost; best = w; }
        }
        return best;
    }
}
