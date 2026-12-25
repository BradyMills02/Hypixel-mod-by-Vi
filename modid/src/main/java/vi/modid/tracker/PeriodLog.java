package vi.modid.tracker;

import java.time.LocalDate;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Session, Daily and Total of one tracker with its idle clock. Every gain goes into all three. Plain Java. */
public final class PeriodLog<T extends PeriodLog.Pile> {
    public abstract static class Pile {
        public long activeMs;
        /** Gson leaves fields null when a file doesn't have them. */
        public void fixNulls() {}
    }

    private static final long SAVE_EVERY_MS = 30_000;

    private final Supplier<T> fresh;
    private final Supplier<String> today;
    private final IdleClock clock = new IdleClock();
    private Periods<T> data = new Periods<>();
    private Runnable save = () -> {};
    private boolean dirty;
    private long lastSave;

    public PeriodLog(Supplier<T> fresh) { this(fresh, () -> LocalDate.now().toString()); }

    PeriodLog(Supplier<T> fresh, Supplier<String> today) {
        this.fresh = fresh;
        this.today = today;
        load(null);
    }

    /** Takes over what was saved (null = nothing) and how to save it from now on. */
    synchronized void bind(Periods<T> saved, Runnable saver) {
        load(saved);
        save = saver;
    }

    private void load(Periods<T> saved) {
        data = saved == null ? new Periods<>() : saved;
        if (data.session == null) data.session = fresh.get();
        if (data.total == null) data.total = fresh.get();
        if (data.daily != null) data.daily.fixNulls();
        data.session.fixNulls();
        data.total.fixNulls();
        roll();
    }

    synchronized Periods<T> data() { return data; }

    private void roll() {
        String now = today.get();
        if (!now.equals(data.day) && data.daily != null) flush(); // held back time belongs to the old day
        data.roll(now, fresh);
    }

    /** Something new for the task. */
    public synchronized void activity(long now) {
        roll();
        addTime(clock.activity(now));
    }

    /** Puts a gain (or a take back) into Session, Daily and Total. */
    public synchronized void add(Consumer<T> change) {
        roll();
        change.accept(data.session);
        change.accept(data.daily);
        change.accept(data.total);
        dirty = true;
    }

    public synchronized void tick(long now, long idleMs, boolean counting) {
        roll();
        clock.tick(now, idleMs, counting);
        if (dirty && now - lastSave >= SAVE_EVERY_MS) {
            lastSave = now;
            dirty = false;
            save.run();
        }
    }

    public synchronized T get(String view) {
        roll();
        return view.equals(Views.DAILY) ? data.daily : view.equals(Views.TOTAL) ? data.total : data.session;
    }

    public synchronized long activeMs(String view, long now) { return get(view).activeMs + clock.pending(now); }

    public synchronized boolean paused(long now) { return clock.paused(now); }

    /** A fresh Session. Daily and Total keep everything. */
    public synchronized void resetSession() {
        flush();
        data.session = fresh.get();
        clock.stop();
        dirty = false;
        save.run();
    }

    /** Adds the held back time to the piles, so it isn't lost on quit. */
    synchronized void flush() {
        addTime(clock.take());
    }

    private void addTime(long ms) {
        if (ms <= 0) return;
        data.session.activeMs += ms;
        if (data.daily != null) data.daily.activeMs += ms;
        data.total.activeMs += ms;
        dirty = true;
    }
}
