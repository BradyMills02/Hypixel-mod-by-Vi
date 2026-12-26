package vi.modid.greenhouse;

import com.google.gson.Gson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.SafeFiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything the greenhouse tools remember for one SkyBlock profile. */
public final class GreenhouseData {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();
    private static final int CELLS = Layout.SIZE * Layout.SIZE;
    private static final long FORGET_MS = 7 * 24 * 3_600_000L;

    /** What the Crop Diagnostics menu said about one plant. */
    public static final class Reading {
        public String name = "", status = "";
        public int stage, stages;
        /** When it runs out of water, 0 = it needs none or that isn't known. */
        public long dryAt;
        public long readAt;
        public boolean toldReady, toldDry;

        public boolean ready() { return stage >= stages && !status.equalsIgnoreCase("DEAD"); }

        public boolean dry(long now) { return dryAt > 0 && now >= dryAt; }
    }

    private static final class Saved {
        List<Layout> layouts = new ArrayList<>();
        int current;
        String open = "";
        Set<String> analyzed = new LinkedHashSet<>();
        Set<Integer> plots = new LinkedHashSet<>();
        GrowthClock clock = new GrowthClock();
        Map<String, Reading> readings = new LinkedHashMap<>();
    }

    private Saved saved = new Saved();
    private boolean[] open = allOpen();
    private Path file;
    private boolean changed;

    public static boolean[] allOpen() {
        boolean[] b = new boolean[CELLS];
        Arrays.fill(b, true);
        return b;
    }

    public void load(Path path) {
        file = path;
        changed = false;
        Saved read = SafeFiles.readJson(path, GSON, Saved.class, LOGGER);
        saved = read == null ? new Saved() : read;
        if (saved.layouts == null) saved.layouts = new ArrayList<>();
        saved.layouts.removeIf(java.util.Objects::isNull);
        for (Layout l : saved.layouts) l.tidy();
        if (saved.analyzed == null) saved.analyzed = new LinkedHashSet<>();
        if (saved.plots == null) saved.plots = new LinkedHashSet<>();
        if (saved.clock == null) saved.clock = new GrowthClock();
        if (saved.readings == null) saved.readings = new LinkedHashMap<>();
        saved.readings.values().removeIf(r -> r == null || r.name == null || r.status == null
                || System.currentTimeMillis() - r.readAt > FORGET_MS);
        if (saved.layouts.isEmpty()) saved.layouts.add(new Layout("My Greenhouse"));
        saved.current = Math.max(0, Math.min(saved.layouts.size() - 1, saved.current));
        open = allOpen();
        if (saved.open != null && saved.open.length() == CELLS) for (int i = 0; i < CELLS; i++) open[i] = saved.open.charAt(i) != '0';
    }

    /** Call after changing anything. It is written by {@link #flush}. */
    public void changed() { changed = true; }

    public void flush() {
        if (!changed || file == null) return;
        changed = false;
        StringBuilder s = new StringBuilder();
        for (boolean b : open) s.append(b ? '1' : '0');
        saved.open = s.toString();
        try {
            SafeFiles.write(file, GSON.toJson(saved));
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }

    public List<Layout> layouts() { return saved.layouts; }

    public Layout current() { return saved.layouts.get(saved.current); }

    public int index() { return saved.current; }

    public void select(int i) {
        saved.current = Math.floorMod(i, saved.layouts.size());
        changed();
    }

    /** Adds a layout and opens it. An empty one that is open now is replaced. */
    public void add(Layout l) {
        if (current().pieces.isEmpty()) saved.layouts.set(saved.current, l);
        else {
            saved.layouts.add(l);
            saved.current = saved.layouts.size() - 1;
        }
        changed();
    }

    /** Adds an empty layout and opens it. */
    public void addEmpty() {
        saved.layouts.add(new Layout("Layout " + (saved.layouts.size() + 1)));
        saved.current = saved.layouts.size() - 1;
        changed();
    }

    public void deleteCurrent() {
        saved.layouts.remove(saved.current);
        if (saved.layouts.isEmpty()) saved.layouts.add(new Layout("My Greenhouse"));
        saved.current = Math.min(saved.current, saved.layouts.size() - 1);
        changed();
    }

    /** The unlocked slots, by z * SIZE + x. Change them in place, then call {@link #changed}. */
    public boolean[] open() { return open; }

    /** The slots this layout may use. */
    public boolean[] openFor(Layout l) { return l.allSlots ? allOpen() : open; }

    public Set<String> analyzed() { return saved.analyzed; }

    /** Garden plots that have a greenhouse, by row * 5 + column. */
    public Set<Integer> plots() { return saved.plots; }

    public GrowthClock clock() { return saved.clock; }

    /** By where the plant stands. */
    public Map<String, Reading> readings() { return saved.readings; }

    /** Lets time pass: plants that were read grow one stage per cycle unless they are dry. Returns the cycles that went by. */
    public int advance(long now) {
        long next = saved.clock.next;
        int cycles = saved.clock.advance(now);
        if (cycles == 0) return 0;
        for (Reading r : saved.readings.values()) {
            if (r.status.equalsIgnoreCase("DEAD")) continue;
            for (int i = 0; i < cycles && r.stage < r.stages; i++) {
                long at = next + i * saved.clock.cycle;
                if (r.dry(at)) break;
                if (at > r.readAt) r.stage++;
            }
        }
        changed();
        return cycles;
    }
}
