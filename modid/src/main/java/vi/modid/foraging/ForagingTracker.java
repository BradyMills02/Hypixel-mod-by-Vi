package vi.modid.foraging;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Foraging bookkeeping (no Minecraft code): every gain goes into the island's session pile and all-time pile. */
public final class ForagingTracker {
    private Map<String, ForagingStats> session = new LinkedHashMap<>();
    private final Map<String, ForagingStats> total;
    private String island = "";
    private long lastActivity, lastTick;
    private boolean dirty;

    public ForagingTracker(Map<String, ForagingStats> saved) {
        total = saved == null ? new LinkedHashMap<>() : saved;
        total.values().forEach(ForagingStats::fixNulls);
    }

    /** The foraging island you're on ("" when not on one: nothing is counted then). */
    public synchronized void setIsland(String i) { island = i; }
    public synchronized String island() { return island; }

    /** You're foraging (axe swing / log gained / tree gift). Starts or keeps the clock running. */
    public synchronized void activity(long now) { if (!island.isEmpty()) lastActivity = now; }

    public synchronized void onEvent(ForagingChat.Event e, long now) {
        if (island.isEmpty()) return;
        activity(now);
        switch (e.kind()) {
            case TREE -> each(now, s -> {
                s.gifts++;
                s.trees.merge(e.name(), 1L, Long::sum);
                s.wholeTrees.merge(e.name(), e.value() / 100.0, Double::sum);
            });
            case WHISPERS -> each(now, s -> s.whispers.merge(e.name(), (long) e.value(), Long::sum));
            case HOTF_XP -> each(now, s -> s.hotfXp += (long) e.value());
            case FORAGING_XP -> each(now, s -> s.foragingXp += (long) e.value());
            case BONUS -> each(now, s -> s.bonus.merge(e.name(), 1L, Long::sum));
            case MOB -> each(now, s -> s.mobs.merge(e.name(), 1L, Long::sum));
        }
    }

    /** An item gained; only counted on a foraging island while you're foraging. */
    public synchronized void onItem(String name, long amount, long now, long windowMs) {
        if (island.isEmpty() || !recently(now, windowMs)) return;
        each(now, s -> addItem(s.items, name, amount));
    }

    public synchronized void tick(long now, long pauseAfterMs) {
        long dt = lastTick == 0 ? 0 : Math.min(now - lastTick, 5_000);
        lastTick = now;
        if (dt <= 0 || island.isEmpty() || isPaused(now, pauseAfterMs)) return;
        session(island).activeMs += dt;
        total(island).activeMs += dt;
        dirty = true;
    }

    /** When you last chopped, 0 = not yet. */
    public synchronized long lastActivity() { return lastActivity; }
    public synchronized boolean isPaused(long now, long pauseAfterMs) { return lastActivity == 0 || now - lastActivity > pauseAfterMs; }
    public synchronized boolean recently(long now, long windowMs) { return lastActivity != 0 && now - lastActivity <= windowMs; }

    public synchronized ForagingStats session(String key) { return session.computeIfAbsent(key, k -> new ForagingStats()); }
    public synchronized ForagingStats total(String key) { return total.computeIfAbsent(key, k -> new ForagingStats()); }
    public synchronized Map<String, ForagingStats> totalAll() { return total; }

    public synchronized void resetSession() { session = new LinkedHashMap<>(); lastActivity = 0; }
    public synchronized void resetTotal(String key) { total.remove(key); dirty = true; }
    public synchronized void resetAllTotals() { total.clear(); dirty = true; }
    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    private void each(long now, Consumer<ForagingStats> f) {
        ForagingStats a = session(island), b = total(island);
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
