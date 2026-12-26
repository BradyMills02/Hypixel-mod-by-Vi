package vi.modid.minions;

import vi.modid.core.Profiles;
import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Every minion we've read, keyed by its block position ("x,y,z"), saved per SkyBlock profile in skyhub_minions.json.
 * An entry is only changed by opening that minion's menu again, so moving items around never touches it.
 */
public final class MinionStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class Minion {
        /** Fewer items than before are only believed after this long, see {@link #look}. */
        private static final long SETTLE_MS = 1000;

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
        /** Set by "Forget All Fuel Data": left out of the fuel list until its menu is read again. */
        public boolean fuelForgotten;

        // ---- profit (MinionProfitClient) ----
        /** What was in the minion's storage when we last looked: item name -> count. null = never looked. */
        public Map<String, Integer> lastStorage;
        /** Items made since profitSince, found as storage going up between looks. */
        public Map<String, Long> produced = new TreeMap<>();
        public long profitSince;
        public long storageReadAt;
        /** What is left while we don't believe a drop yet, and when it last dropped. */
        private transient Map<String, Integer> dropped;
        private transient long droppedAt;

        void copyProfitFrom(Minion o) {
            lastStorage = o.lastStorage;
            produced = o.produced == null ? new TreeMap<>() : o.produced;
            profitSince = o.profitSince;
            storageReadAt = o.storageReadAt;
            dropped = o.dropped;
            droppedAt = o.droppedAt;
        }

        /**
         * Compares its storage with the last look and counts what it made since. Returns true if there is something
         * new to save. Fewer items can mean you collected them, but also that the menu is still filling in, or that
         * Hypixel is about to put back an item you clicked. Those come back, and must not count as made.
         */
        public boolean look(Map<String, Integer> storage, long now) {
            if (lastStorage == null) {
                profitSince = now; // first look: just remember what's there
            } else {
                if (MinionOutput.lost(lastStorage, storage)) {
                    if (dropped == null || MinionOutput.lost(dropped, storage)) droppedAt = now;
                    dropped = storage;
                    if (now - droppedAt < SETTLE_MS) return false;
                }
                if (now - profitSince >= SETTLE_MS)
                    MinionOutput.between(lastStorage, storage).forEach((item, n) -> produced.merge(item, n, Long::sum));
            }
            boolean changed = !storage.equals(lastStorage);
            dropped = null;
            lastStorage = storage;
            storageReadAt = now;
            return changed;
        }

        /** Its menu, open since then, was closed. Items that went after we had seen them were collected. */
        public boolean closed(long opened) {
            boolean collected = dropped != null && storageReadAt >= opened;
            if (collected) lastStorage = dropped;
            dropped = null;
            return collected;
        }

        /** How long we've been watching this minion's storage. */
        public long watchedMs() { return lastStorage == null ? 0 : Math.max(0, storageReadAt - profitSince); }

        /** When its menu was last read, 0 if that was forgotten. */
        long lastOpened() { return Math.max(readAt, storageReadAt); }

        /** False if its menu was only opened while the fuel tracker was off, so we can't tell what is in it. */
        public boolean fuelRead() { return readAt > 0; }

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

    public static void init() { Profiles.store(MinionStore::save, MinionStore::load); }

    private static void load() {
        file = Profiles.file("skyhub_minions.json");
        DATA.clear();
        Map<String, Minion> m = SafeFiles.readJson(file, GSON, new TypeToken<Map<String, Minion>>() {}.getType(), LOGGER);
        if (m != null) DATA.putAll(m);
        DATA.values().removeIf(java.util.Objects::isNull);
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

    /** All minions, the one running out soonest first; empty ones first of all, permanent fuel and unread ones last. */
    public static List<Minion> sorted(long now) {
        List<Minion> out = new ArrayList<>(DATA.values());
        out.removeIf(m -> m.fuelForgotten);
        out.sort(Comparator.comparing((Minion m) -> !m.fuelRead()).thenComparingLong(m -> m.remaining(now)).thenComparing(Minion::shortName));
        return out;
    }

    public static List<Minion> all() { return new ArrayList<>(DATA.values()); }

    /** Forgets one minion completely, fuel and profit. If it is still there, opening it starts again from nothing. */
    static void forget(String key) {
        DATA.remove(key);
        save();
    }

    /** Forgets every minion's fuel (profit history is kept). Each one is listed again once you open it. */
    public static void clearFuel() {
        for (Minion m : DATA.values()) {
            m.fuel = "";
            m.fuelCount = 0;
            m.remainingAtRead = 0;
            m.readAt = 0;
            m.estimated = m.coarse = m.alerted = false;
            m.fuelForgotten = true;
        }
        save();
    }

    public static void save() {
        if (file == null) return;
        try {
            SafeFiles.write(file, GSON.toJson(DATA));
        } catch (Exception e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }
}
