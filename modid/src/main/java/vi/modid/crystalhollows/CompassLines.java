package vi.modid.crystalhollows;

/**
 * The maths of the Wishing Compass. Each use sends a short trail of particles from your eyes towards the target.
 * One trail gives a direction, and where the directions of two uses cross is the target. Plain Java.
 */
final class CompassLines {
    /** A trail is this many particles, each close to the one before. */
    static final int TRAIL = 25;
    private static final double STEP = 0.9, MAX_GAP = 5;
    /** Lines closer to parallel than this (about 0.6 degrees) cross somewhere too uncertain to use. */
    private static final double MIN_ANGLE = 1e-4;

    record Ray(double x, double y, double z, double dx, double dy, double dz) {}

    /** Collects the particles of one use. */
    static final class Trail {
        private final double x, y, z;
        private double lastX, lastY, lastZ, dx, dy, dz;
        private int count;

        Trail(double x, double y, double z) {
            this.x = lastX = x;
            this.y = lastY = y;
            this.z = lastZ = z;
        }

        /** Returns true once the trail is complete. Particles that do not continue it are left out. */
        boolean add(double px, double py, double pz) {
            if (dist(px - lastX, py - lastY, pz - lastZ) > STEP) return false;
            lastX = px; lastY = py; lastZ = pz;
            double vx = px - x, vy = py - y, vz = pz - z, len = dist(vx, vy, vz);
            if (len > 1e-6) { dx += vx / len; dy += vy / len; dz += vz / len; }
            return ++count >= TRAIL;
        }

        int count() { return count; }

        /** The average direction, or null if there was nothing to average. */
        Ray ray() {
            double len = dist(dx, dy, dz);
            return len < 1e-6 ? null : new Ray(x, y, z, dx / len, dy / len, dz / len);
        }
    }

    private CompassLines() {}

    /** Where the two lines meet (the middle of their closest points) as {x, y, z}, or null if they do not. */
    static double[] cross(Ray a, Ray b) {
        double wx = a.x - b.x, wy = a.y - b.y, wz = a.z - b.z;
        double ab = a.dx * b.dx + a.dy * b.dy + a.dz * b.dz;
        double aw = a.dx * wx + a.dy * wy + a.dz * wz;
        double bw = b.dx * wx + b.dy * wy + b.dz * wz;
        double angle = 1 - ab * ab;
        if (angle < MIN_ANGLE) return null;
        double s = (ab * bw - aw) / angle, t = (bw - ab * aw) / angle;
        if (s < 0 || t < 0) return null; // behind you: the compass never points away from its target
        double ax = a.x + a.dx * s, ay = a.y + a.dy * s, az = a.z + a.dz * s;
        double bx = b.x + b.dx * t, by = b.y + b.dy * t, bz = b.z + b.dz * t;
        if (dist(ax - bx, ay - by, az - bz) > MAX_GAP) return null;
        return new double[]{(ax + bx) / 2, (ay + by) / 2, (az + bz) / 2};
    }

    private static double dist(double x, double y, double z) { return Math.sqrt(x * x + y * y + z * z); }
}
