package vi.modid.diana;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Learns how fast you get around the Hub, how long a warp takes, and how long each warp holds you up after landing.
 * Everything uses the middle one of your last few trips, so one detour doesn't change it. Plain Java.
 */
public final class TravelBook {
    /** What is saved. */
    public static final class Data {
        public List<Double> speeds = new ArrayList<>();             // blocks a second, straight line
        public List<Double> warps = new ArrayList<>();              // seconds from asking for a warp to landing
        public Map<String, List<Double>> lost = new HashMap<>();    // per warp: seconds lost after landing
        public double best;                                          // most burrows an hour over 10 minutes

        public void fixNulls() {
            if (speeds == null) speeds = new ArrayList<>();
            if (warps == null) warps = new ArrayList<>();
            if (lost == null) lost = new HashMap<>();
            lost.values().removeIf(java.util.Objects::isNull);
        }
    }

    public record Pick(HubWarp warp, double savedSeconds) {}

    private record Place(long at, double x, double y, double z) {}

    private static final double START_SPEED = 20, START_WARP = 1.5, MIN_TRIP = 25, MIN_SPEED = 3, MAX_SPEED = 150, MAX_LOST = 8;
    private static final int KEEP_SPEEDS = 25, KEEP_WARPS = 15, KEEP_LOST = 7, ENOUGH = 3;
    private static final long LONGEST_TRIP_MS = 20_000;
    private static final double ARRIVED = 5;

    private Data data = new Data();
    private final ArrayDeque<Place> path = new ArrayDeque<>();
    private long leftAt;          // when this trip can start: a burrow was finished, or you landed. 0 = trip over
    private HubWarp landed;       // the warp this trip started from
    private boolean changed;

    public Data data() { return data; }

    public void load(Data d) {
        data = d == null ? new Data() : d;
        data.fixNulls();
    }

    /** Forgets the speeds and warp times, and keeps the best. */
    public void forget() {
        double best = data.best;
        data = new Data();
        data.best = best;
        changed = true;
    }

    public boolean takeChanged() { boolean c = changed; changed = false; return c; }

    public void best(double perHour) {
        if (perHour > data.best) { data.best = perHour; changed = true; }
    }

    public boolean knowsSpeed() { return data.speeds.size() >= ENOUGH; }

    public double speed() { return middle(data.speeds, START_SPEED); }

    public double warpSeconds() { return middle(data.warps, START_WARP); }

    /** Seconds lost after landing. Two trips without any loss are mixed in, so one bad landing can't rule a warp out. */
    double lost(HubWarp w) {
        List<Double> own = data.lost.get(w.command);
        if (own == null) return w.extra() / speed();
        List<Double> all = new ArrayList<>(own);
        all.add(w.extra() / speed());
        all.add(w.extra() / speed());
        return middle(all, 0);
    }

    // ---- trips ---------------------------------------------------------------------------------

    /** Every tick: where you are. */
    public void at(double x, double y, double z, long now) {
        path.addLast(new Place(now, x, y, z));
        while (path.peekFirst().at() < now - LONGEST_TRIP_MS - 1_000) path.removeFirst();
    }

    /** You left the Hub: this trip doesn't count. */
    public void stop() { leftAt = 0; landed = null; path.clear(); }

    /** A burrow is finished, so the next trip starts here. */
    public void left(long now) { leftAt = now; landed = null; }

    /** You landed at a warp you asked for warpMs ago (0 = not known). */
    public void landed(HubWarp w, long warpMs, long now) {
        if (warpMs > 0) add(data.warps, warpMs / 1000.0, KEEP_WARPS);
        leftAt = now;
        landed = w;
    }

    /** You got close to a burrow whose marker you've had since bornAt. Only the first one of a trip counts. */
    public void near(Spot s, long bornAt, double x, double y, double z, long now) {
        if (leftAt == 0 || s.distance(x, y, z) > ARRIVED) return;
        long from = Math.max(leftAt, bornAt);
        boolean knownAtLanding = bornAt <= leftAt;
        HubWarp w = landed;
        leftAt = 0;
        landed = null;
        if (now - from > LONGEST_TRIP_MS || now <= from) return;
        Place start = null;
        for (Iterator<Place> it = path.iterator(); it.hasNext() && start == null; ) {
            Place p = it.next();
            if (p.at() >= from) start = p;
        }
        if (start == null) return;
        double seconds = (now - from) / 1000.0, blocks = Math.max(0, s.distance(start.x(), start.y(), start.z()) - ARRIVED);
        if (w != null) {
            if (knownAtLanding && knowsSpeed())
                add(data.lost.computeIfAbsent(w.command, k -> new ArrayList<>()), Math.clamp(seconds - blocks / speed(), 0, MAX_LOST), KEEP_LOST);
            return;
        }
        double v = blocks / seconds;
        if (blocks >= MIN_TRIP && v >= MIN_SPEED && v <= MAX_SPEED) add(data.speeds, v, KEEP_SPEEDS);
    }

    // ---- the best warp ---------------------------------------------------------------------------

    /** The warp that gets you there soonest, or null if none saves at least minSaved seconds over going straight there. */
    public Pick pick(Spot target, double x, double y, double z, Collection<HubWarp> allowed, double minSaved) {
        double v = speed(), straight = target.distance(x, y, z) / v;
        Pick best = null;
        for (HubWarp w : allowed) {
            double saved = straight - (warpSeconds() + lost(w) + w.distance(target) / v);
            if (saved >= minSaved && saved > 0 && (best == null || saved > best.savedSeconds())) best = new Pick(w, saved);
        }
        return best;
    }

    private void add(List<Double> list, double v, int keep) {
        list.add(v);
        while (list.size() > keep) list.remove(0);
        changed = true;
    }

    private static double middle(List<Double> list, double unknown) {
        if (list.size() < ENOUGH) return unknown;
        List<Double> s = list.stream().sorted().toList();
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }
}
