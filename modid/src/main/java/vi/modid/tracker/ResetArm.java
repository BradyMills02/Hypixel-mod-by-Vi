package vi.modid.tracker;

/** "Reset Session", then "Confirm Reset": the second click must come between half a second and 4 seconds later. */
public final class ResetArm {
    static final long IGNORE_MS = 500, WINDOW_MS = 4_000;
    private long armedAt;

    public boolean armed(long now) { return armedAt != 0 && now - armedAt < WINDOW_MS; }

    /** True if this click should do the reset. */
    public boolean click(long now) {
        if (!armed(now)) {
            armedAt = now;
            return false;
        }
        if (now - armedAt < IGNORE_MS) return false;
        armedAt = 0;
        return true;
    }

    public void clear() { armedAt = 0; }
}
