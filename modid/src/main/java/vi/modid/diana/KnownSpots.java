package vi.modid.diana;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The blocks you have seen a burrow on. Burrows come back to the same blocks. Plain Java. */
public final class KnownSpots {
    private final Set<Spot> spots = new LinkedHashSet<>();
    private boolean changed;

    /** Takes over saved spots, each as [x, y, z]. */
    public void load(List<int[]> saved) {
        spots.clear();
        if (saved != null) for (int[] s : saved) if (s != null && s.length == 3) spots.add(new Spot(s[0], s[1], s[2]));
    }

    public List<int[]> toSave() {
        List<int[]> out = new ArrayList<>();
        for (Spot s : spots) out.add(new int[]{s.x(), s.y(), s.z()});
        return out;
    }

    public void add(Spot s) { if (spots.add(s)) changed = true; }

    public boolean has(Spot s) { return spots.contains(s); }

    public int size() { return spots.size(); }

    public void clear() { spots.clear(); changed = true; }

    public boolean takeChanged() { boolean c = changed; changed = false; return c; }
}
