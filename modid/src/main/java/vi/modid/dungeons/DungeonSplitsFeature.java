package vi.modid.dungeons;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Setting;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/**
 * Run Splits: a live run clock with splits (blood open, blood done, boss entry, F7/M7 phases, finish), your best
 * time per split per floor, and run stats per floor (runs, best time, S+ count) saved to config/skyhub_dungeons.json.
 */
public class DungeonSplitsFeature extends DungeonFeature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public final Setting.Bool showBest = add(new Setting.Bool("show_best", "Show Best Time Next To Each Split", true));
    public final Setting.Bool endChat = add(new Setting.Bool("end_chat", "Chat Summary When The Run Ends", true));
    public final Setting.Bool hideAfter = add(new Setting.Bool("hide_after", "Hide Panel Outside Dungeons", true));
    public final Setting.Action resetBest = add(new Setting.Action("reset_best", "Best Splits & Run Stats (every floor)", "Reset", this::resetAll));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    /** Saved per floor ("F7"): best ms per split name, plus counters. */
    public static final class FloorStats {
        public Map<String, Long> best = new TreeMap<>();
        public int runs, sPlus, s;
        public long totalMs;
        public int bestScore;
    }

    private Map<String, FloorStats> floors = new TreeMap<>();
    private Path file;

    public DungeonSplitsFeature() {
        super("dungeon_splits", "Run Splits & Stats",
                "Live run clock with splits (blood open, blood done, boss, F7/M7 phases, finish), best time per split "
                        + "per floor, and runs / average / S+ count per floor.", "Run");
    }

    public void init(Path configDir) {
        file = configDir.resolve("skyhub_dungeons.json");
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            Map<String, FloorStats> m = GSON.fromJson(r, new TypeToken<Map<String, FloorStats>>() {}.getType());
            if (m != null) floors = new TreeMap<>(m);
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", file, e);
        }
    }

    public void save() {
        if (file == null) return;
        try (Writer w = Files.newBufferedWriter(file)) { GSON.toJson(floors, w); }
        catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
    }

    public FloorStats stats(String floor) { return floors.computeIfAbsent(floor.isEmpty() ? "?" : floor, k -> new FloorStats()); }

    public FloorStats peek(String floor) { return floors.get(floor); }

    public long best(String floor, String split) {
        FloorStats f = floors.get(floor);
        if (f == null || f.best == null) return 0;
        return f.best.getOrDefault(split, 0L);
    }

    private void resetAll() { floors.clear(); save(); }
}
