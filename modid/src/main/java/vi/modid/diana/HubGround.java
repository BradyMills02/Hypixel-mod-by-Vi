package vi.modid.diana;

import java.util.BitSet;

/**
 * Remembers which blocks of the Hub a burrow can be in, for the parts that were loaded at some point since the game
 * started. The game only loads what is near you, and every Hub is the same map. Plain Java.
 */
public final class HubGround {
    public static final int MIN_CX = BurrowArrow.MIN_X >> 4, MAX_CX = BurrowArrow.MAX_X >> 4,
            MIN_CZ = BurrowArrow.MIN_Z >> 4, MAX_CZ = BurrowArrow.MAX_Z >> 4;
    public static final int MIN_Y = BurrowArrow.MIN_Y - 1, MAX_Y = BurrowArrow.MAX_Y;
    private static final int LONG = (MAX_CZ - MIN_CZ + 1) * 16;

    private final BitSet good = new BitSet(), overgrown = new BitSet(), chunks = new BitSet();

    /** Takes over one chunk as it is now. */
    public void read(int cx, int cz, Spot.GroundCheck ground) {
        for (int x = cx * 16; x < cx * 16 + 16; x++) for (int z = cz * 16; z < cz * 16 + 16; z++) for (int y = MIN_Y; y <= MAX_Y; y++) {
            Spot.Ground g = ground.at(new Spot(x, y, z));
            int i = index(x, y, z);
            good.set(i, g == Spot.Ground.GOOD);
            overgrown.set(i, g == Spot.Ground.OVERGROWN);
        }
        chunks.set(chunk(cx, cz));
    }

    /** UNKNOWN for a part that was never loaded. */
    public Spot.Ground at(Spot s) {
        int cx = s.x() >> 4, cz = s.z() >> 4;
        if (cx < MIN_CX || cx > MAX_CX || cz < MIN_CZ || cz > MAX_CZ || s.y() < MIN_Y || s.y() > MAX_Y) return Spot.Ground.UNKNOWN;
        if (!chunks.get(chunk(cx, cz))) return Spot.Ground.UNKNOWN;
        int i = index(s.x(), s.y(), s.z());
        return good.get(i) ? Spot.Ground.GOOD : overgrown.get(i) ? Spot.Ground.OVERGROWN : Spot.Ground.BAD;
    }

    public static int chunk(int cx, int cz) { return (cx - MIN_CX) * (MAX_CZ - MIN_CZ + 1) + cz - MIN_CZ; }

    private static int index(int x, int y, int z) {
        return ((x - MIN_CX * 16) * LONG + z - MIN_CZ * 16) * (MAX_Y - MIN_Y + 1) + y - MIN_Y;
    }
}
