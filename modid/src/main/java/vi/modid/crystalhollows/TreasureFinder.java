package vi.modid.crystalhollows;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which Mines of Divan chest the metal detector is pointing at. The chests are always in the same places inside the
 * structure, so the distance on the action bar, read while standing still in a few spots, leaves only one. Plain Java.
 */
final class TreasureFinder {
    /** From each keeper to the middle of the structure. */
    private static final Map<String, int[]> KEEPERS = new LinkedHashMap<>();
    static {
        KEEPERS.put("Diamond", new int[]{33, 0, 3});
        KEEPERS.put("Lapis", new int[]{-33, 0, -3});
        KEEPERS.put("Emerald", new int[]{-3, 0, 33});
        KEEPERS.put("Gold", new int[]{3, 0, -33});
    }
    /** From the middle to the spot the chest list is counted from. */
    private static final int[] LIST_START = {5, 17, 5};
    private static final double TOLERANCE = 0.25;
    private static final double MOVED = 0.05;

    record Spot(int x, int y, int z) {}

    private final List<int[]> offsets;
    private List<Spot> all = List.of(), left = List.of();
    private double px, py, pz, distance = -1;
    private boolean read;
    private Spot lastFound;

    /** Entries are "x:y:z", as in SkyHanni's list. */
    TreasureFinder(List<String> list) {
        List<int[]> out = new ArrayList<>();
        for (String s : list) {
            String[] p = s.split(":");
            out.add(new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim())});
        }
        offsets = List.copyOf(out);
    }

    /** The gem in "Keeper of Diamond", or null when the name is something else. */
    static String keeper(String name) {
        int i = name.indexOf("Keeper of ");
        if (i < 0) return null;
        String gem = name.substring(i + 10).trim();
        return KEEPERS.containsKey(gem) ? gem : null;
    }

    boolean located() { return !all.isEmpty(); }

    /** A keeper was seen at this block. All four give the same answer, so one is enough. */
    void locate(String gem, int x, int y, int z) {
        int[] k = KEEPERS.get(gem);
        int cx = x + k[0] + LIST_START[0], cy = y + k[1] + LIST_START[1], cz = z + k[2] + LIST_START[2];
        List<Spot> out = new ArrayList<>();
        for (int[] o : offsets) out.add(new Spot(cx - o[0], cy - o[1], cz - o[2]));
        all = List.copyOf(out);
        left = all;
    }

    void forget() {
        all = List.of();
        found();
        lastFound = null;
    }

    /** The treasure was dug up: the next one is anywhere again. */
    void found() {
        lastFound = left.size() == 1 ? left.get(0) : null;
        left = all;
        read = false;
        distance = -1;
    }

    /**
     * A distance shown while you were at this position. Only counts when the same number was already shown at the same
     * position, because the number on screen is a little behind while you move. Returns true if it was used.
     */
    boolean distance(double d, double x, double y, double z) {
        boolean same = d == distance && Math.abs(x - px) < MOVED && Math.abs(y - py) < MOVED && Math.abs(z - pz) < MOVED;
        if (!same) {
            distance = d; px = x; py = y; pz = z;
            read = false;
            return false;
        }
        if (read || all.isEmpty()) return false;
        read = true;
        List<Spot> fit = fitting(left, d, x, y, z);
        // nothing fits: the treasure changed without us seeing it, so start again from this reading
        if (fit.isEmpty()) fit = fitting(all, d, x, y, z);
        left = fit.isEmpty() ? all : fit;
        return true;
    }

    private List<Spot> fitting(List<Spot> from, double d, double x, double y, double z) {
        List<Spot> out = new ArrayList<>();
        for (Spot s : from) {
            if (s.equals(lastFound)) continue; // never twice in a row
            double dx = s.x - x, dy = s.y + 1 - y, dz = s.z - z;
            if (Math.abs(Math.sqrt(dx * dx + dy * dy + dz * dz) - d) <= TOLERANCE) out.add(s);
        }
        return out;
    }

    /** The chests it can still be; all of them before the first reading. */
    List<Spot> left() { return left; }

    boolean narrowed() { return left.size() < all.size(); }
}
