package vi.modid.kuudra;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.SafeFiles;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The last 50 runs, and best times and counters per tier, saved to config/skyhub_kuudra.json. No Minecraft classes. */
public final class KuudraRunStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final int KEEP = 50;
    public static final String[] TIER_ORDER = {"Basic", "Hot", "Burning", "Fiery", "Infernal", "?"};

    public static final class Run {
        public String tier = "?";
        public long at, ms;
        public String outcome = "done"; // done, failed, left
        public Map<String, Long> phases = new LinkedHashMap<>();
    }

    public static final class Tier {
        public long bestMs;
        public Map<String, Long> best = new LinkedHashMap<>();
        public int done, failed, left, timed;
        public long timedMs;

        public long average() { return timed > 0 ? timedMs / timed : 0; }
    }

    private static final class Data {
        List<Run> runs = new ArrayList<>();
        Map<String, Tier> tiers = new LinkedHashMap<>();
    }

    /** What the end of run message needs: the best before this run, and the phase that lost the most time. */
    public record Summary(long previousBestMs, long bestMs, long averageMs, boolean newBest, String slowPhase, long lostMs) {}

    private Data data = new Data();
    private Path file;

    public void load(Path path) {
        file = path;
        Data d = SafeFiles.readJson(path, GSON, Data.class, LOGGER);
        data = d == null ? new Data() : d;
        fixNulls();
    }

    private void fixNulls() {
        if (data.runs == null) data.runs = new ArrayList<>();
        data.runs.removeIf(Objects::isNull);
        for (Run r : data.runs) {
            if (r.tier == null) r.tier = "?";
            if (r.outcome == null) r.outcome = "done";
            if (r.phases == null) r.phases = new LinkedHashMap<>();
            r.phases.values().removeIf(Objects::isNull);
        }
        if (data.tiers == null) data.tiers = new LinkedHashMap<>();
        data.tiers.values().removeIf(Objects::isNull);
        for (Tier t : data.tiers.values()) {
            if (t.best == null) t.best = new LinkedHashMap<>();
            t.best.values().removeIf(v -> v == null || v <= 0);
        }
    }

    public void save() {
        if (file == null) return;
        try { SafeFiles.write(file, GSON.toJson(data)); }
        catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
    }

    public Summary add(KuudraLogic.Result result, long at) {
        Run r = new Run();
        r.tier = result.tier();
        r.at = at;
        r.ms = result.ms();
        r.outcome = switch (result.outcome()) {
            case COMPLETED -> "done";
            case FAILED -> "failed";
            case LEFT -> "left";
        };
        for (int i = 0; i < KuudraLogic.PHASES.length; i++) {
            if (result.phaseMs()[i] > 0) r.phases.put(KuudraLogic.PHASES[i], result.phaseMs()[i]);
        }
        data.runs.add(0, r);
        while (data.runs.size() > KEEP) data.runs.remove(data.runs.size() - 1);

        Tier t = data.tiers.computeIfAbsent(r.tier, k -> new Tier());
        long previous = t.bestMs;
        String slow = "";
        long lost = 0;
        boolean newBest = false;
        if (result.outcome() == KuudraLogic.Outcome.COMPLETED) {
            t.done++;
            for (Map.Entry<String, Long> e : r.phases.entrySet()) {
                Long best = t.best.get(e.getKey());
                if (best != null && e.getValue() - best > lost) {
                    lost = e.getValue() - best;
                    slow = e.getKey();
                }
                if (!r.tier.equals("?") && (best == null || e.getValue() < best)) t.best.put(e.getKey(), e.getValue());
            }
            if (r.ms > 0) {
                t.timed++;
                t.timedMs += r.ms;
                if (!r.tier.equals("?") && (t.bestMs == 0 || r.ms < t.bestMs)) {
                    t.bestMs = r.ms;
                    newBest = true;
                }
            }
        } else if (result.outcome() == KuudraLogic.Outcome.FAILED) {
            t.failed++;
        } else {
            t.left++;
        }
        save();
        return new Summary(previous, t.bestMs, t.average(), newBest, slow, lost);
    }

    public List<Run> runs() { return data.runs; }

    /** Saved numbers for a tier, or null. */
    public Tier tier(String name) { return data.tiers.get(name); }

    public long best(String tier, String phase) {
        Tier t = data.tiers.get(tier);
        if (t == null) return 0;
        Long v = t.best.get(phase);
        return v == null ? 0 : v;
    }

    public void clear() {
        data = new Data();
        save();
    }
}
