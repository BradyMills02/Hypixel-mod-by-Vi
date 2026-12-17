package vi.modid.minions;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Every minion we've read, keyed by its block position ("x,y,z"), saved to config/skyhub_minions.json.
 * An entry is only changed by opening that minion's menu again, so moving items around never touches it.
 */
public final class MinionStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class Minion {
        public String name = "";       // "Inferno Minion"
        public String tier = "";       // "XI"
        public int x, y, z;
        public String fuel = "";       // "" = no fuel in it
        public int fuelCount;
        /** Remaining fuel time when we last read it (MinionFuel.INFINITE for permanent fuel), and when. */
        public long remainingAtRead;
        public long readAt;
        /** True if the time came from count x duration (an upper bound) instead of Hypixel's own line. */
        public boolean estimated;
        /** True if Hypixel only showed whole days, so the time could be up to a day off. */
        public boolean coarse;
        public boolean alerted;

        // ---- profit (MinionProfitClient) ----
        /** What was in the minion's storage when we last looked: item name -> count. null = never looked. */
        public Map<String, Integer> lastStorage;
        /** Items made since profitSince, found as storage going up between looks. */
        public Map<String, Long> produced = new TreeMap<>();
        public long profitSince;
        public long storageReadAt;

        void copyProfitFrom(Minion o) {
            lastStorage = o.lastStorage;
            produced = o.produced == null ? new TreeMap<>() : o.produced;
            profitSince = o.profitSince;
            storageReadAt = o.storageReadAt;
        }

        /** How long we've been watching this minion's storage. */
        public long watchedMs() { return lastStorage == null ? 0 : Math.max(0, storageReadAt - profitSince); }

        public boolean hasFuel() { return !fuel.isEmpty(); }
        public boolean infinite() { return hasFuel() && remainingAtRead == MinionFuel.INFINITE; }

        /** Fuel time left right now (0 when empty, INFINITE for permanent fuel). */
        public long remaining(long now) {
            if (!hasFuel()) return 0;
            if (infinite()) return MinionFuel.INFINITE;
            return Math.max(0, remainingAtRead - Math.max(0, now - readAt));
        }

        public String shortName() {
            String n = name.endsWith(" Minion") ? name.substring(0, name.length() - 7) : name;
            return tier.isEmpty() ? n : n + " " + tier;
        }
    }

    private static final Map<String, Minion> DATA = new TreeMap<>();
    private static Path file;

    private MinionStore() {}

    public static String key(int x, int y, int z) { return x + "," + y + "," + z; }

    public static void init(Path configDir) {
        file = configDir.resolve("skyhub_minions.json");
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            Map<String, Minion> m = GSON.fromJson(r, new TypeToken<Map<String, Minion>>() {}.getType());
            if (m != null) DATA.putAll(m);
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", file, e);
        }
    }

    public static Minion get(String key) { return DATA.get(key); }

    /** Stores a fresh reading, keeping the profit history of the same minion at that spot. */
    public static void put(String key, Minion m) {
        Minion old = DATA.get(key);
        if (old != null && old != m && old.name.equals(m.name)) m.copyProfitFrom(old);
        DATA.put(key, m);
    }

    /** The minion at this spot, created if new (or replaced if a different minion now stands there). */
    public static Minion getOrCreate(String key, String name, String tier) {
        Minion m = DATA.get(key);
        if (m == null || !m.name.equals(name)) {
            m = new Minion();
            String[] p = key.split(",");
            m.x = Integer.parseInt(p[0]); m.y = Integer.parseInt(p[1]); m.z = Integer.parseInt(p[2]);
            m.name = name;
            DATA.put(key, m);
        }
        m.tier = tier;
        return m;
    }

    /** Forgets every minion's profit history (fuel is kept). */
    public static void resetProfit() {
        for (Minion m : DATA.values()) { m.lastStorage = null; m.produced = new TreeMap<>(); m.profitSince = 0; m.storageReadAt = 0; }
        save();
    }

    public static boolean isEmpty() { return DATA.isEmpty(); }

    /** All minions, the one running out soonest first; empty ones first of all, permanent fuel last. */
    public static List<Minion> sorted(long now) {
        List<Minion> out = new ArrayList<>(DATA.values());
        out.sort(Comparator.comparingLong((Minion m) -> m.remaining(now)).thenComparing(Minion::shortName));
        return out;
    }

    public static List<Minion> all() { return new ArrayList<>(DATA.values()); }

    public static void clear() {
        DATA.clear();
        save();
    }

    public static void save() {
        if (file == null) return;
        try (Writer w = Files.newBufferedWriter(file)) {
            GSON.toJson(DATA, w);
        } catch (Exception e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }
}
