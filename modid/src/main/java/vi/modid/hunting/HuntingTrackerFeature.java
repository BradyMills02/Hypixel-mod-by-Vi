package vi.modid.hunting;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.tracker.PeriodLog;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerFiles;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;

import java.nio.file.Path;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hunting > Hunting Tracker: shards caught (Session, Daily and Total), shards/hour and Bazaar value/hour.
 * Shards are counted from chat messages that name a shard (see HuntingClient), and also added to your
 * saved shard counts so the Shard Planner stays current between Hunting Box visits.
 */
public class HuntingTrackerFeature extends Feature {
    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Choice valueMode = add(new Setting.Choice("value_mode", "Value Shards At",
            List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
    public final Setting.Slider idle = add(TrackerUi.idleSlider());
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    public final ResetArm resetArm = new ResetArm();
    public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Max Shard Lines", 6, 0, 20, 1));
    public final Setting.Bool addToCounts = add(new Setting.Bool("add_counts", "Add Caught Shards to Shard Planner Counts", true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider hudX = inLayout(new Setting.Slider("hud_x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider hudY = inLayout(new Setting.Slider("hud_y", "Panel Y (%)", 55, 0, 100, 1));
    public final Setting.Slider hudScale = inLayout(new Setting.Slider("hud_scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Shard Chat Messages (debug)", false));
    public final Setting.Action reset = add(new Setting.Action("reset", "Session", "Reset", this::resetSession));

    public static final class Pile extends PeriodLog.Pile {
        public Map<String, Integer> caught = new LinkedHashMap<>(); // shard id -> amount

        @Override public void fixNulls() {
            if (caught == null) caught = new LinkedHashMap<>();
            caught.values().removeIf(java.util.Objects::isNull);
        }
    }

    private final PeriodLog<Pile> log = new PeriodLog<>(Pile::new);

    public HuntingTrackerFeature() {
        super("hunting_tracker", "Hunting Tracker",
                "Shards caught this session, shards/hour and coins/hour (Bazaar value).", Category.HUNTING);
    }

    private <S extends Setting<?>> S inLayout(S s) {
        s.setGroup(layout);
        return add(s);
    }

    public void init(Path configDir) {
        TrackerFiles.bind(log, configDir.resolve("skyhub_hunting_periods.json"), Pile.class);
    }

    public void onShard(ShardData.Shard s, int amount) {
        log.activity(System.currentTimeMillis());
        log.add(p -> p.caught.merge(s.id, amount, Integer::sum));
    }

    /** Time counts while you've caught something in the last "Pause When Idle" minutes. */
    public void tick() {
        log.tick(System.currentTimeMillis(), TrackerUi.ms(idle), isEnabled());
    }

    public void resetSession() { log.resetSession(); }

    public record Line(ShardData.Shard shard, int count) {}

    public record Snapshot(int total, long activeMs, boolean paused, List<Line> lines) {
        public boolean started() { return total > 0; }
    }

    /** The numbers for the view the panel shows. */
    public Snapshot snapshot() { return snapshot(view.get()); }

    public Snapshot snapshot(String v) {
        long now = System.currentTimeMillis();
        ShardData data = ShardData.get();
        List<Line> lines = new ArrayList<>();
        int total = 0;
        for (var e : log.get(v).caught.entrySet()) {
            total += e.getValue();
            ShardData.Shard s = data.byId(e.getKey());
            if (s != null) lines.add(new Line(s, e.getValue()));
        }
        lines.sort((a, b) -> Integer.compare(b.count(), a.count()));
        return new Snapshot(total, log.activeMs(v, now), log.paused(now), lines);
    }
}
