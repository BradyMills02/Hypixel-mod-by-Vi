package vi.modid.diana;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every burrow you still have to dig, seen or guessed, and which of your chains it belongs to.
 * No Minecraft classes here, so it can be tested on its own. Times are in milliseconds, ticks are 1/20 s.
 */
public final class BurrowBook {
    public enum Source { SEEN, ARROW, SPADE }
    public enum Type { START, MOB, TREASURE }

    public static final class Target {
        public final Spot spot;
        public Source source;
        public Type type;           // null while unknown
        public int step, total;     // 3 of 10; 0 while unknown
        public int dug;             // mob and treasure burrows are dug twice
        /** For an arrow: the other blocks it could point at, most likely first. */
        public List<Spot> others = List.of();
        Spot origin;                // the burrow whose arrow points here
        long since;
        long born;                  // since when you could see where to go
        int badTicks;               // ticks in a row its block couldn't hold a burrow
        int nearTicks;              // ticks in a row next to it, spade in hand, without seeing its particles

        Target(Spot spot, Source source, long now) { this.spot = spot; this.source = source; this.since = now; this.born = now; }

        public long born() { return born; }

        public boolean seen() { return source == Source.SEEN; }
        public boolean last() { return total > 0 && step == total; }
    }

    private record Dig(int step, int total, long at) {}

    /** Hypixel shows a burrow's particles from about 31 blocks away, and repeats them about once a second. */
    private static final double SEE_RANGE = 28;
    /** A block you hit can look like air for a moment, so a guess with nowhere else to go waits this long. */
    private static final int BAD_TICKS = 10;
    private static final int GUESS_TICKS = 66, SEEN_TICKS = 120, DUG_TICKS = 1_200;
    /** The particles only start about half a second after you take the spade out. */
    private static final int SPADE_OUT_TICKS = 15;
    /** A burrow's last particles can arrive just after you dug it. */
    private static final long DUG_QUIET_MS = 1_500;
    /** Once chat says a burrow is dug, nothing that was still on its way (particles, a spade trail) brings it back. */
    private static final long DUG_OVER_MS = 10_000;
    /** A half dug burrow this close to you is the one a "dug out" line means, if your clicks don't tell. */
    private static final double IN_REACH = 8;
    /** A chain is lost half an hour after its last burrow. */
    private static final long CHAIN_MS = 30 * 60_000;
    /** An estimate this close to a burrow you can see was that burrow. */
    private static final double SAME = 4;
    private static final double FAR = 130, GROUP = 60, KEEP = 8;

    private final Map<Spot, Target> targets = new LinkedHashMap<>();
    private final Map<Spot, Dig> digs = new HashMap<>();
    private final Map<Spot, Long> removed = new HashMap<>();
    private final Map<Spot, Long> over = new HashMap<>(); // dug for good, says chat
    private int spadeTicks;        // how long you've had the spade in hand
    private boolean particlesWork; // some burrow's particles were seen, so not seeing any means something
    private Target next;
    private Spot mobSpot;          // the burrow your last mob came out of

    public Collection<Target> targets() { return targets.values(); }

    public Target at(Spot s) { return targets.get(s); }

    public void clear() { targets.clear(); digs.clear(); removed.clear(); over.clear(); next = null; mobSpot = null; }

    // ---- what the game showed ------------------------------------------------------------------

    /** Burrow particles on this block. type is null for the kind every burrow has. Returns true if it's a new burrow. */
    public boolean seen(Spot s, Type type, long now) {
        Long gone = removed.get(s);
        if (gone != null && now - gone < DUG_QUIET_MS || isOver(s, now)) return false;
        particlesWork = true;
        Target t = targets.get(s);
        boolean fresh = t == null || !t.seen();
        if (fresh) {
            Target guess = t != null ? t : guessFor(s);
            if (guess != null) targets.remove(guess.spot);
            t = new Target(s, Source.SEEN, now);
            if (guess != null) { if (guess.spot.distance(s) <= SAME) t.born = guess.born; t.step = guess.step; t.total = guess.total; t.origin = guess.origin; }
            targets.put(s, t);
        }
        t.nearTicks = 0;
        t.since = now;
        if (type != null) t.type = type;
        if (type == Type.START) { t.step = 0; t.total = 0; }
        return fresh;
    }

    /** The guess that turned out to be this burrow, or null. */
    private Target guessFor(Spot s) {
        for (Target t : targets.values()) if (!t.seen() && t.others.contains(s)) return t;
        for (Target t : targets.values())
            if (t.source == Source.SPADE && t.spot.distance(s) <= SAME) return t;
        return null;
    }

    /** An arrow over the burrow at origin points at these blocks, most likely first. */
    public void arrow(Spot origin, List<Spot> found, long now) {
        List<Spot> spots = new ArrayList<>(found);
        spots.removeIf(s -> isOver(s, now));
        if (spots.isEmpty()) return;
        Target t = null;
        for (Spot s : spots) { t = targets.get(s); if (t != null) break; } // already known from particles or the spade
        if (t == null) {
            t = new Target(spots.get(0), Source.ARROW, now);
            t.others = new ArrayList<>(spots.subList(1, spots.size()));
            targets.put(t.spot, t);
        }
        t.origin = origin;
        t.since = now;
        Dig d = digs.get(origin);
        if (d != null) number(t, d);
    }

    /** The spade's trail leads to this block. Null if you dug that one up while the trail was still going. */
    public Target spade(Spot s, long now) {
        for (Spot o : over.keySet()) if (o.distance(s) <= SAME && isOver(o, now)) return null;
        Target t = targets.get(s);
        if (t == null) {
            t = new Target(s, Source.SPADE, now);
            for (Iterator<Target> it = targets.values().iterator(); it.hasNext(); ) {
                Target o = it.next();
                if (o.seen() || !o.others.contains(s)) continue;
                it.remove(); // the arrow could mean several blocks, and the spade says which
                t.step = o.step; t.total = o.total; t.origin = o.origin;
                break;
            }
            targets.values().removeIf(o -> o.source == Source.SPADE && o.spot.distance(s) <= SAME); // a rougher estimate of this one
            targets.put(s, t);
        }
        t.others = List.of();
        t.since = now;
        return t;
    }

    /** You dug the first half of a mob or treasure burrow. */
    public void halfDug(Spot s, Type type, long now) {
        Target t = targets.get(s);
        if (t == null) return;
        if (type == Type.MOB) mobSpot = s;
        t.type = type;
        t.dug = 1;
        t.since = now;
        t.nearTicks = 0;
    }

    /** A mob killed you: the burrow yours came out of is gone. Returns it, or null if none was waiting for a second dig. */
    public Spot killed(long now) {
        Spot s = mobSpot;
        mobSpot = null;
        Target t = s == null ? null : targets.get(s);
        if (t == null || t.type != Type.MOB || t.dug == 0) return null;
        finished(s, now);
        return s;
    }

    /**
     * The burrow a chat line is about. The line comes a moment after the click that dug it, and by then you may have
     * clicked other blocks, so your last click is only the answer if none of them was a burrow.
     * clicked: the blocks you clicked in the last seconds, newest first.
     */
    public Spot clickedBurrow(List<Spot> clicked) {
        for (Spot s : clicked) if (isBurrow(s)) return s;
        return clicked.isEmpty() ? null : clicked.get(0);
    }

    /** Like clickedBurrow, for the line that says a burrow is done: also finds the half dug one next to you. */
    public Spot finishedBurrow(List<Spot> clicked, double x, double y, double z) {
        Spot s = clickedBurrow(clicked);
        if (s != null && isBurrow(s)) return s;
        Target best = null;
        for (Target t : targets.values())
            if (t.dug > 0 && t.spot.distance(x, y, z) <= IN_REACH
                    && (best == null || t.spot.distance(x, y, z) < best.spot.distance(x, y, z))) best = t;
        return best != null ? best.spot : s;
    }

    /** Chat says the burrow on this block is dug up, so it and any guess that meant it go away at once. */
    public void finished(Spot s, long now) {
        remove(s, now);
        over.values().removeIf(at -> now - at > DUG_OVER_MS);
        over.put(s, now);
        targets.values().removeIf(t -> !t.seen() && !s.equals(t.origin) && (t.spot.distance(s) <= SAME || t.others.contains(s)));
    }

    /** Marked, or its last puff of smoke took the marker away just before the chat line. */
    private boolean isBurrow(Spot s) { return targets.containsKey(s) || removed.containsKey(s) && !over.containsKey(s); }

    private boolean isOver(Spot s, long now) {
        Long at = over.get(s);
        return at != null && now - at < DUG_OVER_MS;
    }

    /** "You dug out a Griffin Burrow! (3/10)" while digging this block. */
    public void dug(Spot s, int step, int total, long now) {
        finished(s, now);
        digs.values().removeIf(d -> now - d.at() > CHAIN_MS);
        if (step >= total) return;
        Dig d = new Dig(step, total, now);
        digs.put(s, d);
        for (Target t : targets.values()) if (s.equals(t.origin)) number(t, d); // the arrow came before the chat line
    }

    private static void number(Target t, Dig d) { t.step = d.step() + 1; t.total = d.total(); }

    /** The burrow on this block is gone. */
    public void remove(Spot s, long now) {
        targets.remove(s);
        removed.values().removeIf(at -> now - at > DUG_QUIET_MS);
        removed.put(s, now);
    }

    /** Takes back an estimate that a better one replaces. */
    public void forget(Spot s) {
        Target t = targets.get(s);
        if (t != null && t.source == Source.SPADE) targets.remove(s);
    }

    // ---- every tick ------------------------------------------------------------------------------

    /**
     * Drops guesses that turn out wrong: no particles though you're next to them, or a block no burrow can be in.
     * Putting the spade away or walking off starts the wait over, since the particles stop then too.
     * Returns what was dropped.
     */
    public List<Target> tick(double x, double y, double z, boolean spadeInHand, Spot.GroundCheck ground, long now) {
        List<Target> moved = new ArrayList<>(), dropped = new ArrayList<>();
        spadeTicks = spadeInHand ? spadeTicks + 1 : 0;
        for (Iterator<Target> it = targets.values().iterator(); it.hasNext(); ) {
            Target t = it.next();
            if (now - t.since > CHAIN_MS) { it.remove(); dropped.add(t); continue; }
            boolean shouldShow = particlesWork && spadeTicks > SPADE_OUT_TICKS && t.spot.distance(x, y, z) <= SEE_RANGE;
            t.nearTicks = shouldShow ? t.nearTicks + 1 : 0;
            if (!t.others.isEmpty()) t.others = t.others.stream().filter(s -> ground.at(s) != Spot.Ground.BAD).toList();
            List<Spot> rest = new ArrayList<>(t.others);
            rest.removeIf(targets::containsKey);
            // the block was too far off to check when it was guessed, and turns out to be air or not grass
            boolean bad = !t.seen() && t.dug == 0 && ground.at(t.spot) == Spot.Ground.BAD;
            t.badTicks = bad ? t.badTicks + 1 : 0;
            Spot beside = bad && t.source == Source.SPADE ? Spot.nearest(t.spot.x() + 0.5, t.spot.y() + 1, t.spot.z() + 0.5, ground) : null;
            if (beside != null && !targets.containsKey(beside)) rest.add(0, beside); // the spade's estimate can be a bit off
            boolean badGround = bad && (!rest.isEmpty() || t.badTicks > BAD_TICKS);
            if (!badGround && t.nearTicks <= (t.dug > 0 ? DUG_TICKS : t.seen() ? SEEN_TICKS : GUESS_TICKS)) continue;
            it.remove();
            dropped.add(t);
            if (rest.isEmpty()) continue;
            Target n = new Target(rest.remove(0), t.source, t.since);
            n.others = rest; n.step = t.step; n.total = t.total; n.origin = t.origin; n.born = now;
            moved.add(n);
        }
        for (Target n : moved) targets.putIfAbsent(n.spot, n);
        next = pick(x, y, z);
        return dropped;
    }

    /** The burrow to go to now, or null. */
    public Target next() { return next; }

    /**
     * The nearest one. If all are far off, one with others around it wins from a slightly closer lone one. It only
     * changes for a clearly better one, so the line doesn't jump between two that are about as far.
     */
    private Target pick(double x, double y, double z) {
        Target best = null;
        double bestCost = Double.MAX_VALUE;
        for (Target t : targets.values()) {
            double c = cost(t, x, y, z);
            if (t == next) c -= KEEP;
            if (c < bestCost) { bestCost = c; best = t; }
        }
        return best;
    }

    private double cost(Target t, double x, double y, double z) {
        double d = t.spot.distance(x, y, z);
        if (d <= FAR) return d;
        int around = 0;
        for (Target o : targets.values()) if (o != t && o.spot.distance(t.spot) < GROUP) around++;
        return Math.max(FAR, d - 15 * Math.min(3, around));
    }

    /** All of them in a short order to dig: the next one first, then always the closest to the one before. */
    public List<Target> order() {
        List<Target> left = new ArrayList<>(targets.values()), out = new ArrayList<>();
        Target at = next;
        while (at != null) {
            out.add(at);
            left.remove(at);
            Target from = at;
            at = left.stream().min(java.util.Comparator.comparingDouble(t -> t.spot.distance(from.spot))).orElse(null);
        }
        return out;
    }

    public boolean anyWithin(double x, double y, double z, double range) {
        for (Target t : targets.values()) if (t.spot.distance(x, y, z) <= range) return true;
        return false;
    }
}
