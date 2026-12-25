package vi.modid.diana;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The dust arrow that appears over a burrow you dug, pointing at the next one of the chain.
 *
 * Its shaft is 20 specks, 0.1 apart, starting 1 block above the burrow's block. It points exactly from the middle of that
 * block to the middle of the next burrow's block, so the next burrow is a block whose middle is right on that line.
 * The colour tells roughly how far: green is close, yellow further, red furthest.
 */
public final class BurrowArrow {
    /** Block distances an arrow colour stands for. */
    public enum Reach {
        CLOSE(0, 118), MEDIUM(112, 283), FAR(281, 601);
        final double from, to;
        Reach(double from, double to) { this.from = from; this.to = to; }

        /** From the red, green and blue the server sends with the dust, or null if this isn't an arrow colour. */
        public static Reach of(float r, float g, float b) {
            if (b != 0) return null;
            if (r == 0 && g == 128) return CLOSE;
            if (r == 255 && g == 255) return MEDIUM;
            return r == 255 && g == 0 ? FAR : null;
        }
    }

    private static final int SHAFT = 20;
    private static final double GAP = 0.1, LENGTH = GAP * (SHAFT - 1), LOOSE = 0.005;
    /** How far off the line a block's middle may be, per block of distance. */
    private static final double OFF_LINE = 1e-5;
    /** Where burrows can be in the Hub. */
    private static final int MIN_X = -282, MAX_X = 204, MIN_Y = 70, MAX_Y = 101, MIN_Z = -207, MAX_Z = 193;

    private record Speck(double x, double y, double z) {}

    private final Spot origin;
    private final Set<Speck> specks = new LinkedHashSet<>();
    private double[] direction;

    public BurrowArrow(Spot origin) { this.origin = origin; }

    public Spot origin() { return origin; }

    public boolean complete() { return direction != null; }

    /** Adds a speck if it can belong to this arrow. Returns true when that makes the arrow complete. */
    public boolean add(double x, double y, double z) {
        if (direction != null) return false;
        double dx = x - sx(), dy = y - sy(), dz = z - sz();
        if (dx * dx + dy * dy + dz * dz > (LENGTH + LOOSE) * (LENGTH + LOOSE)) return false;
        if (!specks.add(new Speck(x, y, z)) || specks.size() < SHAFT) return false;
        for (Speck tip : specks) {
            double[] d = {tip.x - sx(), tip.y - sy(), tip.z - sz()};
            double l = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
            if (Math.abs(l - LENGTH) > LOOSE) continue;
            for (int k = 0; k < 3; k++) d[k] /= l;
            if (isShaft(d)) { direction = d; return true; }
        }
        return false;
    }

    private boolean isShaft(double[] d) {
        for (int i = 0; i < SHAFT; i++) {
            double x = sx() + d[0] * GAP * i, y = sy() + d[1] * GAP * i, z = sz() + d[2] * GAP * i;
            boolean found = false;
            for (Speck s : specks) {
                double ex = s.x - x, ey = s.y - y, ez = s.z - z;
                if (ex * ex + ey * ey + ez * ez <= LOOSE * LOOSE) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    private double sx() { return origin.x() + 0.5; }
    private double sy() { return origin.y() + 2; }
    private double sz() { return origin.z() + 0.5; }

    /** The blocks this arrow can point at, most likely first. Blocks that had a burrow before win. Empty if none fits. */
    public List<Spot> targets(Reach reach, Spot.GroundCheck ground, Predicate<Spot> known) {
        record Hit(Spot spot, boolean known, long off, boolean sure, double distance) {}
        List<Hit> hits = new ArrayList<>();
        if (direction == null) return List.of();
        int main = 0;
        for (int k = 1; k < 3; k++) if (Math.abs(direction[k]) > Math.abs(direction[main])) main = k;
        for (int i = 1; ; i++) {
            double far = i / Math.abs(direction[main]);
            if (far > reach.to + 1) break;
            // the way to the other block is a whole number of blocks on every axis
            double x = direction[0] * far, y = direction[1] * far, z = direction[2] * far;
            long rx = Math.round(x), ry = Math.round(y), rz = Math.round(z);
            double distance = Math.sqrt(rx * rx + ry * ry + rz * rz);
            if (distance < reach.from || distance >= reach.to) continue;
            double along = rx * direction[0] + ry * direction[1] + rz * direction[2];
            double off = Math.sqrt(Math.max(0, sq(rx - along * direction[0]) + sq(ry - along * direction[1]) + sq(rz - along * direction[2]))) / distance;
            if (off > OFF_LINE) continue;
            Spot s = new Spot(origin.x() + (int) rx, origin.y() + (int) ry, origin.z() + (int) rz);
            if (!inHub(s)) continue;
            Spot.Ground g = ground.at(s);
            if (g != Spot.Ground.BAD) hits.add(new Hit(s, known.test(s), Math.round(off * 1e6), g == Spot.Ground.GOOD, distance));
        }
        hits.sort(Comparator.comparing((Hit h) -> !h.known()).thenComparingLong(Hit::off).thenComparing(h -> !h.sure()).thenComparingDouble(Hit::distance));
        return hits.stream().map(Hit::spot).toList();
    }

    public static boolean inHub(Spot s) {
        return s.x() >= MIN_X && s.x() <= MAX_X && s.y() >= MIN_Y - 1 && s.y() <= MAX_Y && s.z() >= MIN_Z && s.z() <= MAX_Z;
    }

    private static double sq(double v) { return v * v; }
}
