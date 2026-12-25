package vi.modid.hunting;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * Cheapest way to get one of every shard: buy it / hunt it, or fuse it from cheaper shards (recursively).
 *
 * Coins mode: a shard costs its Bazaar price; Time mode: a shard costs 1/rate hours of hunting.
 * Fusing costs (fuse amount x cost) of each input, divided by how many shards the fusion makes. It keeps
 * relaxing every recipe until nothing gets cheaper (a shortest-path search over the fusion graph).
 */
public final class FusionSolver {
    public enum Mode { COINS, TIME }
    public enum Source { BUY, HUNT, FUSE, NONE }

    private final ShardData data;
    private final Mode mode;
    private final double[] cost;
    private final int[] best;      // recipe index, or -1 when buying/hunting is cheapest
    private final boolean[] direct;

    /**
     * @param leafCost what one shard costs without fusing (coins or hours); return Double.POSITIVE_INFINITY when
     *                 it can't be bought/hunted.
     */
    public FusionSolver(ShardData data, Mode mode, ToDoubleFunction<ShardData.Shard> leafCost) {
        this.data = data;
        this.mode = mode;
        int n = data.shards().size();
        cost = new double[n];
        best = new int[n];
        direct = new boolean[n];
        Arrays.fill(best, -1);
        for (ShardData.Shard s : data.shards()) {
            double c = leafCost.applyAsDouble(s);
            cost[s.index] = c > 0 ? c : Double.POSITIVE_INFINITY;
            direct[s.index] = cost[s.index] < Double.POSITIVE_INFINITY;
        }
        List<ShardData.Recipe> recipes = data.recipes();
        List<ShardData.Shard> shards = data.shards();
        for (int pass = 0; pass < 100; pass++) {
            boolean changed = false;
            for (int i = 0; i < recipes.size(); i++) {
                ShardData.Recipe r = recipes.get(i);
                double ca = cost[r.a()], cb = cost[r.b()];
                if (ca == Double.POSITIVE_INFINITY || cb == Double.POSITIVE_INFINITY) continue;
                double c = (ca * shards.get(r.a()).fuseAmount + cb * shards.get(r.b()).fuseAmount) / r.quantity();
                if (c < cost[r.output()] * (1 - 1e-9)) {
                    cost[r.output()] = c;
                    best[r.output()] = i;
                    changed = true;
                }
            }
            if (!changed) break;
        }
    }

    public Mode mode() { return mode; }

    /** Cost of one shard (coins or hours); infinite when it can't be had in this mode. */
    public double unitCost(ShardData.Shard s) { return cost[s.index]; }

    public boolean obtainable(ShardData.Shard s) { return cost[s.index] < Double.POSITIVE_INFINITY; }

    public Source source(ShardData.Shard s) {
        if (!obtainable(s)) return Source.NONE;
        if (best[s.index] >= 0) return Source.FUSE;
        return mode == Mode.COINS ? Source.BUY : Source.HUNT;
    }

    /** The best recipe for a shard, or null when buying/hunting it is cheapest. */
    public ShardData.Recipe bestRecipe(ShardData.Shard s) {
        int r = best[s.index];
        return r < 0 ? null : data.recipes().get(r);
    }

    /** One step of a fusion plan: get {@code amount} of {@code shard}, by fusing {@code fusions} times or directly. */
    public record Node(ShardData.Shard shard, int amount, ShardData.Recipe recipe, int fusions, double totalCost,
                       List<Node> inputs, boolean loop) {}

    /** The whole plan for {@code amount} of a shard: which fusions to do and what to buy/hunt at the bottom. */
    public Node plan(ShardData.Shard shard, int amount) {
        return plan(shard, amount, new HashSet<>(), 0);
    }

    /** The cheapest way to FUSE this shard, even when buying it is cheaper. Null when nothing can make it. */
    public Node planByFusing(ShardData.Shard shard, int amount) {
        List<ShardData.Shard> shards = data.shards();
        ShardData.Recipe cheapest = null;
        double unit = Double.POSITIVE_INFINITY;
        for (ShardData.Recipe r : data.recipes()) {
            if (r.output() != shard.index || r.a() == shard.index || r.b() == shard.index) continue;
            double c = (cost[r.a()] * shards.get(r.a()).fuseAmount + cost[r.b()] * shards.get(r.b()).fuseAmount)
                    / r.quantity();
            if (c < unit) {
                unit = c;
                cheapest = r;
            }
        }
        if (cheapest == null) return null;
        int fusions = (int) Math.ceil(amount / (double) cheapest.quantity());
        Set<Integer> path = new HashSet<>();
        path.add(shard.index);
        ShardData.Shard a = shards.get(cheapest.a()), b = shards.get(cheapest.b());
        List<Node> kids = new ArrayList<>(2);
        if (a == b) {
            kids.add(plan(a, fusions * a.fuseAmount * 2, path, 1));
        } else {
            kids.add(plan(a, fusions * a.fuseAmount, path, 1));
            kids.add(plan(b, fusions * b.fuseAmount, path, 1));
        }
        double total = 0;
        for (Node k : kids) total += k.totalCost();
        return new Node(shard, amount, cheapest, fusions, total, kids, false);
    }

    private Node plan(ShardData.Shard s, int amount, Set<Integer> path, int depth) {
        ShardData.Recipe r = bestRecipe(s);
        boolean loop = r != null && (path.contains(s.index) || depth > 12);
        if (r == null || loop) {
            return new Node(s, amount, null, 0, cost[s.index] * amount, List.of(), loop);
        }
        int fusions = (int) Math.ceil(amount / (double) r.quantity());
        path.add(s.index);
        List<ShardData.Shard> shards = data.shards();
        ShardData.Shard a = shards.get(r.a()), b = shards.get(r.b());
        List<Node> kids = new ArrayList<>(2);
        if (a == b) {
            kids.add(plan(a, fusions * a.fuseAmount * 2, path, depth + 1));
        } else {
            kids.add(plan(a, fusions * a.fuseAmount, path, depth + 1));
            kids.add(plan(b, fusions * b.fuseAmount, path, depth + 1));
        }
        path.remove(s.index);
        double total = 0;
        for (Node k : kids) total += k.totalCost();
        return new Node(s, amount, r, fusions, total, kids, false);
    }

    /** Adds up what you have to buy/hunt for a plan: shard -> amount. */
    public static void leaves(Node n, java.util.Map<ShardData.Shard, Integer> out) {
        if (n.inputs().isEmpty()) { out.merge(n.shard(), n.amount(), Integer::sum); return; }
        for (Node k : n.inputs()) leaves(k, out);
    }
}
