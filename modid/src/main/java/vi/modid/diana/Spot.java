package vi.modid.diana;

/** A block position. Own type so the burrow maths has no Minecraft classes in it and can be tested on its own. */
public record Spot(int x, int y, int z) {
    /** Whether a burrow can be here: grass with air above. UNKNOWN while that part of the Hub isn't loaded. */
    public enum Ground { GOOD, UNKNOWN, BAD }

    public interface GroundCheck { Ground at(Spot s); }

    /** The block a particle floating on top of a burrow belongs to. */
    public static Spot under(double x, double y, double z) {
        return new Spot((int) Math.floor(x), (int) Math.floor(y - 0.5), (int) Math.floor(z));
    }

    public double distance(double px, double py, double pz) {
        double dx = x + 0.5 - px, dy = y + 1 - py, dz = z + 0.5 - pz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public double distance(Spot o) { return distance(o.x + 0.5, o.y + 1, o.z + 0.5); }
}
