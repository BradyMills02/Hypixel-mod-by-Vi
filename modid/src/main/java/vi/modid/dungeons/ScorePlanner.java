package vi.modid.dungeons;

import vi.modid.dungeons.DungeonMapScanner.Layout;
import vi.modid.dungeons.DungeonMapScanner.Room;
import vi.modid.dungeons.DungeonMapScanner.Type;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * S+ planner: how many more rooms the party must clear for 300 score, and (once the whole map is visible) which
 * rooms can be left. Plain Java so it can be tested on its own. Uses the same score estimate as the Run Info panel:
 *   Skill   = 20 + 80 x cleared - 10 per failed/unfinished puzzle - 2 per death   (20..100)
 *   Explore = 60 x cleared + 40 x min(1, secrets / secrets needed)                (0..100)
 *   Speed   = 100 (assumed), Bonus = crypts (max 5) + Mimic + Paul
 * "cleared" is rooms cleared / rooms in the dungeon (Hypixel's sidebar "Cleared: N%"), with blood and boss counted ahead.
 *   Bonus also has +1 for a Prince and +1 for a Bat.
 */
public final class ScorePlanner {
    private ScorePlanner() {}

    public static final class Input {
        public Layout layout;
        /** Rooms in the dungeon (-1 = work it out from the map). */
        public int totalRooms = -1;
        /** Rooms cleared so far (-1 = count ticks on the map). */
        public int clearedRooms = -1;
        public double secretsPct, secretsNeededPct = 100;
        public boolean assumeSecretsDone = true;
        public int puzzlePenalty; // failed + not yet done puzzles (each -10)
        public int deaths;
        public int bonus;
        /** Rooms that count for score though not completed yet (blood and boss). */
        public int roomsAhead;
        /** Rooms that count but are not drawn on the map (the boss room). */
        public int offMapRooms;
    }

    public static final class Plan {
        public int totalRooms, clearedRooms;
        /** Rooms to clear for 300, counting the ones already cleared. -1 = 300 can't be reached by rooms alone. */
        public int roomsForSPlus = -1;
        public int moreNeeded = -1;
        /** Room ids that can be skipped (only filled once the whole map is visible). */
        public final Set<Integer> skippable = new HashSet<>();
        public boolean mapComplete;
        public int scoreIfAllCleared;
    }

    public static int score(double cleared, Input in) {
        int skill = (int) Math.floor(20 + 80 * cleared) - 10 * in.puzzlePenalty - 2 * in.deaths;
        skill = Math.max(20, Math.min(100, skill));
        double sec = in.assumeSecretsDone ? 1 : Math.min(1, Math.max(0, in.secretsPct) / Math.max(1, in.secretsNeededPct));
        int explore = (int) Math.floor(60 * cleared) + (int) Math.floor(40 * sec);
        explore = Math.max(0, Math.min(100, explore));
        return skill + explore + 100 + in.bonus;
    }

    public static Plan plan(Input in) {
        Plan p = new Plan();
        Layout lay = in.layout;
        p.mapComplete = lay != null && lay.fullyDiscovered();
        int mapRooms = 0, mapCleared = 0;
        if (lay != null) for (Room r : lay.rooms) {
            mapRooms++;
            if (r.done() || r.type == Type.ENTRANCE) mapCleared++;
        }
        p.totalRooms = in.totalRooms > 0 ? in.totalRooms : (p.mapComplete ? mapRooms + in.offMapRooms : -1);
        p.clearedRooms = in.clearedRooms >= 0 ? in.clearedRooms : mapCleared;
        if (p.totalRooms <= 0) return p;
        p.scoreIfAllCleared = score(1, in);
        for (int n = 0; n <= p.totalRooms; n++) {
            if (score(Math.min(1.0, (double) (n + in.roomsAhead) / p.totalRooms), in) >= 300) { p.roomsForSPlus = n; break; }
        }
        if (p.roomsForSPlus < 0) return p;
        p.moreNeeded = Math.max(0, p.roomsForSPlus - p.clearedRooms);
        if (!p.mapComplete) return p;

        // how many unfinished rooms can be left
        int unfinished = 0;
        for (Room r : lay.rooms)
            if (!r.done() && r.type != Type.ENTRANCE && !(in.roomsAhead > 0 && r.type == Type.BLOOD)) unfinished++;
        int canSkip = unfinished - p.moreNeeded;
        if (canSkip <= 0) return p;

        // prune dead ends first (rooms you'd walk into and back out of), farthest from the entrance first
        List<Set<Integer>> adj = doorGraph(lay);
        int[] dist = distances(lay, adj);
        Set<Integer> removed = new HashSet<>();
        while (canSkip > 0) {
            Room pick = null;
            for (Room r : lay.rooms) {
                if (removed.contains(r.id) || r.done() || !r.needsClearing() || r.type == Type.UNOPENED) continue;
                if (!stillConnected(lay, adj, removed, r.id)) continue; // something else is reached through it
                if (pick == null || dist[r.id] > dist[pick.id]
                        || (dist[r.id] == dist[pick.id] && r.cells.size() > pick.cells.size())) pick = r;
            }
            if (pick == null) break;
            removed.add(pick.id);
            p.skippable.add(pick.id);
            canSkip--;
        }
        return p;
    }

    /** True if, without room `without` (and the rooms already skipped), every other room can still be reached. */
    static boolean stillConnected(Layout lay, List<Set<Integer>> adj, Set<Integer> removed, int without) {
        Room ent = lay.entrance();
        if (ent == null) return true;
        boolean[] seen = new boolean[lay.rooms.size()];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        seen[ent.id] = true;
        q.add(ent.id);
        while (!q.isEmpty()) {
            int cur = q.poll();
            for (int n : adj.get(cur)) {
                if (seen[n] || n == without || removed.contains(n)) continue;
                seen[n] = true;
                q.add(n);
            }
        }
        for (Room r : lay.rooms) {
            if (r.id == without || removed.contains(r.id)) continue;
            if (!seen[r.id] && !adj.get(r.id).isEmpty()) return false;
        }
        return true;
    }

    /** Rooms joined by a door on the map. */
    static List<Set<Integer>> doorGraph(Layout lay) {
        List<Set<Integer>> adj = new ArrayList<>();
        for (int i = 0; i < lay.rooms.size(); i++) adj.add(new HashSet<>());
        for (int c = 0; c < lay.cols; c++) for (int r = 0; r < lay.rows; r++) {
            Room a = lay.roomAt(c, r);
            if (a == null) continue;
            Room right = lay.roomAt(c + 1, r), down = lay.roomAt(c, r + 1);
            if (right != null && right != a && lay.doorRight[c][r] != 0) { adj.get(a.id).add(right.id); adj.get(right.id).add(a.id); }
            if (down != null && down != a && lay.doorDown[c][r] != 0) { adj.get(a.id).add(down.id); adj.get(down.id).add(a.id); }
        }
        return adj;
    }

    static int[] distances(Layout lay, List<Set<Integer>> adj) {
        int[] d = new int[lay.rooms.size()];
        java.util.Arrays.fill(d, 0);
        Room ent = lay.entrance();
        if (ent == null) return d;
        java.util.Arrays.fill(d, -1);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        d[ent.id] = 0;
        q.add(ent.id);
        while (!q.isEmpty()) {
            int cur = q.poll();
            List<Integer> next = new ArrayList<>(adj.get(cur));
            next.sort(Comparator.naturalOrder());
            for (int n : next) if (d[n] < 0) { d[n] = d[cur] + 1; q.add(n); }
        }
        for (int i = 0; i < d.length; i++) if (d[i] < 0) d[i] = 0;
        return d;
    }
}
