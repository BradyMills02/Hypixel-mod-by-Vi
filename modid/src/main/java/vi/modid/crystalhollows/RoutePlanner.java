package vi.modid.crystalhollows;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Shortest visiting order. Each leg is either walked straight from where you are, or done by warping to the
 * Crystal Nucleus and walking from there, whichever is shorter. "King Yolkar" always comes before
 * "Goblin Queen's Den". Distances are straight lines, so this is a guide, not a promise.
 */
final class RoutePlanner {
    static final String KING = "King Yolkar", QUEEN = "Goblin Queen's Den";
    /** Blocks' worth of time a /warp cn costs. */
    private static final double WARP_COST = 25;

    record Plan(List<String> order, double length, boolean warpFirst) {}

    private RoutePlanner() {}

    static Plan plan(Vec3 from, Vec3 nucleus, Map<String, Vec3> stops, boolean endAtNucleus) {
        Search s = new Search(nucleus, stops, endAtNucleus);
        s.visit(from, new ArrayList<>(), new ArrayList<>(stops.keySet()), 0);
        if (s.best == null || s.best.isEmpty()) return new Plan(List.of(), 0, false);
        Vec3 first = stops.get(s.best.get(0));
        return new Plan(s.best, s.bestLength, warpShorter(from, nucleus, first));
    }

    static boolean warpShorter(Vec3 from, Vec3 nucleus, Vec3 to) {
        return WARP_COST + nucleus.distanceTo(to) < from.distanceTo(to);
    }

    /** Once the hint says warp, it stays until walking is clearly better, so it does not blink as you move. */
    static boolean warpStillShorter(Vec3 from, Vec3 nucleus, Vec3 to) {
        return WARP_COST + nucleus.distanceTo(to) < from.distanceTo(to) + 10;
    }

    private static final class Search {
        private final Vec3 nucleus;
        private final Map<String, Vec3> stops;
        private final boolean endAtNucleus;
        private List<String> best;
        private double bestLength = Double.MAX_VALUE;

        Search(Vec3 nucleus, Map<String, Vec3> stops, boolean endAtNucleus) {
            this.nucleus = nucleus;
            this.stops = stops;
            this.endAtNucleus = endAtNucleus;
        }

        private double leg(Vec3 a, Vec3 b) {
            return Math.min(a.distanceTo(b), WARP_COST + nucleus.distanceTo(b));
        }

        void visit(Vec3 at, List<String> done, List<String> left, double length) {
            if (length >= bestLength) return;
            if (left.isEmpty()) {
                double total = length + (endAtNucleus ? leg(at, nucleus) : 0);
                if (total < bestLength) { bestLength = total; best = new ArrayList<>(done); }
                return;
            }
            for (int i = 0; i < left.size(); i++) {
                String name = left.get(i);
                if (name.equals(QUEEN) && left.contains(KING)) continue;
                left.remove(i);
                done.add(name);
                Vec3 p = stops.get(name);
                visit(p, done, left, length + leg(at, p));
                done.remove(done.size() - 1);
                left.add(i, name);
            }
        }
    }
}
