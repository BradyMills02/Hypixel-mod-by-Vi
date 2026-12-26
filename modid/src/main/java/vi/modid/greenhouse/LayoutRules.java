package vi.modid.greenhouse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static vi.modid.greenhouse.Layout.SIZE;

/**
 * What a layout does: which mutations can grow in an empty slot and which effects reach each plant.
 * A recipe counts slots, so a 2 x 2 plant counts once for every slot of it that touches the empty spot, corners too.
 * Effects only go to plants that share an edge.
 */
public final class LayoutRules {
    /** A mutation that can appear at a spot, and its chance per growth cycle (0 to 1). */
    public record Sprout(Plant plant, double chance) {}

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final List<Plant> ALL = List.copyOf(Plants.mutations());

    private final Layout.Piece[] cells;
    private final Map<Layout.Piece, Set<String>> effects = new IdentityHashMap<>();

    public LayoutRules(Layout layout) {
        cells = layout.cells();
        spreadEffects(layout);
    }

    /** What stands there now. A spot kept free for a mutation counts as empty. */
    private Layout.Piece standing(int x, int z) {
        if (!Layout.inside(x, z)) return null;
        Layout.Piece p = cells[z * SIZE + x];
        return p == null || p.grows ? null : p;
    }

    /** How many slots around a spot each plant covers. */
    public Map<String, Integer> around(int x, int z, int size) {
        Map<String, Integer> m = new HashMap<>();
        for (int dz = -1; dz <= size; dz++) {
            for (int dx = -1; dx <= size; dx++) {
                if (dx >= 0 && dx < size && dz >= 0 && dz < size) continue;
                Layout.Piece p = standing(x + dx, z + dz);
                if (p != null) m.merge(p.id, 1, Integer::sum);
            }
        }
        return m;
    }

    private boolean free(int x, int z, int size) {
        for (int dz = 0; dz < size; dz++) for (int dx = 0; dx < size; dx++) {
            if (!Layout.inside(x + dx, z + dz) || standing(x + dx, z + dz) != null) return false;
        }
        return true;
    }

    /** True if this mutation can appear with its north west corner here. */
    public boolean canGrow(Plant m, int x, int z) {
        if (!m.mutation() || !free(x, z, m.size())) return false;
        if (m.allEffects()) return reaching(x, z, m.size()).size() == 6;
        Map<String, Integer> around = around(x, z, m.size());
        if (m.alone()) return around.isEmpty();
        return !m.needs().isEmpty() && missing(m, around).isEmpty();
    }

    /** What is still missing around a spot for this mutation. */
    public static Map<String, Integer> missing(Plant m, Map<String, Integer> around) {
        Map<String, Integer> out = new java.util.LinkedHashMap<>();
        m.needs().forEach((id, n) -> {
            int left = n - around.getOrDefault(id, 0);
            if (left > 0) out.put(id, left);
        });
        return out;
    }

    /** Everything that can appear at a slot on this ground, or on any ground if it is null. Best chance first. */
    public List<Sprout> sprouts(int x, int z, String ground) {
        List<Plant> can = new ArrayList<>();
        for (Plant m : ALL) if ((ground == null || m.ground().equals(ground)) && canGrow(m, x, z)) can.add(m);
        // a spot that can grow a Zombud grows nothing else
        if (can.stream().anyMatch(p -> p.id().equals("zombud"))) can.removeIf(p -> !p.id().equals("zombud") && p.ground().equals("soul_sand"));
        List<Sprout> out = new ArrayList<>();
        for (Plant m : can) {
            double total = 0;
            for (Plant o : can) if (o.ground().equals(m.ground())) total += weight(o, x, z);
            out.add(new Sprout(m, weight(m, x, z) / Math.max(100, total)));
        }
        out.sort(Comparator.comparingDouble((Sprout s) -> -s.chance()));
        return out;
    }

    /** The chance per growth cycle that this mutation appears here, 0 if it can't. */
    public double chance(Plant m, int x, int z) {
        for (Sprout s : sprouts(x, z, m.ground())) if (s.plant() == m) return s.chance();
        return 0;
    }

    private double weight(Plant m, int x, int z) {
        // Ashwreath needs four Nether Warts beside it for its full chance
        if (m.id().equals("ashwreath")) return Math.min(m.weight(), 7.5 * around(x, z, 1).getOrDefault("nether_wart", 0));
        return m.weight();
    }

    // ------------------------------------------------------------ effects

    /** The effects that end up on this plant from the ones beside it. */
    public Set<String> effectsOn(Layout.Piece p) { return effects.getOrDefault(p, Set.of()); }

    /** The kinds of good effect that reach an empty spot. */
    private Set<String> reaching(int x, int z, int size) {
        Set<String> kinds = new HashSet<>();
        for (int i = 0; i < size; i++) {
            for (int[] c : new int[][]{{x + i, z - 1}, {x + i, z + size}, {x - 1, z + i}, {x + size, z + i}}) {
                Layout.Piece p = standing(c[0], c[1]);
                if (p != null) for (String e : gives(p)) if (good(e)) kinds.add(e.replace("improved_", ""));
            }
        }
        return kinds;
    }

    private static boolean good(String effect) { return !effect.endsWith("_loss") && !effect.equals("water_drain"); }

    /** Its own effects, plus the ones it got if Effect Spread is on it. */
    private Set<String> gives(Layout.Piece p) {
        Set<String> out = new HashSet<>(p.plant().good());
        out.addAll(p.plant().bad());
        Set<String> on = effects.get(p);
        if (on != null && on.contains("effect_spread")) out.addAll(on);
        return out;
    }

    private void spreadEffects(Layout layout) {
        for (Layout.Piece p : layout.pieces) effects.put(p, new HashSet<>());
        boolean changed = true;
        for (int round = 0; changed && round < SIZE * SIZE; round++) {
            changed = false;
            for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
                Layout.Piece from = standing(x, z);
                if (from == null) continue;
                Set<String> gives = gives(from);
                for (int[] d : SIDES) {
                    int nx = x + d[0], nz = z + d[1];
                    // a mutation that will grow here gets them as well
                    Layout.Piece to = Layout.inside(nx, nz) ? cells[nz * SIZE + nx] : null;
                    if (to != null && to != from) changed |= effects.get(to).addAll(gives);
                }
            }
        }
        for (Set<String> s : effects.values()) {
            if (s.contains("immunity")) s.removeIf(e -> !good(e));
            for (String e : List.of("xp_boost", "harvest_boost", "water_retain")) if (s.contains("improved_" + e)) s.remove(e);
        }
    }

    /** How much more or less this plant gives because of its neighbours: 1.3 is 30% more. */
    public double yield(Layout.Piece p) {
        Set<String> e = effectsOn(p);
        double m = 1;
        if (e.contains("improved_harvest_boost")) m += 0.3;
        else if (e.contains("harvest_boost")) m += 0.2;
        if (e.contains("harvest_loss")) m -= 0.2;
        return m;
    }
}
