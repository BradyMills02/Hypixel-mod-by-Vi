package vi.modid.foraging;

import vi.modid.tracker.IdleClock;
import vi.modid.tracker.Periods;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Foraging bookkeeping (no Minecraft code): every gain goes into the island's Session, Daily and Total piles. */
public final class ForagingTracker {
    private Periods<Map<String, ForagingStats>> periods = new Periods<>(); // Session and Daily; Total is its own file
    private final IdleClock clock = new IdleClock();
    private final Map<String, ForagingStats> total;
    private String island = "";
    private long lastActivity;
    private boolean dirty;

    public ForagingTracker(Map<String, ForagingStats> saved) {
        total = saved == null ? new LinkedHashMap<>() : saved;
        total.values().forEach(ForagingStats::fixNulls);
        load(null);
    }

    /** Takes over the saved Session and Daily (null = nothing saved). */
    public synchronized void load(Periods<Map<String, ForagingStats>> saved) {
        periods = saved == null ? new Periods<>() : saved;
        if (periods.session == null) periods.session = new LinkedHashMap<>();
        for (Map<String, ForagingStats> m : java.util.Arrays.asList(periods.session, periods.daily)) {
            if (m == null) continue;
            m.values().removeIf(java.util.Objects::isNull);
            m.values().forEach(ForagingStats::fixNulls);
        }
        roll();
    }

    public synchronized Periods<Map<String, ForagingStats>> periods() { return periods; }

    private void roll() {
        String today = LocalDate.now().toString();
        if (!today.equals(periods.day) && periods.daily != null) flush(); // held back time belongs to the old day
        if (periods.roll(today, LinkedHashMap::new)) dirty = true;
    }

    /** The foraging island you're on ("" when not on one: nothing is counted then). */
    public synchronized void setIsland(String i) { island = i; }
    public synchronized String island() { return island; }

    /** You're foraging (axe swing / log gained / tree gift). Starts or keeps the clock running. */
    public synchronized void activity(long now) { if (!island.isEmpty()) lastActivity = now; }

    public synchronized void onEvent(ForagingChat.Event e, long now) {
        if (island.isEmpty()) return;
        activity(now);
        gained(now);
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
        if (amount > 0) gained(now);
        each(now, s -> addItem(s.items, name, amount));
    }

    /** A tree gift or logs: the time held back since the last one counts. */
    private void gained(long now) {
        roll();
        addTime(clock.activity(now));
    }

    private void addTime(long ms) {
        if (ms <= 0 || island.isEmpty()) return;
        session(island).activeMs += ms;
        periods.daily.computeIfAbsent(island, k -> new ForagingStats()).activeMs += ms; // not daily(): it rolls the day
        total(island).activeMs += ms;
        dirty = true;
    }

    /** Adds the held back time to the piles, so it isn't lost on quit. */
    public synchronized void flush() { addTime(clock.take()); }

    /** Every client tick: time counts while gifts and logs keep coming. idleMs 0 = never pause. */
    public synchronized void tick(long now, long idleMs) {
        roll();
        clock.tick(now, idleMs, !island.isEmpty());
    }

    /** When you last chopped, 0 = not yet. */
    public synchronized long lastActivity() { return lastActivity; }
    public synchronized boolean isPaused(long now) { return clock.paused(now); }
    /** Time not yet added to the saved piles, for the island you're on. */
    public synchronized long pendingMs(String key, long now) { return key.equals(island) ? clock.pending(now) : 0; }
    public synchronized boolean recently(long now, long windowMs) { return lastActivity != 0 && now - lastActivity <= windowMs; }

    public synchronized ForagingStats session(String key) { return periods.session.computeIfAbsent(key, k -> new ForagingStats()); }
    public synchronized ForagingStats daily(String key) { roll(); return periods.daily.computeIfAbsent(key, k -> new ForagingStats()); }
    public synchronized ForagingStats total(String key) { return total.computeIfAbsent(key, k -> new ForagingStats()); }
    public synchronized Map<String, ForagingStats> sessionAll() { return periods.session; }
    public synchronized Map<String, ForagingStats> dailyAll() { roll(); return periods.daily; }
    public synchronized Map<String, ForagingStats> totalAll() { return total; }

    public synchronized void resetSession() {
        flush();
        periods.session = new LinkedHashMap<>();
        lastActivity = 0;
        clock.stop();
        dirty = true;
    }
    public synchronized void resetTotal(String key) { total.remove(key); dirty = true; }
    public synchronized void resetAllTotals() { total.clear(); dirty = true; }
    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    private void each(long now, Consumer<ForagingStats> f) {
        roll();
        ForagingStats a = session(island), d = daily(island), b = total(island);
        a.touch(now); d.touch(now); b.touch(now);
        f.accept(a); f.accept(d); f.accept(b);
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
