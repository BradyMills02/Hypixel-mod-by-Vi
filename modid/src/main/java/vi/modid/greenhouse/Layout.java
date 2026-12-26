package vi.modid.greenhouse;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A plan for one greenhouse: what stands in which of its 10 x 10 slots, and which slots stay empty for a mutation to
 * grow in. x goes east and z goes south, as in the world.
 */
public final class Layout {
    public static final int SIZE = 10;
    private static final String CODE = "VIGH1:";
    private static final int MAX_CODE = 20_000;

    /** One plant, or with {@code grows} a spot kept free for that mutation. x and z are its north west slot. */
    public static final class Piece {
        public String id;
        public int x, z;
        public boolean grows;

        public Piece() {}

        public Piece(String id, int x, int z, boolean grows) {
            this.id = id;
            this.x = x;
            this.z = z;
            this.grows = grows;
        }

        public Plant plant() { return Plants.get(id); }

        public boolean covers(int cx, int cz) {
            int s = plant().size();
            return cx >= x && cx < x + s && cz >= z && cz < z + s;
        }
    }

    public String name = "Layout";
    public List<Piece> pieces = new ArrayList<>();
    /** For a greenhouse with every slot unlocked, whatever slots are marked as locked. */
    public boolean allSlots;

    public Layout() {}

    public Layout(String name) { this.name = name; }

    public Layout copy() {
        Layout l = new Layout(name);
        l.allSlots = allSlots;
        for (Piece p : pieces) l.pieces.add(new Piece(p.id, p.x, p.z, p.grows));
        return l;
    }

    public static boolean inside(int x, int z) { return x >= 0 && z >= 0 && x < SIZE && z < SIZE; }

    public Piece at(int x, int z) {
        for (Piece p : pieces) if (p.covers(x, z)) return p;
        return null;
    }

    /** What covers each slot, by z * SIZE + x. */
    public Piece[] cells() {
        Piece[] c = new Piece[SIZE * SIZE];
        for (Piece p : pieces) {
            int s = p.plant().size();
            for (int dz = 0; dz < s; dz++) for (int dx = 0; dx < s; dx++) c[(p.z + dz) * SIZE + p.x + dx] = p;
        }
        return c;
    }

    /** Puts it there, taking away whatever was in the way. Big plants are moved in from the edge. */
    public Piece put(String id, int x, int z, boolean grows) {
        int s = Plants.get(id).size();
        int px = Math.max(0, Math.min(SIZE - s, x)), pz = Math.max(0, Math.min(SIZE - s, z));
        for (int dz = 0; dz < s; dz++) for (int dx = 0; dx < s; dx++) remove(px + dx, pz + dz);
        Piece p = new Piece(id, px, pz, grows);
        pieces.add(p);
        return p;
    }

    public void remove(int x, int z) { pieces.removeIf(p -> p.covers(x, z)); }

    /** A quarter turn to the right. */
    public void turn() {
        for (Piece p : pieces) {
            int nx = SIZE - p.z - p.plant().size(), nz = p.x;
            p.x = nx;
            p.z = nz;
        }
    }

    /** How many of each plant have to be placed. Spots that grow by themselves are left out. */
    public Map<String, Integer> plants() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Piece p : pieces) if (!p.grows) m.merge(p.id, 1, Integer::sum);
        return m;
    }

    /** How many spots are kept free for each mutation. */
    public Map<String, Integer> growing() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Piece p : pieces) if (p.grows) m.merge(p.id, 1, Integer::sum);
        return m;
    }

    /** How many slots need each kind of ground. */
    public Map<String, Integer> grounds() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Piece p : pieces) m.merge(p.plant().ground(), p.plant().size() * p.plant().size(), Integer::sum);
        return m;
    }

    // ------------------------------------------------------------ share codes

    public String code() {
        StringBuilder s = new StringBuilder(name.replace('\n', ' '));
        for (Piece p : pieces) s.append('\n').append(p.grows ? "+" : "").append(p.id).append(' ').append(p.x).append(' ').append(p.z);
        return CODE + Base64.getUrlEncoder().withoutPadding().encodeToString(s.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** The layout in a share code, or null if it isn't one. Anything that doesn't fit is left out. */
    public static Layout fromCode(String text) {
        if (text == null) return null;
        String t = text.strip();
        if (!t.startsWith(CODE) || t.length() > MAX_CODE) return null;
        String[] lines;
        try {
            lines = new String(Base64.getUrlDecoder().decode(t.substring(CODE.length())), StandardCharsets.UTF_8).split("\n");
        } catch (IllegalArgumentException e) {
            return null;
        }
        Layout l = new Layout(cleanName(lines[0]));
        for (int i = 1; i < lines.length; i++) {
            String[] w = lines[i].split(" ");
            if (w.length != 3) continue;
            boolean grows = w[0].startsWith("+");
            try {
                l.pieces.add(new Piece(grows ? w[0].substring(1) : w[0], Integer.parseInt(w[1]), Integer.parseInt(w[2]), grows));
            } catch (NumberFormatException ignored) {}
        }
        l.tidy();
        return l;
    }

    public static String cleanName(String s) {
        String n = s == null ? "" : s.replaceAll("[\\p{Cntrl}§]", "").strip();
        if (n.length() > 24) n = n.substring(0, 24).strip();
        return n.isEmpty() ? "Layout" : n;
    }

    /** Drops anything unknown, outside the greenhouse or on top of something else, after reading a file or a code. */
    public void tidy() {
        name = cleanName(name);
        List<Piece> good = new ArrayList<>();
        boolean[] used = new boolean[SIZE * SIZE];
        if (pieces == null) pieces = List.of();
        next:
        for (Piece p : pieces) {
            if (p == null || p.id == null || p.plant() == null || p.grows && !p.plant().mutation()) continue;
            int s = p.plant().size();
            if (p.x < 0 || p.z < 0 || p.x + s > SIZE || p.z + s > SIZE) continue;
            for (int dz = 0; dz < s; dz++) for (int dx = 0; dx < s; dx++) if (used[(p.z + dz) * SIZE + p.x + dx]) continue next;
            for (int dz = 0; dz < s; dz++) for (int dx = 0; dx < s; dx++) used[(p.z + dz) * SIZE + p.x + dx] = true;
            good.add(p);
        }
        pieces = good;
    }
}
