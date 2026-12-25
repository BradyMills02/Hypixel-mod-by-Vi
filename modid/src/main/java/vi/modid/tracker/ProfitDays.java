package vi.modid.tracker;

import java.time.LocalDate;
import java.util.TreeMap;

/**
 * Total profit of each day, for the Profit Summary chart. A day's number is always REPLACED with the latest
 * Daily total, never added to, so it cannot be counted twice. The last number written before midnight (or before
 * the game was closed) is what stays for that day. Plain Java; Gson saves the field.
 */
public final class ProfitDays {
    static final int KEEP = 90;

    public TreeMap<String, Double> days = new TreeMap<>(); // yyyy-MM-dd -> coins

    public void fixNulls() {
        if (days == null) days = new TreeMap<>();
        days.values().removeIf(v -> v == null || !Double.isFinite(v));
    }

    /** Sets today's total. 0 = nothing that day. Returns true if something changed. */
    public boolean put(LocalDate today, double total) {
        String key = today.toString();
        boolean changed = total == 0 ? days.remove(key) != null : !Double.valueOf(total).equals(days.put(key, total));
        var old = days.headMap(today.minusDays(KEEP - 1).toString());
        if (!old.isEmpty()) {
            old.clear();
            changed = true;
        }
        return changed;
    }

    /** The last n days ending today, oldest first. Days with nothing are 0. */
    public double[] last(LocalDate today, int n) {
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = days.getOrDefault(today.minusDays(n - 1 - i).toString(), 0.0);
        return out;
    }
}
