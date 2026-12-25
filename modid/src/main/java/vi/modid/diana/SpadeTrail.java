package vi.modid.diana;

import java.util.ArrayList;
import java.util.List;

/**
 * Works out where the lava drip trail of the spade's Echo ability ends, from its first few drips.
 *
 * The trail is a cubic Bezier curve. It starts at the first drip, a block in front of your eyes. The second control point
 * is 4 blocks further along your look and 3 up, the third is 3 above the end, and the end is the top of the burrow's
 * block. Drips are evenly spaced in the curve's parameter: 1/n apart, n being the curve's length / 1.8875. The game only
 * sends the start of the trail, but those rules leave one unknown (the end), so a handful of drips is enough.
 */
public final class SpadeTrail {
    /** Drips this close to the curve (blocks) mean the block is right. A block to the side is much further off. */
    private static final double FITS = 1e-3;
    private static final double STEP = 1.8875, MAX_STEPS = 280;
    private static final int CHORDS = 19;
    private static final int ROUGH_FROM = 8;

    /** exact: the drips lie on the curve to this block. Otherwise it is the best estimate so far. */
    public record Guess(Spot spot, boolean exact) {}

    private final List<double[]> drips = new ArrayList<>();
    private final double[] eye, look;

    /** eye and look: yours when you used the spade. */
    public SpadeTrail(double[] eye, double[] look) { this.eye = eye; this.look = look; }

    public void add(double x, double y, double z) { drips.add(new double[]{x, y, z}); }

    public int size() { return drips.size(); }

    public double[] last() { return drips.get(drips.size() - 1); }

    public Guess guess(Spot.GroundCheck ground) {
        if (drips.size() < 3) return null;
        double[] p0 = drips.get(0);
        List<double[]> looks = new ArrayList<>();
        // the first drip is one block from the eye the server used, which can differ a little from yours
        double[] d = {p0[0] - eye[0], p0[1] - eye[1], p0[2] - eye[2]};
        double len = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
        if (Math.abs(len - 1) < 0.01) looks.add(new double[]{d[0] / len, d[1] / len, d[2] / len});
        looks.add(look);
        double[] rough = rough();
        double[] seen = lookFromCurve();
        if (seen != null) looks.add(seen);

        Spot best = null;
        double bestError = FITS;
        for (double[] l : looks) {
            double[] p1 = {p0[0] + 4 * l[0], p0[1] + 4 * l[1] + 3, p0[2] + 4 * l[2]};
            for (double[] end : ends(p0, p1)) {
                Spot mid = Spot.under(end[0], end[1], end[2]);
                for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) for (int dz = -2; dz <= 2; dz++) {
                    Spot s = new Spot(mid.x() + dx, mid.y() + dy, mid.z() + dz);
                    double e = error(p0, p1, s, bestError);
                    if (e < bestError) { bestError = e; best = s; }
                }
            }
            if (best != null) return new Guess(best, true);
        }
        if (rough == null || drips.size() < ROUGH_FROM) return null;
        return new Guess(nearestGood(rough, ground), false);
    }

    /** Every end point that puts the last drip on the curve and agrees with its own number of steps. */
    private List<double[]> ends(double[] p0, double[] p1) {
        List<double[]> out = new ArrayList<>();
        int i = drips.size() - 1;
        double before = Double.NaN;
        double from = Math.max(i, 1) + 1e-6, dn = 0.25;
        for (double n = from; n <= MAX_STEPS; n += dn) {
            double off = steps(p0, p1, endFor(p0, p1, i, n)) - n;
            if (before == before && (off <= 0) != (before <= 0)) {
                double lo = n - dn, hi = n;
                boolean loSide = before <= 0;
                for (int k = 0; k < 50; k++) {
                    double m = (lo + hi) / 2;
                    if ((steps(p0, p1, endFor(p0, p1, i, m)) - m <= 0) == loSide) lo = m; else hi = m;
                }
                out.add(endFor(p0, p1, i, (lo + hi) / 2));
            }
            before = off;
        }
        return out;
    }

    /** The end point if drip i is i/n of the way along. */
    private double[] endFor(double[] p0, double[] p1, int i, double n) {
        double t = i / n, u = 1 - t, a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, w = c + t * t * t;
        double[] p = drips.get(i);
        return new double[]{(p[0] - a * p0[0] - b * p1[0]) / w,
                (p[1] - a * p0[1] - b * p1[1] - 3 * c) / w,
                (p[2] - a * p0[2] - b * p1[2]) / w};
    }

    private static double[] point(double[] p0, double[] p1, double[] end, double t) {
        double u = 1 - t, a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, w = c + t * t * t;
        return new double[]{a * p0[0] + b * p1[0] + w * end[0],
                a * p0[1] + b * p1[1] + w * end[1] + 3 * c,
                a * p0[2] + b * p1[2] + w * end[2]};
    }

    /** How many drips the whole trail has. The server measures the curve in 19 straight pieces, up to t = 0.95. */
    static double steps(double[] p0, double[] p1, double[] end) {
        double length = 0;
        double[] a = p0;
        for (int i = 1; i <= CHORDS; i++) {
            double[] b = point(p0, p1, end, i * 0.05);
            length += distance(a, b);
            a = b;
        }
        return length / STEP;
    }

    /** The furthest any drip is from the curve to this block, or infinity once past the limit. */
    private double error(double[] p0, double[] p1, Spot s, double limit) {
        double[] end = {s.x() + 0.5, s.y() + 1, s.z() + 0.5};
        double n = steps(p0, p1, end), worst = 0;
        if (n < drips.size() - 1) return Double.POSITIVE_INFINITY;
        for (int i = 1; i < drips.size(); i++) {
            worst = Math.max(worst, distance(point(p0, p1, end, i / n), drips.get(i)));
            if (worst >= limit) return Double.POSITIVE_INFINITY;
        }
        return worst;
    }

    // ---- when your look isn't known well enough: fit a free cubic through the drips -----------------

    /** Coefficients of x(i), y(i), z(i) = c0 + c1 i + c2 i^2 + c3 i^3, least squares. Null with too few drips. */
    private double[][] fit() {
        int n = drips.size();
        if (n < 5) return null;
        double scale = n - 1; // keeps the numbers near 1, which least squares needs
        double[][] m = new double[4][7];
        for (int i = 0; i < n; i++) {
            double t = i / scale;
            double[] pow = {1, t, t * t, t * t * t};
            for (int r = 0; r < 4; r++) {
                for (int c = 0; c < 4; c++) m[r][c] += pow[r] * pow[c];
                for (int k = 0; k < 3; k++) m[r][4 + k] += pow[r] * drips.get(i)[k];
            }
        }
        for (int c = 0; c < 4; c++) {
            int p = c;
            for (int r = c + 1; r < 4; r++) if (Math.abs(m[r][c]) > Math.abs(m[p][c])) p = r;
            double[] swap = m[c]; m[c] = m[p]; m[p] = swap;
            if (Math.abs(m[c][c]) < 1e-12) return null;
            for (int r = 0; r < 4; r++) {
                if (r == c) continue;
                double f = m[r][c] / m[c][c];
                for (int k = c; k < 7; k++) m[r][k] -= f * m[c][k];
            }
        }
        double[][] out = new double[3][4];
        for (int k = 0; k < 3; k++) for (int c = 0; c < 4; c++) out[k][c] = m[c][4 + k] / m[c][c] / Math.pow(scale, c);
        return out;
    }

    /** Distance from the first to the second control point, from the direction the trail starts in. */
    private static double reach(double[] dir) { return 3 * dir[1] + Math.sqrt(9 * dir[1] * dir[1] + 7); }

    private static double[] startDirection(double[][] f) {
        double[] v = {f[0][1], f[1][1], f[2][1]};
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return l < 1e-9 ? null : new double[]{v[0] / l, v[1] / l, v[2] / l, l};
    }

    private double[] lookFromCurve() {
        double[][] f = fit();
        double[] v = f == null ? null : startDirection(f);
        if (v == null) return null;
        double r = reach(v);
        return new double[]{r * v[0] / 4, (r * v[1] - 3) / 4, r * v[2] / 4};
    }

    private double[] rough() {
        double[][] f = fit();
        double[] v = f == null ? null : startDirection(f);
        if (v == null) return null;
        double n = 3 * reach(v) / v[3];
        if (!(n > 1) || n > MAX_STEPS * 2) return null;
        double[] out = new double[3];
        for (int k = 0; k < 3; k++) out[k] = f[k][0] + n * (f[k][1] + n * (f[k][2] + n * f[k][3]));
        return out;
    }

    /** The closest block to this point a burrow can be in, or the block itself if there is none close by. */
    private static Spot nearestGood(double[] p, Spot.GroundCheck ground) {
        Spot mid = Spot.under(p[0], p[1], p[2]), best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -4; dy <= 4; dy++) for (int dz = -2; dz <= 2; dz++) {
            Spot s = new Spot(mid.x() + dx, mid.y() + dy, mid.z() + dz);
            double d = s.distance(p[0], p[1], p[2]);
            if (d < bestD && ground.at(s) == Spot.Ground.GOOD) { bestD = d; best = s; }
        }
        return best != null ? best : mid;
    }

    private static double distance(double[] a, double[] b) {
        double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2];
        return Math.sqrt(x * x + y * y + z * z);
    }
}
