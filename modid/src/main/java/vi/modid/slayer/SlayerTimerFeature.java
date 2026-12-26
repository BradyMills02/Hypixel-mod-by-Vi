package vi.modid.slayer;

import vi.modid.core.Profiles;
import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/**
 * Slayer Boss Timer: how long each boss takes from spawn to kill, your best per boss (saved), session average,
 * bosses per hour, and an alert when your boss spawns. Reads Hypixel's slayer chat lines and the sidebar.
 */
public class SlayerTimerFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Bool spawnAlert = add(new Setting.Bool("spawn_alert", "Alert When Your Boss Spawns", true));
    public final Setting.Bool killChat = add(new Setting.Bool("kill_chat", "Chat Line With Kill Time", true));
    public final Setting.Action resetSession = add(new Setting.Action("reset_session", "Session Numbers", "Reset", this::resetSession));
    public final Setting.Action resetBest = add(new Setting.Action("reset_best", "Best Times (every boss)", "Reset", this::resetBest).askFirst());
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 60, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Slayer Chat & Sidebar Lines (debug)", false));

    /** Best spawn-to-kill time per boss name ("Revenant Horror IV"), in ms. */
    private final Map<String, Long> best = new TreeMap<>();
    private Path file;

    // session
    public int kills, fails;
    public long killTimeSum, sessionStart, lastKillMs;
    private static final long IDLE_MS = 5 * 60_000;
    private long activeMs, lastEvent, lastTick;

    /** Session time for kills per hour: it stops after five minutes with no quest, kill or fail. */
    public void tickClock(long now) {
        long dt = Math.min(now - lastTick, 5_000);
        lastTick = now;
        if (sessionStart > 0 && now - lastEvent <= IDLE_MS) activeMs += dt;
    }

    public long activeMs() { return activeMs; }

    /** The quest moved on (or the boss is alive), so you are not idle. */
    public void noteActivity(long now) { lastEvent = now; }

    public SlayerTimerFeature() {
        super("slayer_timer", "Slayer Boss Timer",
                "Spawn-to-kill time for every slayer boss, best per boss, session average, bosses/hour and a spawn alert.",
                Category.COMBAT, "Slayers");
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    public void init() { Profiles.store(this::save, this::load); }

    private void load() {
        file = Profiles.file("skyhub_slayer.json");
        best.clear();
        resetSession();
        Map<String, Long> m = SafeFiles.readJson(file, GSON, new TypeToken<Map<String, Long>>() {}.getType(), LOGGER);
        if (m != null) m.forEach((boss, ms) -> { if (ms != null) best.put(boss, ms); });
    }

    private void save() {
        if (file == null) return;
        try { SafeFiles.write(file, GSON.toJson(best)); }
        catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
    }

    /** Records a kill. Returns true if it is a new best for that boss. */
    public boolean recordKill(String boss, long ms, long now) {
        if (sessionStart == 0) sessionStart = now;
        lastEvent = now;
        kills++;
        killTimeSum += ms;
        lastKillMs = ms;
        Long b = best.get(boss);
        if (b == null || ms < b) {
            best.put(boss, ms);
            save();
            return b != null;
        }
        return false;
    }

    public void recordFail(long now) { if (sessionStart == 0) sessionStart = now; lastEvent = now; fails++; }

    public long best(String boss) { return best.getOrDefault(boss, 0L); }

    public void noteQuestStart(long now) { if (sessionStart == 0) sessionStart = now; lastEvent = now; }

    public void resetSession() { kills = 0; fails = 0; killTimeSum = 0; sessionStart = 0; lastKillMs = 0; activeMs = 0; lastEvent = 0; }

    public void resetBest() { best.clear(); save(); }
}
