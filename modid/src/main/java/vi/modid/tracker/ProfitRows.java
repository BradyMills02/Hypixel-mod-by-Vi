package vi.modid.tracker;

import java.util.List;

/** The sums at the top of the Profit Summary. Plain Java. */
public final class ProfitRows {
    /** What a row's time is: ACTIVE adds up, WITH_PREVIOUS ran at the same time as the row before, PASSIVE is minions. */
    public enum Time { ACTIVE, WITH_PREVIOUS, PASSIVE }

    public record Row(String name, double profit, double perHour, long activeMs, Time time) {}

    /** perHour is from the rows you play yourself: minions earn while you do other things, so they would inflate it. */
    public record Total(double profit, double perHour, long activeMs, double positive) {}

    private ProfitRows() {}

    public static Total total(List<Row> rows) {
        double profit = 0, played = 0, positive = 0;
        long time = 0, previous = 0;
        for (Row r : rows) {
            profit += r.profit();
            positive += Math.max(0, r.profit());
            if (r.time() == Time.PASSIVE) continue;
            played += r.profit();
            if (r.time() == Time.WITH_PREVIOUS) {
                time += Math.max(0, r.activeMs() - previous); // only what goes past the row it overlaps
                previous = Math.max(previous, r.activeMs());
            } else {
                time += r.activeMs();
                previous = r.activeMs();
            }
        }
        return new Total(profit, perHour(played, time), time, positive);
    }

    /**
     * Glacite ore that is not already in the Mining row. Both count the same sack ore. While Mining Profit is on its
     * row has all of it. While it is off the row keeps the saved ore, so only what Glacite has on top of that is new.
     */
    public static double glaciteOre(boolean miningStarted, boolean miningOn, double miningTotal, double glaciteOre) {
        if (!miningStarted) return glaciteOre;
        return miningOn ? 0 : Math.max(0, glaciteOre - miningTotal);
    }

    /** 0 under a minute, so a single lucky drop does not read as billions an hour. */
    public static double perHour(double coins, long activeMs) {
        return activeMs < 60_000 ? 0 : coins * 3_600_000.0 / activeMs;
    }
}
