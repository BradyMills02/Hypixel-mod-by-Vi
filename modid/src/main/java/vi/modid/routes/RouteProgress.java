package vi.modid.routes;

import java.util.List;

/**
 * Decides which point of a route is next. Reaching the next point moves on, and so does reaching one of the few after it
 * when you cut a corner. Those later points only count once you have left the spot this stretch began at and are getting
 * farther from the next point again, so a route that passes close to itself doesn't lose the points in between.
 */
public final class RouteProgress {
    private static final int LOOK_AHEAD = 3;

    private Route route;
    private int leg = -1; // the next point the numbers below are for
    private double startX, startY, startZ, closest;

    /** The index of the next point, now that the player is at x, y, z. */
    public int step(Route r, int next, boolean loop, double reach, double x, double y, double z) {
        List<Route.Point> pts = r.points;
        double away = distance(pts.get(next), x, y, z);
        if (r != route || next != leg) {
            route = r;
            leg = next;
            startX = x; startY = y; startZ = z;
            closest = away;
        }
        if (away <= reach) return after(next, pts.size(), loop);
        boolean left = Math.sqrt(square(x - startX) + square(y - startY) + square(z - startZ)) > 2 * reach;
        if (left && away > closest + 1) {
            for (int i = next, k = 0; k < LOOK_AHEAD; k++) {
                i = after(i, pts.size(), loop);
                if (i == next) break;
                if (distance(pts.get(i), x, y, z) <= reach) return after(i, pts.size(), loop);
            }
        }
        closest = Math.min(closest, away);
        return next;
    }

    /** The point after i. The last one is followed by the first, or by itself when the route doesn't loop. */
    private static int after(int i, int points, boolean loop) { return i + 1 < points ? i + 1 : loop ? 0 : i; }

    private static double distance(Route.Point p, double x, double y, double z) {
        return Math.sqrt(square(x - p.x - 0.5) + square(y - p.y - 0.5) + square(z - p.z - 0.5));
    }

    private static double square(double d) { return d * d; }
}
