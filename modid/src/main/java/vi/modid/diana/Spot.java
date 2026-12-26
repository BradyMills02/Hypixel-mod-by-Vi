package vi.modid.diana;

/** A block position. Own type so the burrow maths has no Minecraft classes in it and can be tested on its own. */
public record Spot(int x, int y, int z) {
    /**
     * Whether a burrow can be here. GOOD: grass with air above. OVERGROWN: grass with a plant, leaves or a fence above,
     * less likely but possible. UNKNOWN while that part of the Hub isn't loaded. BAD: anything else, such as air.
     */
    public enum Ground {
        GOOD, OVERGROWN, UNKNOWN, BAD;
        /** Loaded, and a burrow can be there. */
        public boolean fits() { return this == GOOD || this == OVERGROWN; }
    }

    public interface GroundCheck { Ground at(Spot s); }

    /** The block a particle floating on top of a burrow belongs to. */
    public static Spot under(double x, double y, double z) {
        return new Spot((int) Math.floor(x), (int) Math.floor(y - 0.5), (int) Math.floor(z));
    }

    /** The closest block to this point that a burrow can be in, at most 2 blocks to the side and 4 up or down, or null. */
    static Spot nearest(double x, double y, double z, GroundCheck ground) {
        Spot mid = under(x, y, z), best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -4; dy <= 4; dy++) for (int dz = -2; dz <= 2; dz++) {
            Spot s = new Spot(mid.x + dx, mid.y + dy, mid.z + dz);
            Ground g = ground.at(s);
            double d = s.distance(x, y, z) + (g == Ground.OVERGROWN ? 1 : 0);
            if (d < bestD && g.fits()) { bestD = d; best = s; }
        }
        return best;
    }

    public double distance(double px, double py, double pz) {
        double dx = x + 0.5 - px, dy = y + 1 - py, dz = z + 0.5 - pz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public double distance(Spot o) { return distance(o.x + 0.5, o.y + 1, o.z + 0.5); }
}
