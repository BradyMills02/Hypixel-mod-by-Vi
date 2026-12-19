package vi.modid.calendar;

import vi.modid.diana.SkyBlockTime;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * SkyBlock calendar math with no Minecraft code: today's SkyBlock date and when each recurring event starts next.
 * A SkyBlock day is 20 real minutes, a month 31 days (10h 20m), a year 12 months (124h).
 * Event dates are Hypixel's fixed calendar (Spooky Festival Autumn 29-31, Jerry Late Winter 24-26, ...).
 */
public final class SkyBlockCalendar {
    public static final String[] MONTHS = {"Early Spring", "Spring", "Late Spring", "Early Summer", "Summer", "Late Summer",
            "Early Autumn", "Autumn", "Late Autumn", "Early Winter", "Winter", "Late Winter"};
    private static final long Y = SkyBlockTime.YEAR_MS, M = SkyBlockTime.MONTH_MS, D = SkyBlockTime.DAY_MS, EPOCH = SkyBlockTime.EPOCH_MS;

    /** start/end in real ms. end == start for one-moment events (new mayor, bank interest). */
    public record Occurrence(String id, String name, long start, long end) {
        public boolean active(long now) { return now >= start && now < end; }
    }

    public record Date(int year, int month, int day, int hour, int minute) {
        public String text() {
            return MONTHS[month - 1] + " " + day + suffix(day) + ", Year " + year
                    + String.format(Locale.ROOT, "  %d:%02d%s", hour % 12 == 0 ? 12 : hour % 12, minute, hour < 12 ? "am" : "pm");
        }
    }

    private SkyBlockCalendar() {}

    public static Date date(long now) {
        long t = now - EPOCH;
        int year = (int) Math.floorDiv(t, Y) + 1;
        long rem = Math.floorMod(t, Y);
        int month = (int) (rem / M) + 1;
        long inMonth = rem % M;
        int day = (int) (inMonth / D) + 1;
        long inDay = inMonth % D;
        int minutesOfDay = (int) (inDay * 1440 / D);
        return new Date(year, month, day, minutesOfDay / 60, (minutesOfDay % 60) / 10 * 10);
    }

    /** The next (or current) occurrence of every event we know, soonest first. */
    public static List<Occurrence> upcoming(long now) {
        List<Occurrence> out = new ArrayList<>();
        out.add(yearly("spooky", "Spooky Festival", now, 8, 29, 3));
        out.add(yearly("jerry", "Season of Jerry", now, 12, 24, 3));
        out.add(yearly("new_year", "New Year Celebration", now, 12, 29, 3));
        out.add(soonest(yearly("zoo", "Traveling Zoo", now, 4, 1, 3), yearly("zoo", "Traveling Zoo", now, 10, 1, 3)));
        out.add(yearly("hoppity", "Hoppity's Hunt", now, 1, 1, 93));
        out.add(yearly("mayor", "New Mayor", now, 3, 27, 0));
        out.add(soonest(yearly("interest", "Bank Interest", now, 1, 1, 0), yearly("interest", "Bank Interest", now, 4, 1, 0),
                yearly("interest", "Bank Interest", now, 7, 1, 0), yearly("interest", "Bank Interest", now, 10, 1, 0)));
        out.add(cult(now));
        out.add(hourly("jacob", "Jacob's Contest", now, 15, 20 * 60_000L));
        out.add(hourly("dark_auction", "Dark Auction", now, 55, 0));
        out.sort((a, b) -> Long.compare(a.active(now) ? now : a.start, b.active(now) ? now : b.start));
        return out;
    }

    /** An event on fixed SkyBlock days every year. lengthDays 0 = a single moment. */
    static Occurrence yearly(String id, String name, long now, int month, int day, int lengthDays) {
        long yearStart = EPOCH + Math.floorDiv(now - EPOCH, Y) * Y;
        for (int k = -1; k <= 1; k++) {
            long start = yearStart + k * Y + (month - 1) * M + (day - 1) * D;
            long end = start + lengthDays * D;
            if ((lengthDays == 0 && start > now) || (lengthDays > 0 && end > now)) return new Occurrence(id, name, start, end);
        }
        long start = yearStart + 2 * Y + (month - 1) * M + (day - 1) * D;
        return new Occurrence(id, name, start, start + lengthDays * D);
    }

    /** Cult of the Fallen Star: 12am-6am SkyBlock time on the 7th, 14th, 21st and 28th of every month. */
    static Occurrence cult(long now) {
        long monthStart = EPOCH + Math.floorDiv(now - EPOCH, M) * M;
        for (int k = 0; k <= 1; k++) {
            for (int day : new int[]{7, 14, 21, 28}) {
                long start = monthStart + k * M + (day - 1) * D;
                long end = start + D / 4;
                if (end > now) return new Occurrence("cult", "Cult of the Fallen Star", start, end);
            }
        }
        return new Occurrence("cult", "Cult of the Fallen Star", now + M, now + M + D / 4);
    }

    /** Something at the same minute of every real hour (Jacob's Contest at :15, Dark Auction at :55). */
    static Occurrence hourly(String id, String name, long now, int minute, long length) {
        long hour = 3_600_000L;
        long start = Math.floorDiv(now, hour) * hour + minute * 60_000L;
        if (start + Math.max(length, 1) <= now) start += hour;
        if (start - hour + length > now && start - hour <= now) start -= hour; // still running from last hour
        return new Occurrence(id, name, start, start + length);
    }

    private static Occurrence soonest(Occurrence... all) {
        Occurrence best = all[0];
        for (Occurrence o : all) if (o.start < best.start) best = o;
        return best;
    }

    private static String suffix(int d) {
        if (d >= 11 && d <= 13) return "th";
        return switch (d % 10) { case 1 -> "st"; case 2 -> "nd"; case 3 -> "rd"; default -> "th"; };
    }
}
