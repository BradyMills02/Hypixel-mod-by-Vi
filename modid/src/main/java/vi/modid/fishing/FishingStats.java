package vi.modid.fishing;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One pile of fishing numbers for one area + fishing type (e.g. "Crimson Isle | Trophy Fish").
 * The tracker keeps one per area/type for the session (in memory) and one for all time (config/skyhub_fishing.json).
 * Plain fields so Gson can save it.
 */
public final class FishingStats {
    public long activeMs;        // time spent fishing (idle time excluded)
    public long casts;           // times you threw your rod
    public long doubleHooks;
    public long coins;           // coins from GOOD/GREAT/OUTSTANDING CATCH lines
    public long treasureCatches; // GOOD/GREAT/OUTSTANDING CATCH lines (coins and items)
    public Map<String, Long> creatures = new LinkedHashMap<>(); // sea creature -> times caught
    public Map<String, Long> items = new LinkedHashMap<>();     // item -> amount gained (sacks + inventory)
    public Map<String, Long> treasure = new LinkedHashMap<>();  // treasure item -> times found
    public Map<String, Long> treasureTiers = new LinkedHashMap<>(); // GOOD/GREAT/OUTSTANDING -> times
    public Map<String, Long> trophies = new LinkedHashMap<>();  // "Name|TIER" -> times caught
    public Map<String, Long> bait = new LinkedHashMap<>();      // bait name -> amount used
    public long firstMs, lastMs;

    public void touch(long now) {
        if (firstMs == 0) firstMs = now;
        lastMs = now;
    }

    public boolean started() { return firstMs != 0; }

    public long creatureTotal() { return sum(creatures); }
    public long baitTotal() { return sum(bait); }
    public long trophyTotal() { return sum(trophies); }

    static long sum(Map<String, Long> m) { return m.values().stream().mapToLong(Long::longValue).sum(); }

    public void fixNulls() {
        if (creatures == null) creatures = new LinkedHashMap<>();
        if (items == null) items = new LinkedHashMap<>();
        creatures.values().removeIf(java.util.Objects::isNull);
        items.values().removeIf(java.util.Objects::isNull);
        if (treasure == null) treasure = new LinkedHashMap<>();
        if (treasureTiers == null) treasureTiers = new LinkedHashMap<>();
        if (trophies == null) trophies = new LinkedHashMap<>();
        if (bait == null) bait = new LinkedHashMap<>();
    }

    /** Adds another pile into this one (used for the "All areas" view). */
    public void addAll(FishingStats o) {
        activeMs += o.activeMs; casts += o.casts; doubleHooks += o.doubleHooks; coins += o.coins;
        treasureCatches += o.treasureCatches;
        o.creatures.forEach((k, v) -> creatures.merge(k, v, Long::sum));
        o.items.forEach((k, v) -> items.merge(k, v, Long::sum));
        o.treasure.forEach((k, v) -> treasure.merge(k, v, Long::sum));
        o.treasureTiers.forEach((k, v) -> treasureTiers.merge(k, v, Long::sum));
        o.trophies.forEach((k, v) -> trophies.merge(k, v, Long::sum));
        o.bait.forEach((k, v) -> bait.merge(k, v, Long::sum));
        if (o.firstMs != 0 && (firstMs == 0 || o.firstMs < firstMs)) firstMs = o.firstMs;
        lastMs = Math.max(lastMs, o.lastMs);
    }
}
