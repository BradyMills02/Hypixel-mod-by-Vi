package vi.modid.diana;

/**
 * SkyBlock calendar math, used to tell which mayor term a moment belongs to.
 * A SkyBlock year is 124 real hours; a new mayor takes office on Late Spring 27th each year,
 * so everything from Late Spring 27th of year N to Late Spring 26th of year N+1 is "term N".
 * Same constants SkyHanni uses, so term numbers line up with theirs.
 */
public final class SkyBlockTime {
    public static final long EPOCH_MS = 1_559_829_300_000L;
    public static final long YEAR_MS = 124L * 60 * 60 * 1000;
    public static final long MONTH_MS = YEAR_MS / 12;
    public static final long DAY_MS = MONTH_MS / 31;
    private static final int ELECTION_MONTH = 3; // Late Spring
    private static final int ELECTION_DAY = 27;

    private SkyBlockTime() {}

    /** The mayor term (by election year) that is in office at this real-world time. */
    public static int electionYear(long realMs) {
        long t = realMs - EPOCH_MS;
        int year = (int) Math.floorDiv(t, YEAR_MS);
        long rem = Math.floorMod(t, YEAR_MS);
        int month = (int) (rem / MONTH_MS) + 1;
        int day = (int) ((rem % MONTH_MS) / DAY_MS) + 1;
        if (month < ELECTION_MONTH || (month == ELECTION_MONTH && day < ELECTION_DAY)) year--;
        return year;
    }

    /** Real-world time when the given term ends (next mayor takes office). */
    public static long termEndMs(int electionYear) {
        return EPOCH_MS + (electionYear + 1L) * YEAR_MS + (ELECTION_MONTH - 1) * MONTH_MS + (ELECTION_DAY - 1) * DAY_MS;
    }
}
