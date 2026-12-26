package vi.modid.tracker;

import java.util.function.Supplier;

/** A tracker's saved Session, Daily and Total piles. Plain fields for Gson. */
public final class Periods<T> {
    public String day = "";
    public T session, daily, total;
    /** Only for trackers with an Event view: the pile of the event with this name. */
    public String eventName;
    public T event;

    /** Starts a new Daily pile when the date changed. Session and Total are left alone. */
    public boolean roll(String today, Supplier<T> fresh) {
        if (today.equals(day) && daily != null) return false;
        day = today;
        daily = fresh.get();
        return true;
    }
}
