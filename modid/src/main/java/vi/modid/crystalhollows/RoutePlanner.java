package vi.modid.crystalhollows;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The order to visit the stops in. Each leg is either walked straight from the stop before, or done by warping to the
 * Crystal Nucleus and walking from there, whichever is shorter. The order is the shortest of them all, or the closest
 * stop every time. "Goblin Queen's Den" always comes straight after "King Yolkar", because King's Scent runs out.
 * Distances are straight lines, so this is a guide, not a promise.
 */
final class RoutePlanner {
    static final String KING = "King Yolkar", QUEEN = "Goblin Queen's Den";
    /** Blocks' worth of time a /warp cn costs. */
    private static final double WARP_COST = 25;

    /** warps: how many legs start with a warp, the last one back to the nucleus included. */
    record Plan(List<String> order, double length, int warps, boolean warpFirst) {
        static final Plan NONE = new Plan(List.of(), 0, 0, false);
        /** The length without what the warps were counted as. */
        double walked() { return length - warps * WARP_COST; }
    }

    private RoutePlanner() {}

    /** first: the stop to begin with, or null to choose. closestFirst: always the closest next stop, not the shortest run. */
    static Plan plan(Vec3 from, Vec3 nucleus, Map<String, Vec3> stops, boolean endAtNucleus, String first, boolean closestFirst) {
        if (stops.isEmpty()) return Plan.NONE;
        Plan closest = search(from, nucleus, stops, endAtNucleus, first, true);
        if (closestFirst) return closest;
        // warps make many orders equally long, and then the one that starts with the closest stop is the nicest
        Plan shortest = search(from, nucleus, stops, endAtNucleus, first, false);
        return closest.length() <= shortest.length() + 1 ? closest : shortest;
    }

    private static Plan search(Vec3 from, Vec3 nucleus, Map<String, Vec3> stops, boolean endAtNucleus, String first, boolean closestFirst) {
        Search s = new Search(nucleus, stops, endAtNucleus, closestFirst);
        List<String> done = new ArrayList<>(), left = new ArrayList<>(stops.keySet());
        Vec3 at = from;
        double length = 0;
        if (first != null && left.remove(first)) {
            done.add(first);
            at = stops.get(first);
            length = s.leg(from, at);
        }
        s.visit(at, done, left, length);
        int warps = 0;
        Vec3 last = from;
        for (String name : s.best) {
            Vec3 p = stops.get(name);
            if (warpShorter(last, nucleus, p)) warps++;
            last = p;
        }
        if (endAtNucleus && warpShorter(last, nucleus, nucleus)) warps++;
        return new Plan(s.best, s.bestLength, warps, warpShorter(from, nucleus, stops.get(s.best.get(0))));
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
        private final boolean endAtNucleus, closestFirst;
        private List<String> best;
        private double bestLength = Double.MAX_VALUE;

        Search(Vec3 nucleus, Map<String, Vec3> stops, boolean endAtNucleus, boolean closestFirst) {
            this.nucleus = nucleus;
            this.stops = stops;
            this.endAtNucleus = endAtNucleus;
            this.closestFirst = closestFirst;
        }

        double leg(Vec3 a, Vec3 b) {
            return Math.min(a.distanceTo(b), WARP_COST + nucleus.distanceTo(b));
        }

        /** Where you may go from here: never to the Queen before the King, and nowhere else once he is done. */
        private List<String> choices(Vec3 at, List<String> left) {
            if (left.contains(QUEEN) && !left.contains(KING)) return List.of(QUEEN);
            List<String> out = new ArrayList<>(left);
            out.remove(QUEEN);
            if (!closestFirst) return out;
            String closest = out.get(0);
            for (String name : out) {
                if (leg(at, stops.get(name)) < leg(at, stops.get(closest))) closest = name;
            }
            return List.of(closest);
        }

        void visit(Vec3 at, List<String> done, List<String> left, double length) {
            if (length >= bestLength) return;
            if (left.isEmpty()) {
                double total = length + (endAtNucleus ? leg(at, nucleus) : 0);
                if (total < bestLength) { bestLength = total; best = new ArrayList<>(done); }
                return;
            }
            for (String name : choices(at, left)) {
                int i = left.indexOf(name);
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
