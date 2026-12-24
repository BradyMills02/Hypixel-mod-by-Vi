package vi.modid.fishing;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The fishing bookkeeping, with no Minecraft code in it. Every event goes into two piles for the current
 * bucket (area + fishing type): the session pile and the all-time pile.
 */
public final class FishingTracker {
    /** Double Hook only applies to the sea creature line that follows it within this time. */
    static final long DOUBLE_HOOK_MS = 3_000;
    /** A [Sacks] line can come in this long after you got the items, so it still counts after you leave the island. */
    static final long LATE_SACK_MS = 30_000;

    private Map<String, FishingStats> session = new LinkedHashMap<>();
    private final Map<String, FishingStats> total;
    private String bucket = "Unknown | Water";
    private long lastActivity, lastTick, doubleHookAt;
    private long leftAt; // when you left the island you fished on, 0 = still there
    private boolean dirty;

    public FishingTracker(Map<String, FishingStats> saved) {
        total = saved == null ? new LinkedHashMap<>() : saved;
        total.values().forEach(FishingStats::fixNulls);
    }

    public static String key(String area, String type) { return area + " | " + type; }
    public static String areaOf(String key) { int i = key.indexOf(" | "); return i < 0 ? key : key.substring(0, i); }
    public static String typeOf(String key) { int i = key.indexOf(" | "); return i < 0 ? "" : key.substring(i + 3); }

    /** Which area/type pile new events go into. */
    public synchronized void setBucket(String key) { bucket = key; }
    public synchronized String bucket() { return bucket; }

    // ------------------------------------------------------------------ inputs

    public synchronized void onCast(long now) { activity(now); each(now, s -> s.casts++); }

    public synchronized void onChat(FishingChat.Event e, long now) {
        switch (e.kind()) {
            case DOUBLE_HOOK -> { doubleHookAt = now; activity(now); }
            case SEA_CREATURE -> {
                long n = now - doubleHookAt <= DOUBLE_HOOK_MS ? 2 : 1;
                boolean dh = n == 2;
                doubleHookAt = 0;
                activity(now);
                each(now, s -> { s.creatures.merge(e.name(), n, Long::sum); if (dh) s.doubleHooks++; });
            }
            case COINS -> {
                activity(now);
                each(now, s -> { s.coins += e.amount(); s.treasureCatches++; s.treasureTiers.merge(e.tier(), 1L, Long::sum); });
            }
            case TREASURE -> {
                activity(now);
                each(now, s -> {
                    s.treasureCatches++;
                    s.treasure.merge(e.name(), e.amount(), Long::sum);
                    s.treasureTiers.merge(e.tier(), 1L, Long::sum);
                });
            }
            case TROPHY -> { activity(now); each(now, s -> s.trophies.merge(e.name() + "|" + e.tier(), e.amount(), Long::sum)); }
        }
    }

    /** You left the island you fished on: the fishing is over until the next cast or catch. */
    public synchronized void left(long now) { if (lastActivity != 0 && leftAt == 0) leftAt = now; }
    public synchronized boolean hasLeft() { return leftAt != 0; }

    /** An item gained (sack or inventory). Only counted while you're fishing; after leaving, only late sack lines are. */
    public synchronized void onItem(String name, long amount, boolean sack, long now, long windowMs) {
        if (!claimsLoot(now, windowMs) || leftAt != 0 && !sack) return;
        each(now, s -> addItem(s.items, name, amount));
    }

    /** Negative = SkyBlock refunded a bait it didn't spend. */
    public synchronized void onBait(String name, long used, long now) { each(now, s -> addItem(s.bait, name, used)); }

    /** Every client tick: adds time to both piles while you're actively fishing. */
    public synchronized void tick(long now, long pauseAfterMs) {
        long dt = lastTick == 0 ? 0 : Math.min(now - lastTick, 5_000);
        lastTick = now;
        if (dt <= 0 || isPaused(now, pauseAfterMs)) return;
        session(bucket).activeMs += dt;
        total(bucket).activeMs += dt;
        dirty = true;
    }

    // ------------------------------------------------------------------ state

    public synchronized boolean isPaused(long now, long pauseAfterMs) { return leftAt != 0 || !fishingRecently(now, pauseAfterMs); }
    /** When you last cast or caught something, 0 = not yet. */
    public synchronized long lastActivity() { return lastActivity; }
    /** Cast or caught something in this time, wherever you are now. */
    public synchronized boolean fishingRecently(long now, long windowMs) { return lastActivity != 0 && now - lastActivity <= windowMs; }
    /** True while sack lines are fishing loot. */
    public synchronized boolean claimsLoot(long now, long windowMs) {
        return fishingRecently(now, windowMs) && (leftAt == 0 || now - leftAt <= LATE_SACK_MS);
    }

    public synchronized FishingStats session(String key) { return session.computeIfAbsent(key, k -> new FishingStats()); }
    public synchronized FishingStats total(String key) { return total.computeIfAbsent(key, k -> new FishingStats()); }
    public synchronized Map<String, FishingStats> sessionAll() { return session; }
    public synchronized Map<String, FishingStats> totalAll() { return total; }

    public synchronized void resetSession() { session = new LinkedHashMap<>(); lastActivity = 0; }
    public synchronized void resetTotal(String key) { total.remove(key); dirty = true; }
    public synchronized void resetAllTotals() { total.clear(); dirty = true; }

    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    /** You're fishing right here, right now. */
    public synchronized void activity(long now) { lastActivity = now; leftAt = 0; }

    private void each(long now, Consumer<FishingStats> f) {
        FishingStats a = session(bucket), b = total(bucket);
        a.touch(now); b.touch(now);
        f.accept(a); f.accept(b);
        dirty = true;
    }

    /** Adds a gain, or takes away a loss (compaction in your sacks) without ever going below zero. */
    static void addItem(Map<String, Long> items, String name, long amount) {
        if (amount >= 0) { items.merge(name, amount, Long::sum); return; }
        Long have = items.get(name);
        if (have == null) return;
        if (have + amount <= 0) items.remove(name); else items.put(name, have + amount);
    }
}
