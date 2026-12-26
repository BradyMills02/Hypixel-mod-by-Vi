package vi.modid.diana;

import vi.modid.tracker.PeriodLog;

import java.util.ArrayDeque;

/**
 * How many burrows an hour you dig and where the time between them goes. Time only counts once the next thing happens,
 * so a break is left out completely. Plain Java, times in milliseconds.
 */
public final class BurrowPace {
    public enum Phase {
        TRAVEL("Traveling"), FIGHT("Fighting"), SEARCH("Searching"), DIG("Digging");
        public final String label;
        Phase(String label) { this.label = label; }
    }

    public static final class Pile extends PeriodLog.Pile {
        public long burrows;
        public long[] phaseMs = new long[Phase.values().length];

        public Pile copy() {
            Pile p = new Pile();
            p.activeMs = activeMs;
            p.burrows = burrows;
            p.phaseMs = phaseMs.clone();
            return p;
        }

        @Override public void fixNulls() {
            if (phaseMs == null || phaseMs.length != Phase.values().length) phaseMs = new long[Phase.values().length];
        }
    }

    /** "Now" and "Best" look at this much digging time. */
    public static final long WINDOW_MS = 10 * 60_000;
    private static final long LONGEST_TICK_MS = 1_000;

    private final PeriodLog<Pile> log;
    private final ArrayDeque<Long> recent = new ArrayDeque<>(); // when burrows were dug, on the clock below
    private final long[] pending = new long[Phase.values().length];
    private long clock;        // digging time since the last reset, breaks left out
    private long lastEvent, lastTick;

    public BurrowPace(PeriodLog<Pile> log) { this.log = log; }

    /** Every tick in the Hub. idleMs 0 = never pause. */
    public void tick(Phase phase, long now, long idleMs) {
        long dt = Math.max(0, Math.min(now - lastTick, LONGEST_TICK_MS));
        lastTick = now;
        if (lastEvent == 0) return;
        if (idleMs > 0 && now - lastEvent > idleMs) { stop(); return; }
        pending[phase.ordinal()] += dt;
    }

    /** You dug something. Starts the clock, or makes the time since the last one count. */
    public void event(long now) {
        if (lastEvent == 0) lastTick = now;
        lastEvent = now;
        long[] add = pending.clone();
        java.util.Arrays.fill(pending, 0);
        long sum = 0;
        for (long ms : add) sum += ms;
        if (sum == 0) return;
        clock += sum;
        long total = sum;
        log.add(p -> {
            for (int i = 0; i < add.length; i++) p.phaseMs[i] += add[i];
            p.activeMs += total;
        });
    }

    /** A burrow is finished. The one that starts the clock isn't counted, since the time it took isn't known. */
    public void burrow(long now) {
        boolean first = lastEvent == 0;
        event(now);
        if (first) return;
        log.add(p -> p.burrows++);
        recent.addLast(clock);
        while (!recent.isEmpty() && recent.peekFirst() <= clock - WINDOW_MS) recent.removeFirst();
    }

    /** Leaves out the time since the last thing you dug. */
    public void stop() {
        lastEvent = 0;
        java.util.Arrays.fill(pending, 0);
    }

    public void reset() {
        stop();
        recent.clear();
        clock = 0;
    }

    public boolean paused() { return lastEvent == 0; }

    /** Burrows an hour over the last 10 minutes of digging, or 0 in the first minute. */
    public double now() {
        long at = clock + sum(pending), span = Math.min(at, WINDOW_MS);
        if (span < 60_000) return 0;
        return recent.stream().filter(t -> t > at - WINDOW_MS).count() * 3_600_000.0 / span;
    }

    /** The same, but only once there are 10 full minutes, so a lucky first minute is never your best. */
    public double full() { return clock >= WINDOW_MS ? recent.size() * 3_600_000.0 / WINDOW_MS : 0; }

    /** A phase's time in this pile, with the time that is still running. */
    public long ms(Pile p, Phase phase) { return p.phaseMs[phase.ordinal()] + pending[phase.ordinal()]; }

    public long active(Pile p) { return p.activeMs + sum(pending); }

    private static long sum(long[] a) {
        long s = 0;
        for (long v : a) s += v;
        return s;
    }
}
