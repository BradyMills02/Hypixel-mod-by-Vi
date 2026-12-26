package vi.modid.hunting;

import vi.modid.core.Profiles;
import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/**
 * How many of each shard you have: syphoned into the attribute plus sitting un-syphoned in the Hunting Box.
 * Filled in by {@link ShardMenuReader} when you open /huntingbox or /am, saved to config/skyhub_shards.json.
 * Keyed by shard id (e.g. "C22").
 */
public final class ShardOwnership {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class Entry {
        public int syphoned;
        public int inBox;
        public long updatedAt;

        public int have() { return syphoned + inBox; }
    }

    private static final Map<String, Entry> DATA = new TreeMap<>();
    private static Path file;
    private static boolean dirty;

    private ShardOwnership() {}

    public static void init() { Profiles.store(ShardOwnership::saveIfDirty, ShardOwnership::load); }

    private static void load() {
        file = Profiles.file("skyhub_shards.json");
        DATA.clear();
        dirty = false;
        Map<String, Entry> m = SafeFiles.readJson(file, GSON, new TypeToken<Map<String, Entry>>() {}.getType(), LOGGER);
        if (m != null) DATA.putAll(m);
        DATA.values().removeIf(java.util.Objects::isNull);
    }

    /** Entry for a shard, created empty if we've never seen it. */
    public static Entry get(String id) { return DATA.computeIfAbsent(id, k -> new Entry()); }

    /** True once we've read this shard from a menu (or you set it by command). */
    public static boolean known(String id) {
        Entry e = DATA.get(id);
        return e != null && e.updatedAt > 0;
    }

    /** True once any shard has been read: then a shard we've never seen probably means you have none. */
    public static boolean anyKnown() {
        for (Entry e : DATA.values()) if (e.updatedAt > 0) return true;
        return false;
    }

    public static int have(String id) {
        Entry e = DATA.get(id);
        return e == null ? 0 : e.have();
    }

    public static int missing(ShardData.Shard s) {
        return Math.max(0, s.rarity.maxShards() - have(s.id));
    }

    /**
     * Sets the counts; returns true if anything changed. Pass null for a count the menu didn't show.
     *
     * Syphoning only ever takes shards out of the Hunting Box, so if the syphoned count went up and the box count
     * wasn't shown (e.g. read from /am), the box loses the same amount. Without this, syphoning 10 shards and then
     * opening /am would count those 10 twice until the next /huntingbox visit.
     */
    public static boolean set(String id, Integer syphoned, Integer inBox) {
        Entry e = get(id);
        boolean changed = e.updatedAt == 0;
        if (e.updatedAt > 0 && syphoned != null && inBox == null && syphoned > e.syphoned && e.inBox > 0) {
            e.inBox = Math.max(0, e.inBox - (syphoned - e.syphoned));
            changed = true;
        }
        if (syphoned != null && syphoned != e.syphoned) { e.syphoned = syphoned; changed = true; }
        if (inBox != null && inBox != e.inBox) { e.inBox = inBox; changed = true; }
        e.updatedAt = System.currentTimeMillis();
        if (changed) dirty = true;
        return changed;
    }

    public static void addToBox(String id, int amount) {
        Entry e = get(id);
        e.inBox += amount;
        e.updatedAt = System.currentTimeMillis();
        dirty = true;
    }

    public static void saveIfDirty() {
        if (dirty) save();
    }

    public static void save() {
        if (file == null) return;
        dirty = false;
        try {
            SafeFiles.write(file, GSON.toJson(DATA));
        } catch (Exception e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }

    public static void reset() {
        DATA.clear();
        save();
    }
}
