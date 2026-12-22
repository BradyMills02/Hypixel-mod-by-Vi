package vi.modid.hunting;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hunting > Hunting Tracker: shards caught this session, shards/hour and Bazaar value/hour.
 * Shards are counted from chat messages that name a shard (see HuntingClient), and also added to your
 * saved shard counts so the Shard Planner stays current between Hunting Box visits.
 */
public class HuntingTrackerFeature extends Feature {
    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Choice valueMode = add(new Setting.Choice("value_mode", "Value Shards At",
            List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
    public final Setting.Slider pauseAfter = add(new Setting.Slider("pause_after", "Pause After (min idle)", 3, 1, 15, 1));
    public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Max Shard Lines", 6, 0, 20, 1));
    public final Setting.Bool addToCounts = add(new Setting.Bool("add_counts", "Add Caught Shards to Shard Planner Counts", true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider hudX = inLayout(new Setting.Slider("hud_x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider hudY = inLayout(new Setting.Slider("hud_y", "Panel Y (%)", 55, 0, 100, 1));
    public final Setting.Slider hudScale = inLayout(new Setting.Slider("hud_scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Shard Chat Messages (debug)", false));
    public final Setting.Action reset = add(new Setting.Action("reset", "Session", "Reset", this::resetSession));

    private final Map<String, Integer> caught = new LinkedHashMap<>();
    private long activeMs, lastTick, lastGain;
    private int total;

    public HuntingTrackerFeature() {
        super("hunting_tracker", "Hunting Tracker",
                "Shards caught this session, shards/hour and coins/hour (Bazaar value).", Category.HUNTING);
    }

    private <S extends Setting<?>> S inLayout(S s) {
        s.setGroup(layout);
        return add(s);
    }

    public synchronized void onShard(ShardData.Shard s, int amount) {
        caught.merge(s.id, amount, Integer::sum);
        total += amount;
        lastGain = System.currentTimeMillis();
    }

    /** Adds active time while you've caught something in the last "Pause After" minutes. */
    public synchronized void tick() {
        long now = System.currentTimeMillis();
        if (lastTick != 0 && lastGain != 0 && !paused(now)) activeMs += Math.min(now - lastTick, 1000);
        lastTick = now;
    }

    private boolean paused(long now) {
        return now - lastGain > pauseAfter.get() * 60_000;
    }

    public synchronized void resetSession() {
        caught.clear();
        total = 0;
        activeMs = 0;
        lastGain = 0;
    }

    public record Line(ShardData.Shard shard, int count) {}

    public record Snapshot(int total, long activeMs, boolean paused, List<Line> lines) {
        public boolean started() { return total > 0; }
        public double perHour(double v) { return activeMs < 1000 ? 0 : v * 3_600_000.0 / activeMs; }
    }

    public synchronized Snapshot snapshot() {
        ShardData data = ShardData.get();
        List<Line> lines = new ArrayList<>();
        caught.forEach((id, n) -> {
            ShardData.Shard s = data.byId(id);
            if (s != null) lines.add(new Line(s, n));
        });
        lines.sort((a, b) -> Integer.compare(b.count(), a.count()));
        return new Snapshot(total, activeMs, lastGain == 0 || paused(System.currentTimeMillis()), lines);
    }
}
