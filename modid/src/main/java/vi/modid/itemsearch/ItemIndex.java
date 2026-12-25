package vi.modid.itemsearch;

import com.google.gson.Gson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.SafeFiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Every item the mod has seen, kept place by place and saved to disk. No game classes, so it can be tested alone. */
public final class ItemIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();
    /** An unchanged place is only written again for its "last seen" time this often. */
    private static final long SEEN_SAVE_MS = 60_000, SAVE_GAP_MS = 5_000;
    /** Keys made from a name, for items with no SkyBlock id. */
    public static final String NAME_PREFIX = "NAME:";

    public enum Kind { INVENTORY, ARMOR, ENDER_CHEST, BACKPACK, SACK, CHEST, WARDROBE, ACCESSORY_BAG, VAULT }

    public static final class Item {
        public String key, name, icon, skin; // icon: vanilla item id, skin: head texture or null
        public long count;

        public Item(String key, String name, String icon, String skin, long count) {
            this.key = key;
            this.name = name;
            this.icon = icon;
            this.skin = skin;
            this.count = count;
        }
    }

    public static final class Place {
        public Kind kind;
        public String label;
        public long seen;
        public int[] pos, pos2; // island chest blocks, else null
        public List<Item> items = new ArrayList<>();

        public Place(Kind kind, String label) {
            this.kind = kind;
            this.label = label;
        }

        /** True for the two places read straight from the player. */
        public boolean live() { return kind == Kind.INVENTORY || kind == Kind.ARMOR; }
    }

    public record Hit(String placeId, Place place, long count) {}

    public record Found(Item item, long total, List<Hit> hits) {}

    private static final class Data { Map<String, Place> places = new LinkedHashMap<>(); }

    private Data data = new Data();
    private Path file;
    private boolean dirty;
    private long savedAt;
    private long version;

    public void load(Path path) {
        file = path;
        Data read = SafeFiles.readJson(path, GSON, Data.class, LOGGER);
        data = new Data();
        if (read == null || read.places == null) return;
        read.places.forEach((id, p) -> {
            if (p == null || p.kind == null || p.label == null || p.items == null) return;
            p.items.removeIf(i -> i == null || i.key == null || i.name == null);
            data.places.put(id, p);
        });
        version++;
    }

    /** Goes up every time the contents change, so screens know to rebuild. */
    public long version() { return version; }

    public Place place(String id) { return data.places.get(id); }

    public Map<String, Place> places() { return data.places; }

    /** Replaces what a place holds with what was just seen there. */
    public void put(String id, Place fresh, long now) {
        fresh.items = merge(fresh.items);
        fresh.seen = now;
        Place old = data.places.get(id);
        boolean changed = old == null || !signature(old).equals(signature(fresh));
        if (!changed && now - old.seen < SEEN_SAVE_MS) return;
        data.places.put(id, fresh);
        dirty = true;
        if (changed) version++;
    }

    public void forget(String id) {
        if (data.places.remove(id) == null) return;
        dirty = true;
        version++;
    }

    public void forgetAll() {
        if (data.places.isEmpty()) return;
        data.places.clear();
        dirty = true;
        version++;
    }

    private static String signature(Place p) {
        StringBuilder b = new StringBuilder(p.label);
        for (Item i : p.items) b.append('|').append(i.key).append('=').append(i.count).append(i.name);
        return b.toString();
    }

    /** Adds up stacks of the same item. */
    public static List<Item> merge(List<Item> stacks) {
        Map<String, Item> m = new LinkedHashMap<>();
        for (Item i : stacks) {
            if (i.count <= 0) continue;
            Item have = m.get(i.key);
            if (have == null) m.put(i.key, new Item(i.key, i.name, i.icon, i.skin, i.count));
            else have.count += i.count;
        }
        return new ArrayList<>(m.values());
    }

    /** An item's key, with name keys turned into SkyBlock ids where the item list knows the name. */
    private static String resolve(Item i, Function<String, String> idByName) {
        if (!i.key.startsWith(NAME_PREFIX)) return i.key;
        String id = idByName.apply(i.name);
        return id != null ? id : i.key;
    }

    /** Items whose name has every word of the query, by name, each with the places it was seen. */
    public List<Found> search(String query, Function<String, String> idByName) {
        String[] words = query.toLowerCase(java.util.Locale.ROOT).trim().split("\\s+");
        Map<String, Item> first = new LinkedHashMap<>();
        Map<String, List<Hit>> hits = new LinkedHashMap<>();
        data.places.forEach((id, p) -> {
            for (Item i : p.items) {
                String name = i.name.toLowerCase(java.util.Locale.ROOT);
                boolean ok = true;
                for (String w : words) ok &= name.contains(w);
                if (!ok) continue;
                String key = resolve(i, idByName);
                first.putIfAbsent(key, i);
                hits.computeIfAbsent(key, k -> new ArrayList<>()).add(new Hit(id, p, i.count));
            }
        });
        List<Found> out = new ArrayList<>();
        first.forEach((key, i) -> {
            List<Hit> h = hits.get(key);
            h.sort(Comparator.comparingLong(Hit::count).reversed());
            long total = 0;
            for (Hit hit : h) total += hit.count();
            out.add(new Found(new Item(key, i.name, i.icon, i.skin, total), total, h));
        });
        out.sort(Comparator.comparing((Found f) -> f.item().name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** How many of each item key are stored away: every place except the two read live from the player. */
    public Map<String, Long> storedCounts(Function<String, String> idByName) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (Place p : data.places.values()) {
            if (p.live()) continue;
            for (Item i : p.items) m.merge(resolve(i, idByName), i.count, Long::sum);
        }
        return m;
    }

    /** Writes the file if something changed, not more than every few seconds unless forced. */
    public void flush(long now, boolean force) {
        if (file == null || !dirty || !force && now - savedAt < SAVE_GAP_MS) return;
        savedAt = now;
        try {
            SafeFiles.write(file, GSON.toJson(data));
            dirty = false;
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }
}
