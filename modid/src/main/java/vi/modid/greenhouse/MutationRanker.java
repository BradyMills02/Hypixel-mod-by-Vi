package vi.modid.greenhouse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * Estimates what a greenhouse full of one mutation earns per day. It counts how many spots fit, how long a mutation
 * takes to appear and grow, that you only harvest when you visit, and the time spent regrowing the mutations it uses up.
 */
public final class MutationRanker {
    /**
     * @param cycleHours hours per growth cycle
     * @param visitHours hours between two visits
     * @param yield      crops per harvest, 1 = the plain amount
     */
    public record Setup(double cycleHours, double visitHours, double yield) {}

    /**
     * @param spots   how many grow at once in the suggested layout
     * @param days    how long one spot takes from empty to harvested
     * @param harvest coins from harvesting one
     * @param perDay  coins per day for the whole greenhouse, with regrowing what it uses up; 0 if that can't be done
     * @param priced  false if one of its crops has no price
     */
    public record Rank(Plant plant, int spots, double days, double harvest, double perDay, boolean priced) {}

    /** One grown mutation: coins in, and greenhouse days it takes. */
    private record Unit(double coins, double time) {}

    private static final double[] ALOE_RESET = {0, 0, 0, 0.03, 0.06, 0.09, 0.12, 0.15, 0.18, 0.21, 0.24, 0.27, 0.30};
    private static final double ALOE_DROPS = 60;

    private final Function<Plant, Layout> layouts;
    private final ToDoubleFunction<String> sells, costs;
    private final Setup setup;
    private final Map<String, Unit> units = new HashMap<>();

    /**
     * @param layouts the layout to use for a mutation, null if it doesn't fit
     * @param sells   coins for one harvested crop, below 0 if not known
     * @param costs   coins to buy a normal crop to plant
     */
    public MutationRanker(Function<Plant, Layout> layouts, ToDoubleFunction<String> sells, ToDoubleFunction<String> costs, Setup setup) {
        this.layouts = layouts;
        this.sells = sells;
        this.costs = costs;
        this.setup = setup;
    }

    /** Every mutation a layout can be made for, the best first. */
    public List<Rank> rank() {
        List<Rank> out = new ArrayList<>();
        for (Plant p : Plants.mutations()) if (p.sprouts()) out.add(rank(p));
        out.sort(Comparator.comparingDouble((Rank r) -> -r.perDay()));
        return out;
    }

    private Rank rank(Plant p) {
        Layout l = layouts.apply(p);
        int spots = l == null ? 0 : l.growing().getOrDefault(p.id(), 0);
        boolean priced = p.drops().keySet().stream().allMatch(c -> sells.applyAsDouble(c) >= 0);
        if (spots == 0) return new Rank(p, 0, 0, harvest(p, 1), 0, priced);
        Unit u = unit(p);
        double perDay = u == null || u.time() <= 0 ? 0 : Math.max(0, u.coins() / u.time());
        return new Rank(p, spots, days(p, chance(p, l)), harvest(p, bonus(p, l)), perDay, priced);
    }

    private double harvest(Plant p, double yield) {
        double coins = 0;
        for (var d : p.drops().entrySet()) coins += d.getValue() * Math.max(0, sells.applyAsDouble(d.getKey()));
        return coins * yield * setup.yield() * (p.id().equals("all_in_aloe") ? ALOE_DROPS : 1);
    }

    /** Null when something it uses up can't be regrown in these slots. */
    private Unit unit(Plant p) {
        if (units.containsKey(p.id())) return units.get(p.id());
        Unit u = work(p);
        units.put(p.id(), u);
        return u;
    }

    private Unit work(Plant p) {
        if (p.id().equals("shellfruit")) return shellfruit(p);
        Layout l = p.sprouts() ? layouts.apply(p) : null;
        int spots = l == null ? 0 : l.growing().getOrDefault(p.id(), 0);
        if (spots == 0) return null;
        double coins = harvest(p, bonus(p, l)), time = days(p, chance(p, l)) / spots;
        for (var n : p.needs().entrySet()) {
            Plant in = Plants.get(n.getKey());
            if (in.lifeUses() == 0) continue; // never dies
            // a big plant touches a spot with a few of its slots at once
            double used = Math.ceil(n.getValue() / (double) in.size()) / in.lifeUses();
            if (!in.mutation()) {
                coins -= used * Math.max(0, costs.applyAsDouble(in.id()));
                continue;
            }
            Unit i = unit(in);
            if (i == null) return null;
            coins += used * i.coins();
            time += used * i.time();
        }
        return new Unit(coins, time);
    }

    /** One Turtlellini blown up by two Blastberries. */
    private Unit shellfruit(Plant p) {
        Unit t = unit(Plants.get("turtlellini")), b = unit(Plants.get("blastberry"));
        return t == null || b == null ? null : new Unit(harvest(p, 1), t.time() + b.time() / 4); // one blast reaches several
    }

    private static double chance(Plant p, Layout l) {
        LayoutRules r = new LayoutRules(l);
        double sum = 0;
        int n = 0;
        for (Layout.Piece s : l.pieces) {
            if (!s.grows || !s.id.equals(p.id())) continue;
            sum += r.chance(p, s.x, s.z);
            n++;
        }
        return n == 0 ? 0 : sum / n;
    }

    private static double bonus(Plant p, Layout l) {
        LayoutRules r = new LayoutRules(l);
        double sum = 0;
        int n = 0;
        for (Layout.Piece s : l.pieces) {
            if (!s.grows || !s.id.equals(p.id())) continue;
            sum += r.yield(s);
            n++;
        }
        return n == 0 ? 1 : sum / n;
    }

    /** Days from an empty spot to a harvest, when you only come by every so often. */
    private double days(Plant p, double chance) {
        if (chance <= 0) return Double.POSITIVE_INFINITY;
        double grow = growCycles(p), left = 1, visits = 0;
        for (int wait = 1; left > 1e-6 && wait < 2000; wait++) {
            double here = left * chance;
            left -= here;
            visits += here * Math.max(1, Math.ceil((wait + grow) * setup.cycleHours() / setup.visitHours() - 1e-9));
        }
        return visits * setup.visitHours() / 24;
    }

    /** Growth cycles from appearing to being ready. */
    static double growCycles(Plant p) {
        if (!p.id().equals("all_in_aloe")) return p.stages();
        // at every stage it may start over: cycles(stage) = a + b * cycles(first stage)
        double a = 0, b = 0;
        for (int s = ALOE_RESET.length - 1; s >= 0; s--) {
            a = 1 + (1 - ALOE_RESET[s]) * a;
            b = ALOE_RESET[s] + (1 - ALOE_RESET[s]) * b;
        }
        return a / (1 - b);
    }
}
