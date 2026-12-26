package vi.modid.greenhouse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;

import static vi.modid.greenhouse.Layout.SIZE;

/**
 * Looks for the layout with the most spots for one mutation in the slots that are unlocked. It keeps changing a layout
 * at random, keeps what helps, and accepts what hurts less and less often (simulated annealing).
 */
public final class LayoutSuggester {
    private static final int CELLS = SIZE * SIZE;

    /** Points for a spot that is nearly done, and how freely it changes things at the start and at the end. */
    private static final double PARTIAL = 0.35, HOT = 3, COLD = 0.15;

    private final Plant target;
    private final boolean[] open;
    private final RandomGenerator random;
    private final Plant[] kinds; // 0 = the mutation itself, then its ingredients
    private final int[] need;
    private final int needed;

    // the layout being changed: which kind stands with its corner here (-1 none), and which corner covers a slot (-1 none)
    private final int[] kindAt = new int[CELLS], owner = new int[CELLS];

    private LayoutSuggester(Plant target, boolean[] open, long seed) {
        this.target = target;
        this.open = open;
        random = new java.util.SplittableRandom(seed);
        List<Plant> k = new ArrayList<>();
        k.add(target);
        for (String id : target.needs().keySet()) k.add(Plants.get(id));
        kinds = k.toArray(new Plant[0]);
        need = new int[kinds.length];
        for (int i = 1; i < kinds.length; i++) need[i] = target.needs().get(kinds[i].id());
        needed = target.needs().values().stream().mapToInt(Integer::intValue).sum();
    }

    /**
     * The best layout found, or null if the mutation doesn't grow from its neighbours or not even one spot fits.
     *
     * @param open  the unlocked slots, by z * SIZE + x
     * @param tries how many changes to try; 300,000 takes about a third of a second
     */
    public static Layout suggest(Plant target, boolean[] open, int tries, long seed, BooleanSupplier stop) {
        if (!target.sprouts()) return null;
        LayoutSuggester s = new LayoutSuggester(target, open, seed);
        int[] best = null;
        double bestScore = 0;
        // a recipe that fills every slot around the spot leaves only a few ways to fit, so those start from a grid of spots
        boolean full = !target.alone() && target.needs().values().stream().mapToInt(Integer::intValue).sum() >= target.ring();
        int runs = full ? 6 : 3;
        for (int run = 0; run < runs && !stop.getAsBoolean(); run++) {
            Arrays.fill(s.kindAt, -1);
            Arrays.fill(s.owner, -1);
            if (full && run > 0) s.grid();
            int[] found = s.run(tries / runs, stop);
            double score = s.finished(found);
            if (score > bestScore) {
                bestScore = score;
                best = found;
            }
        }
        return best == null ? null : s.layout(best);
    }

    /** Spots in rows with one slot between them, starting one slot from a random corner of the unlocked part. */
    private void grid() {
        int size = target.size(), step = size + 1;
        int sx = random.nextInt(step), sz = random.nextInt(step);
        for (int z = sz; z + size <= SIZE; z += step) {
            for (int x = sx; x + size <= SIZE; x += step) if (fits(0, z * SIZE + x)) place(0, z * SIZE + x);
        }
    }

    private int[] run(int tries, BooleanSupplier stop) {
        double score = score(), best = score;
        int[] bestKinds = kindAt.clone();
        int[] keptKinds = new int[CELLS], keptOwner = new int[CELLS];
        double part = PARTIAL * 2 / (target.alone() ? 2 : needed), hot = Math.min(0.7, part * HOT), cold = part * COLD;
        for (int i = 0; i < tries; i++) {
            if ((i & 4095) == 0 && stop.getAsBoolean()) break;
            double heat = hot * Math.pow(cold / hot, i / (double) tries);
            System.arraycopy(kindAt, 0, keptKinds, 0, CELLS);
            System.arraycopy(owner, 0, keptOwner, 0, CELLS);
            if (!change()) continue;
            double now = score();
            if (now >= score || random.nextDouble() < Math.exp((now - score) / heat)) {
                score = now;
                if (now > best) {
                    best = now;
                    System.arraycopy(kindAt, 0, bestKinds, 0, CELLS);
                }
            } else {
                System.arraycopy(keptKinds, 0, kindAt, 0, CELLS);
                System.arraycopy(keptOwner, 0, owner, 0, CELLS);
            }
        }
        return bestKinds;
    }

    private boolean change() {
        int cell = random.nextInt(CELLS);
        if (!open[cell]) return false;
        int roll = random.nextInt(8);
        if (roll == 0) { // take it away
            if (owner[cell] < 0) return false;
            clear(owner[cell]);
            return true;
        }
        if (roll == 1) { // move it by one slot
            int from = owner[cell];
            if (from < 0) return false;
            int kind = kindAt[from], to = from + new int[]{1, -1, SIZE, -SIZE}[random.nextInt(4)];
            if (to < 0 || to >= CELLS || Math.abs(to % SIZE - from % SIZE) > 1 || !fits(kind, to)) return false;
            clear(from);
            place(kind, to);
            return true;
        }
        if (roll == 2) { // trade two plants
            int a = owner[cell], b = owner[random.nextInt(CELLS)];
            if (a < 0 || b < 0 || kindAt[a] == kindAt[b] || kinds[kindAt[a]].size() != kinds[kindAt[b]].size()) return false;
            int k = kindAt[a];
            kindAt[a] = kindAt[b];
            kindAt[b] = k;
            return true;
        }
        int kind = random.nextInt(kinds.length);
        if (kindAt[cell] == kind || !fits(kind, cell)) return false;
        place(kind, cell);
        return true;
    }

    private boolean fits(int kind, int corner) {
        int size = kinds[kind].size();
        if (corner % SIZE + size > SIZE || corner / SIZE + size > SIZE) return false;
        for (int dz = 0; dz < size; dz++) for (int dx = 0; dx < size; dx++) if (!open[corner + dz * SIZE + dx]) return false;
        return true;
    }

    private void place(int kind, int corner) {
        int size = kinds[kind].size();
        for (int dz = 0; dz < size; dz++) for (int dx = 0; dx < size; dx++) {
            int c = corner + dz * SIZE + dx;
            if (owner[c] >= 0) clear(owner[c]);
        }
        kindAt[corner] = kind;
        for (int dz = 0; dz < size; dz++) for (int dx = 0; dx < size; dx++) owner[corner + dz * SIZE + dx] = corner;
    }

    private void clear(int corner) {
        int size = kinds[kindAt[corner]].size();
        kindAt[corner] = -1;
        for (int dz = 0; dz < size; dz++) for (int dx = 0; dx < size; dx++) owner[corner + dz * SIZE + dx] = -1;
    }

    /** One point per finished spot, a little for a spot that is partly done, and a little off for every plant to buy. */
    private double score() {
        double score = 0;
        for (int c = 0; c < CELLS; c++) {
            int k = kindAt[c];
            if (k < 0) continue;
            if (k > 0) { score -= 0.004; continue; }
            double done = done(c);
            score += done >= 1 ? worth(c) : PARTIAL * done * done - 0.05;
        }
        return score;
    }

    /** How much of the recipe is around a spot, 0 to 1. */
    private double done(int corner) {
        int x = corner % SIZE, z = corner / SIZE, size = target.size();
        int[] have = new int[kinds.length];
        for (int dz = -1; dz <= size; dz++) {
            for (int dx = -1; dx <= size; dx++) {
                if (dx >= 0 && dx < size && dz >= 0 && dz < size || !Layout.inside(x + dx, z + dz)) continue;
                int o = owner[(z + dz) * SIZE + x + dx];
                if (o >= 0) have[kindAt[o]]++;
            }
        }
        if (target.alone()) return have[0] == 0 ? 1 : 0;
        int wanted = 0, got = 0;
        for (int i = 1; i < kinds.length; i++) {
            wanted += need[i];
            got += Math.min(need[i], have[i]);
        }
        return got / (double) wanted;
    }

    /** Takes out unfinished spots and plants no spot uses, then counts what is left. */
    private double finished(int[] found) {
        System.arraycopy(found, 0, kindAt, 0, CELLS);
        Arrays.fill(owner, -1);
        for (int c = 0; c < CELLS; c++) {
            if (kindAt[c] < 0) continue;
            int size = kinds[kindAt[c]].size();
            for (int dz = 0; dz < size; dz++) for (int dx = 0; dx < size; dx++) owner[c + dz * SIZE + dx] = c;
        }
        for (int c = 0; c < CELLS; c++) if (kindAt[c] == 0 && done(c) < 1) clear(c);
        double spots = finishedSpots();
        for (int c = 0; c < CELLS; c++) {
            if (kindAt[c] <= 0) continue;
            int k = kindAt[c], size = kinds[k].size();
            clear(c);
            if (finishedSpots() < spots) {
                kindAt[c] = k;
                for (int dz = 0; dz < size; dz++) for (int dx = 0; dx < size; dx++) owner[c + dz * SIZE + dx] = c;
            }
        }
        System.arraycopy(kindAt, 0, found, 0, CELLS);
        int used = 0;
        for (int k : kindAt) if (k > 0) used++;
        return spots - used * 0.004;
    }

    private double finishedSpots() {
        double n = 0;
        for (int c = 0; c < CELLS; c++) if (kindAt[c] == 0 && done(c) >= 1) n += worth(c);
        return n;
    }

    /** A finished spot is worth 1. Ashwreath grows slower beside fewer than four Nether Warts, so it is worth less there. */
    private double worth(int corner) {
        if (!target.id().equals("ashwreath")) return 1;
        int warts = 0, x = corner % SIZE, z = corner / SIZE;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            if (!Layout.inside(x + dx, z + dz)) continue;
            int o = owner[(z + dz) * SIZE + x + dx];
            if (o >= 0 && kinds[kindAt[o]].id().equals("nether_wart")) warts++;
        }
        return 0.4 + 0.15 * Math.min(4, warts);
    }

    private Layout layout(int[] found) {
        Layout l = new Layout(target.name());
        for (int c = 0; c < CELLS; c++) {
            if (found[c] >= 0) l.pieces.add(new Layout.Piece(kinds[found[c]].id(), c % SIZE, c / SIZE, found[c] == 0));
        }
        return l;
    }
}
