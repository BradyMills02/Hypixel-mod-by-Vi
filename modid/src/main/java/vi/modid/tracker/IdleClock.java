package vi.modid.tracker;

/**
 * "Pause When Idle": time counts only while something new for the task keeps arriving. Time since the last new thing
 * is held back, joins the total at the next one, and is dropped if the gap gets longer than the limit. Plain Java.
 */
public final class IdleClock {
    private long limit, lastActivity, lastTick, pending;

    /** Every tick. limitMs 0 = never pause. counting = false while time must not run (off the island). */
    public void tick(long now, long limitMs, boolean counting) {
        limit = limitMs;
        long dt = Math.max(0, Math.min(now - lastTick, 5_000));
        lastTick = now;
        if (lastActivity == 0) return;
        if (idle(now)) pending = 0;
        else if (counting) pending += dt;
    }

    /** Something new for the task. Returns the time that now counts for good. */
    public long activity(long now) {
        if (lastActivity == 0) lastTick = now;
        if (idle(now)) pending = 0;
        lastActivity = now;
        return take();
    }

    /** Hands over the held back time, so it can be added before a pile is replaced or saved. */
    public long take() {
        long t = pending;
        pending = 0;
        return t;
    }

    /** Held back time that the panel shows on top of the saved time. */
    public long pending(long now) { return idle(now) ? 0 : pending; }

    /** Not counting: nothing new yet, or nothing new for too long. */
    public boolean paused(long now) { return lastActivity == 0 || idle(now); }

    /** Stops until the next new thing. */
    public void stop() { lastActivity = 0; pending = 0; }

    private boolean idle(long now) { return limit > 0 && lastActivity != 0 && now - lastActivity > limit; }
}
