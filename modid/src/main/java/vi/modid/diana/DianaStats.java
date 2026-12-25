package vi.modid.diana;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One pile of Diana numbers. The tracker keeps one for the current session (in memory)
 * and one per mayor term (saved to config/skyhub_diana.json). Plain fields so Gson can save it.
 */
public final class DianaStats {
    public long activeMs;        // time spent actually doing Diana (idle time excluded)
    public long burrows;         // griffin burrows dug
    public long crownCoins;      // coins eaten by Crown(s) of Avarice
    public long burrowCoins;     // "Wow! You dug out X coins!" coins that went to your purse
    public Map<String, Long> items = new LinkedHashMap<>();       // item name -> count
    public Map<String, Long> mobs = new LinkedHashMap<>();        // mob name -> times dug out
    public Map<String, Long> crownGains = new LinkedHashMap<>();  // crown uuid -> coins consumed here
    public Map<String, Long> crownMs = new LinkedHashMap<>();     // crown uuid -> active Diana time spent wearing it
    public Map<String, Long> crownTotals = new LinkedHashMap<>(); // crown uuid -> its collected_coins when last seen
    public Map<String, Map<String, Long>> crownSources = new LinkedHashMap<>();      // uuid -> source -> coins
    public Map<String, Map<String, Long>> crownSourceCounts = new LinkedHashMap<>(); // uuid -> source -> times
    public long firstMs, lastMs; // first / last Diana activity (real time)

    public void touch(long now) {
        if (firstMs == 0) firstMs = now;
        lastMs = now;
    }

    public boolean started() { return firstMs != 0; }

    public long mobTotal() { return mobs.values().stream().mapToLong(Long::longValue).sum(); }

    /** Adds another pile into this one (Total is every mayor term together). */
    public void addAll(DianaStats o) {
        activeMs += o.activeMs; burrows += o.burrows; crownCoins += o.crownCoins; burrowCoins += o.burrowCoins;
        o.items.forEach((k, v) -> items.merge(k, v, Long::sum));
        o.mobs.forEach((k, v) -> mobs.merge(k, v, Long::sum));
        o.crownGains.forEach((k, v) -> crownGains.merge(k, v, Long::sum));
        o.crownMs.forEach((k, v) -> crownMs.merge(k, v, Long::sum));
        o.crownTotals.forEach((k, v) -> crownTotals.merge(k, v, Math::max));
        o.crownSources.forEach((id, m) -> m.forEach((k, v) -> crownSources.computeIfAbsent(id, x -> new LinkedHashMap<>()).merge(k, v, Long::sum)));
        o.crownSourceCounts.forEach((id, m) -> m.forEach((k, v) -> crownSourceCounts.computeIfAbsent(id, x -> new LinkedHashMap<>()).merge(k, v, Long::sum)));
        if (o.firstMs != 0 && (firstMs == 0 || o.firstMs < firstMs)) firstMs = o.firstMs;
        lastMs = Math.max(lastMs, o.lastMs);
    }

    public void addItem(String name, long n) { items.merge(name, n, Long::sum); }

    public void addCrown(String uuid, long coins, String source) {
        crownCoins += coins;
        crownGains.merge(uuid, coins, Long::sum);
        crownSources.computeIfAbsent(uuid, k -> new LinkedHashMap<>()).merge(source, coins, Long::sum);
        crownSourceCounts.computeIfAbsent(uuid, k -> new LinkedHashMap<>()).merge(source, 1L, Long::sum);
    }

    /** Gson leaves maps null when an older save file didn't have them. */
    public void fixNulls() {
        if (items == null) items = new LinkedHashMap<>();
        if (mobs == null) mobs = new LinkedHashMap<>();
        if (crownGains == null) crownGains = new LinkedHashMap<>();
        if (crownMs == null) crownMs = new LinkedHashMap<>();
        if (crownTotals == null) crownTotals = new LinkedHashMap<>();
        if (crownSources == null) crownSources = new LinkedHashMap<>();
        if (crownSourceCounts == null) crownSourceCounts = new LinkedHashMap<>();
        for (Map<String, ?> m : java.util.List.of(items, mobs, crownGains, crownMs, crownTotals, crownSources, crownSourceCounts)) {
            m.values().removeIf(java.util.Objects::isNull);
        }
    }

    public static double perHour(double amount, long activeMs) {
        return activeMs >= 60_000 ? amount / (activeMs / 3_600_000.0) : 0;
    }
}
