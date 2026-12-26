package vi.modid.greenhouse;

/**
 * When the greenhouse grows next. The Crop Diagnostics menu tells when; how long one cycle takes follows from two
 * readings, so after the second one the clock keeps going by itself.
 */
public final class GrowthClock {
    private static final long MIN_CYCLE = 90 * 60_000L, MAX_CYCLE = 4 * 3_600_000L + 60_000, CLOSE = 90_000;

    /** When it grows next, and how long a cycle takes. 0 = not known. */
    public long next, cycle;
    /** True once {@link #next} has passed without knowing what comes after it. */
    public boolean over;
    /** The longest wait the menu has shown: a cycle takes at least that long. */
    public long longest;

    /** The menu, opened now, says the next stage is at {@code at}. */
    public void read(long at, long now) {
        if (at - now > MAX_CYCLE || at < now) return;
        if (cycle > 0 && at - now > cycle + CLOSE) cycle = 0;
        long shortest = Math.max(MIN_CYCLE, longest = Math.max(longest, at - now));
        long between = next == 0 ? 0 : Math.abs(at - next);
        if (between > CLOSE) {
            // cycle lengths change with upgrades, so a length that no longer fits is dropped
            long times = cycle > 0 ? Math.max(1, Math.round(between / (double) cycle)) : 1;
            if (cycle > 0 && Math.abs(between / times - cycle) <= CLOSE) cycle = between / times;
            else {
                boolean one = between >= MIN_CYCLE && between <= MAX_CYCLE && between < 2 * shortest;
                if (cycle > 0) longest = at - now;
                cycle = one ? between : 0;
            }
        }
        next = at;
        over = false;
    }

    /** True while the next growth is known to be ahead. */
    public boolean known(long now) { return next > now; }

    /** Moves on past cycles that are over. Returns how many went by. Without a cycle length that is one, once, and then {@link #known} is false. */
    public int advance(long now) {
        if (next <= 0 || now < next) return 0;
        if (cycle <= 0) {
            if (over) return 0;
            over = true;
            return 1;
        }
        int n = (int) ((now - next) / cycle) + 1;
        next += n * cycle;
        return n;
    }

    /** When {@code stages} more stages are done, counting the next one as the first. 0 = not known. */
    public long after(int stages) {
        if (next <= 0 || stages <= 0) return 0;
        if (stages <= 1) return next;
        return cycle <= 0 ? 0 : next + (stages - 1) * cycle;
    }
}
