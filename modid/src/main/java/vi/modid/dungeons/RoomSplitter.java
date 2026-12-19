package vi.modid.dungeons;

import vi.modid.dungeons.DungeonMapScanner.Layout;
import vi.modid.dungeons.DungeonMapScanner.Room;
import vi.modid.dungeons.DungeonMapScanner.Type;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out who should take which room. Plain Java so it can be tested on its own.
 *
 * The usual public-party split:
 *  - clearers (Archer, Berserk, Mage) each take one side of the map, so nobody walks into a room someone else is on;
 *  - supports (Healer, Tank) take the puzzles;
 *  - the Mage is marked on the Blood room (they usually camp it).
 * Sides are slices around the entrance with about the same number of rooms left to clear. Which player gets which
 * slice follows where they already are, and once someone has a room it stays theirs unless the balance gets bad,
 * so the colours don't jump around as more of the map opens up. Cleared rooms keep the colour they had.
 */
public final class RoomSplitter {
    private RoomSplitter() {}

    public static final class Player {
        public final String name, cls;
        public final boolean dead;
        /** Position on the room grid (col, row as decimals), NaN if not known. */
        public final double col, row;
        public Player(String name, String cls, boolean dead, double col, double row) {
            this.name = name; this.cls = cls; this.dead = dead; this.col = col; this.row = row;
        }
        boolean clearer() { return cls.equals("Archer") || cls.equals("Berserk") || cls.equals("Mage"); }
        boolean support() { return cls.equals("Healer") || cls.equals("Tank"); }
    }

    /** Remembers owners between scans (room key -> player name). Clear it when a new run starts. */
    public static final class Memory {
        final Map<Integer, String> owner = new HashMap<>();
        public void clear() { owner.clear(); }
    }

    /**
     * @param everyoneClears true: puzzles are just rooms and every class gets a side.
     * @param skip rooms the S+ planner says can be left (nobody gets them).
     * @return room id -> player name. Rooms without an owner (entrance, fairy, nobody fits) are left out.
     */
    public static Map<Integer, String> split(Layout lay, List<Player> party, boolean everyoneClears, Memory mem,
                                            java.util.Set<Integer> skip) {
        Map<Integer, String> out = new HashMap<>();
        if (lay == null || party.isEmpty()) return out;
        Room ent = lay.entrance();
        double ec = ent == null ? (lay.cols - 1) / 2.0 : ent.centerCol();
        double er = ent == null ? (lay.rows - 1) / 2.0 : ent.centerRow();

        List<Player> alive = new ArrayList<>();
        for (Player p : party) if (!p.dead && !p.cls.isEmpty()) alive.add(p);
        if (alive.isEmpty()) return out;
        List<Player> clearers = new ArrayList<>(), supports = new ArrayList<>();
        for (Player p : alive) {
            if (!everyoneClears && p.support()) supports.add(p);
            else if (everyoneClears || p.clearer()) clearers.add(p);
        }
        if (clearers.isEmpty()) { clearers.addAll(supports); supports.clear(); }
        clearers.sort(Comparator.comparingInt(p -> classOrder(p.cls)));
        supports.sort(Comparator.comparingInt(p -> classOrder(p.cls)));

        // finished rooms keep whoever had them
        for (Room r : lay.rooms) {
            String prev = mem.owner.get(r.key());
            if (r.done() && prev != null) out.put(r.id, prev);
        }

        // blood: the Mage camps it
        for (Room r : lay.rooms) if (r.type == Type.BLOOD) {
            for (Player p : alive) if (p.cls.equals("Mage")) { out.put(r.id, p.name); break; }
        }

        List<Room> pool = new ArrayList<>(), puzzles = new ArrayList<>();
        for (Room r : lay.rooms) {
            if (r.done() || skip.contains(r.id)) continue;
            if (r.type == Type.PUZZLE && !supports.isEmpty()) puzzles.add(r);
            else if (r.needsClearing() || r.type == Type.PUZZLE) pool.add(r);
        }

        // puzzles: supports take turns, nearest-by-angle first so each gets a side too
        puzzles.sort(Comparator.comparingDouble(r -> angle(r, ec, er)));
        for (int i = 0; i < puzzles.size(); i++) {
            Room r = puzzles.get(i);
            String prev = mem.owner.get(r.key());
            String who = supports.get(i % supports.size()).name;
            for (Player s : supports) if (s.name.equals(prev)) who = prev;
            out.put(r.id, who);
        }

        // rooms to clear: slices around the entrance
        if (!pool.isEmpty()) {
            List<List<Room>> slices = slices(pool, clearers.size(), ec, er);
            int[] best = bestOrder(slices, clearers, mem);
            for (int i = 0; i < slices.size(); i++)
                for (Room r : slices.get(i)) out.put(r.id, clearers.get(best[i]).name);
        }

        for (Room r : lay.rooms) if (out.containsKey(r.id)) mem.owner.put(r.key(), out.get(r.id));
        return out;
    }

    static int classOrder(String cls) {
        return switch (cls) {
            case "Archer" -> 0; case "Berserk" -> 1; case "Mage" -> 2; case "Healer" -> 3; case "Tank" -> 4; default -> 5;
        };
    }

    static double angle(Room r, double ec, double er) {
        return Math.atan2(r.centerRow() - er, r.centerCol() - ec);
    }

    /** Sorts rooms by angle round the entrance, starts at the widest empty angle, and cuts into k runs of similar size. */
    static List<List<Room>> slices(List<Room> pool, int k, double ec, double er) {
        List<Room> sorted = new ArrayList<>(pool);
        sorted.sort(Comparator.comparingDouble((Room r) -> angle(r, ec, er)).thenComparingInt(Room::key));
        int n = sorted.size();
        // rotate so the list starts after the biggest angular gap (slices then don't wrap across the map)
        int startAt = 0;
        double bigGap = -1;
        for (int i = 0; i < n; i++) {
            double a = angle(sorted.get(i), ec, er);
            double prev = angle(sorted.get((i - 1 + n) % n), ec, er);
            double gap = a - prev;
            if (gap < -1e-9) gap += Math.PI * 2;
            if (n == 1) gap = 0;
            if (gap > bigGap) { bigGap = gap; startAt = i; }
        }
        List<Room> ring = new ArrayList<>(n);
        for (int i = 0; i < n; i++) ring.add(sorted.get((startAt + i) % n));

        int total = 0;
        for (Room r : ring) total += r.cells.size();
        k = Math.max(1, Math.min(k, n));
        List<List<Room>> out = new ArrayList<>();
        for (int i = 0; i < k; i++) out.add(new ArrayList<>());
        int done = 0, idx = 0;
        for (int s = 0; s < k; s++) {
            double target = (double) total * (s + 1) / k;
            List<Room> slice = out.get(s);
            while (idx < n) {
                Room r = ring.get(idx);
                int left = n - idx, slicesLeft = k - s - 1;
                if (!slice.isEmpty() && left <= slicesLeft) break; // keep at least one room for each later slice
                if (!slice.isEmpty() && s < k - 1 && done + r.cells.size() / 2.0 > target) break;
                slice.add(r);
                done += r.cells.size();
                idx++;
            }
        }
        out.removeIf(List::isEmpty);
        return out;
    }

    /** Tries every way of handing slices to clearers (at most 5! ways) and keeps the cheapest. */
    static int[] bestOrder(List<List<Room>> slices, List<Player> clearers, Memory mem) {
        int k = slices.size(), m = clearers.size();
        int[] perm = new int[k], best = new int[k];
        double[] bestCost = {Double.MAX_VALUE};
        boolean[] used = new boolean[m];
        permute(0, perm, used, slices, clearers, mem, best, bestCost);
        return best;
    }

    private static void permute(int i, int[] perm, boolean[] used, List<List<Room>> slices, List<Player> clearers,
                                Memory mem, int[] best, double[] bestCost) {
        if (i == perm.length) {
            double c = 0;
            for (int s = 0; s < perm.length; s++) c += cost(slices.get(s), clearers.get(perm[s]), mem);
            if (c < bestCost[0] - 1e-9) { bestCost[0] = c; System.arraycopy(perm, 0, best, 0, perm.length); }
            return;
        }
        for (int p = 0; p < clearers.size(); p++) {
            if (used[p]) continue;
            used[p] = true; perm[i] = p;
            permute(i + 1, perm, used, slices, clearers, mem, best, bestCost);
            used[p] = false;
        }
    }

    /** Distance from the player to the slice, plus a big cost for every room taken off someone who had it. */
    static double cost(List<Room> slice, Player p, Memory mem) {
        double c = 0;
        if (!Double.isNaN(p.col)) {
            double near = Double.MAX_VALUE;
            for (Room r : slice) near = Math.min(near, Math.hypot(r.centerCol() - p.col, r.centerRow() - p.row));
            c += near;
        }
        for (Room r : slice) {
            String prev = mem.owner.get(r.key());
            if (prev != null && !prev.equals(p.name)) c += 3;
        }
        return c;
    }
}
