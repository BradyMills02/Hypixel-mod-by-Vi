package vi.modid.itemsearch;

import com.google.gson.Gson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.SafeFiles;
import vi.modid.lodestone.sacks.SackMessages;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Every item the mod has seen, kept place by place and saved to disk. No game classes, so it can be tested alone. */
public final class ItemIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();
    /** An unchanged place is only written again for its "last seen" time this often. */
    private static final long SEEN_SAVE_MS = 60_000, SAVE_GAP_MS = 5_000;
    /** Keys made from a name, for items with no SkyBlock id. */
    public static final String NAME_PREFIX = "NAME:";
    private static final Pattern GEM_NAME = Pattern.compile("^(Rough|Flawed|Fine|Flawless|Perfect) ([A-Za-z]+) Gemstone$");

    public enum Kind { INVENTORY, ARMOR, ENDER_CHEST, BACKPACK, SACK, CHEST, WARDROBE, ACCESSORY_BAG, VAULT }

    public static final class Item {
        public String key, name, icon, skin; // icon: vanilla item id, skin: head texture or null
        public long count;
        /** The coloured name and lore lines with colour codes, for the search tooltip. Null if not seen. */
        public String styled;
        public List<String> lore;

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
        /** A sack known only from chat messages, so it may hold more than listed. */
        public boolean partial;
        /** A sack whose chat messages left items out, so a count may be off. */
        public boolean unsure;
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

    private static final class Data {
        /** The profile the places belong to, null until Hypixel has said. */
        String profile;
        Map<String, Place> places = new LinkedHashMap<>();
        long lastSackMessage;
        /** The other profiles' places, waiting for a switch back. */
        Map<String, Data> others = new LinkedHashMap<>();
    }

    /** A sack count change seen by some other way than a [Sacks] message, which may repeat it. */
    private record Seen(String name, long diff, long at) {}

    // not saved: they only matter until the next [Sacks] message, at most half a minute or so away
    private final List<Seen> revealed = new ArrayList<>(); // changes noticed by reading an already known sack menu
    private final List<Seen> moved = new ArrayList<>();    // "Moved ... from your Sacks" lines already applied
    private final Map<String, Long> firstRead = new LinkedHashMap<>(); // sack -> when its menu was first read

    private Data data = new Data();
    private Path file;
    private boolean dirty;
    private long savedAt;
    private long version;

    public void load(Path path) {
        file = path;
        Data read = SafeFiles.readJson(path, GSON, Data.class, LOGGER);
        data = new Data();
        clearRecent();
        if (read == null || read.places == null) return;
        data = clean(read);
        data.profile = read.profile;
        if (read.others != null) {
            read.others.forEach((id, d) -> { if (d != null && d.places != null) data.others.put(id, clean(d)); });
        }
        version++;
    }

    private static Data clean(Data read) {
        Data out = new Data();
        out.lastSackMessage = read.lastSackMessage;
        read.places.forEach((id, p) -> {
            if (p == null || p.kind == null || p.label == null || p.items == null) return;
            p.items.removeIf(i -> i == null || i.key == null || i.name == null);
            if (p.pos != null && p.pos.length != 3) p.pos = null; // a hand edited file
            if (p.pos2 != null && p.pos2.length != 3) p.pos2 = null;
            out.places.put(id, p);
        });
        return out;
    }

    /**
     * Which SkyBlock profile is being played. Each has its own places. What was saved before any profile was known
     * belongs to the first one seen.
     */
    public void profile(String id) {
        if (id.equals(data.profile)) return;
        if (data.profile != null) {
            Data next = data.others.remove(id);
            if (next == null) next = new Data();
            next.others = data.others;
            data.others = new LinkedHashMap<>();
            next.others.put(data.profile, data);
            data = next;
            clearRecent();
            version++;
        }
        data.profile = id;
        dirty = true;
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
        clearRecent();
        if (!data.others.isEmpty()) {
            data.others.clear();
            dirty = true;
        }
        if (data.places.isEmpty()) return;
        data.places.clear();
        dirty = true;
        version++;
    }

    private static String signature(Place p) {
        StringBuilder b = new StringBuilder(p.label).append(p.partial).append(p.unsure);
        for (Item i : p.items) b.append('|').append(i.key).append('=').append(i.count).append(i.name);
        return b.toString();
    }

    // ------------------------------------------------------------ sacks
    // Hypixel keeps one count per item, however many sacks list it, so an item is only ever held by one sack place.

    /** When the last [Sacks] chat message arrived, 0 if never. */
    public long lastSackMessage() { return data.lastSackMessage; }

    /**
     * Takes in what a sack menu shows. fresh.items holds one entry per item read, including empty ones (count 0).
     * whole: these are all the sack's items. Otherwise (filtered view, or only the slots that just changed) the rest
     * of the sack is left as it was.
     */
    public void putSack(String id, Place fresh, boolean whole, long now) {
        if (fresh.items.isEmpty()) return; // nothing readable: the menu has not loaded
        String sack = sackName(fresh.label);
        String oldId = findSack(sack);
        Place old = oldId == null ? null : data.places.get(oldId);
        boolean first = old == null || old.partial;
        if (first) firstRead.put(sack, now);
        List<Item> listed = fresh.items;
        Set<String> keys = new HashSet<>(), names = new HashSet<>();
        for (Item i : listed) {
            keys.add(i.key);
            names.add(norm(i.name));
        }
        if (!first) {
            Map<String, List<Item>> byKey = new HashMap<>(), byName = new HashMap<>();
            for (Place p : data.places.values()) {
                if (p.kind != Kind.SACK) continue;
                for (Item have : p.items) {
                    byKey.computeIfAbsent(have.key, k -> new ArrayList<>(1)).add(have);
                    byName.computeIfAbsent(norm(have.name), k -> new ArrayList<>(1)).add(have);
                }
            }
            for (Item i : listed) {
                Set<Item> had = new HashSet<>(byKey.getOrDefault(i.key, List.of()));
                had.addAll(byName.getOrDefault(norm(i.name), List.of()));
                long before = 0;
                for (Item have : had) before += have.count;
                if (before != i.count) revealed.add(new Seen(norm(i.name), i.count - before, now));
            }
        }
        data.places.forEach((otherId, p) -> {
            if (p.kind == Kind.SACK && !otherId.equals(oldId)
                    && p.items.removeIf(have -> keys.contains(have.key) || names.contains(norm(have.name)))) dirty = true;
        });
        data.places.entrySet().removeIf(e -> e.getValue().kind == Kind.SACK && e.getValue().partial
                && e.getValue().items.isEmpty() && !e.getKey().equals(oldId));
        if (whole) {
            fresh.partial = fresh.unsure = false;
        } else {
            List<Item> all = new ArrayList<>();
            if (old != null) {
                for (Item have : old.items) if (!keys.contains(have.key) && !names.contains(norm(have.name))) all.add(have);
            }
            all.addAll(listed);
            fresh.items = all;
            fresh.partial = old == null || old.partial;
            fresh.unsure = old != null && old.unsure;
        }
        if (oldId != null && !oldId.equals(id)) data.places.remove(oldId);
        put(id, fresh, now);
    }

    /**
     * Applies one [Sacks] message.
     *
     * A message covers the last windowMs, which can start before a change was already counted another way:
     * <ul>
     * <li>A menu read is always the truth. If one inside the window showed a change that fits inside the message's own
     * (same direction, not bigger), that part is not added again. Any other difference is taken to be old news, from
     * messages that were missed, and the whole message is added. So after a read a count only ever moves by what the
     * message says.</li>
     * <li>A sack first opened inside the window: there is nothing to compare with, so its lines are skipped. A count
     * can then miss a few seconds until the sack is opened again, but is never counted twice.</li>
     * <li>A "Moved ... from your Sacks" line inside the window was already applied, so it is taken back out.</li>
     * </ul>
     */
    public void sackMessage(SackLines.Parsed message, long windowMs, long now, Function<String, String> idByName) {
        long start = now - windowMs - 1_000; // the shown seconds are rounded
        Map<String, SackLines.Change> net = new LinkedHashMap<>();
        for (SackLines.Change c : message.changes()) {
            net.merge(norm(c.name()), c, (a, b) -> {
                List<String> sacks = new ArrayList<>(a.sacks());
                b.sacks().forEach(s -> { if (!sacks.contains(s)) sacks.add(s); });
                return new SackLines.Change(a.name(), a.delta() + b.delta(), sacks);
            });
        }
        net.forEach((name, c) -> {
            long delta = c.delta();
            for (Seen s : moved) if (s.at >= start && s.name.equals(name)) delta -= s.diff;
            String key = keyFor(c.name(), idByName);
            String holder = holder(key, c.name());
            List<String> sacks = new ArrayList<>(c.sacks());
            if (holder != null) sacks.add(data.places.get(holder).label);
            for (String s : sacks) {
                Long read = firstRead.get(sackName(s));
                if (read != null && read >= start) return;
            }
            long shown = 0;
            for (Seen s : revealed) if (s.at >= start && s.name.equals(name)) shown += s.diff;
            if (Long.signum(shown) == Long.signum(delta) && Math.abs(shown) <= Math.abs(delta)) delta -= shown;
            change(holder, key, c, delta, now);
        });
        revealed.clear();
        moved.clear();
        firstRead.clear();
        if (message.truncated()) {
            for (Place p : data.places.values()) if (p.kind == Kind.SACK) p.unsure = true;
            version++;
        }
        data.lastSackMessage = now;
        dirty = true;
    }

    /** A "Moved ... from your Sacks" line: takes it out now, and remembers that so a [Sacks] message does not again. */
    public void movedOut(SackLines.Change c, long now, Function<String, String> idByName) {
        String key = keyFor(c.name(), idByName);
        String holder = holder(key, c.name());
        if (holder == null) return;
        long taken = change(holder, key, c, c.delta(), now);
        if (taken != 0) moved.add(new Seen(norm(c.name()), taken, now));
    }

    /** Changes one item's sack count, never below zero. Returns what really changed. */
    private long change(String holder, String key, SackLines.Change c, long delta, long now) {
        if (delta == 0 || holder == null && delta < 0) return 0;
        Place place = holder != null ? data.places.get(holder) : sackFor(c.sacks());
        Item item = null;
        for (Item i : place.items) if (same(i, key, c.name())) item = i;
        if (item == null) {
            item = new Item(key, c.name(), null, null, 0);
            place.items.add(item);
        }
        long before = item.count;
        item.count = Math.max(0, before + delta);
        long changed = item.count - before;
        if (item.count == 0) place.items.remove(item);
        place.seen = now;
        dirty = true;
        version++;
        return changed;
    }

    /** Where a new item goes: the first listed sack that was opened, else the first known, else a new partial one. */
    private Place sackFor(List<String> sacks) {
        Place known = null;
        for (String s : sacks) {
            String id = findSack(sackName(s));
            if (id == null) continue;
            Place p = data.places.get(id);
            if (!p.partial) return p;
            if (known == null) known = p;
        }
        if (known != null) return known;
        String label = sacks.isEmpty() ? "Other Sack" : sacks.get(0);
        Place p = new Place(Kind.SACK, label);
        p.partial = true;
        data.places.put("sack_" + label, p);
        return p;
    }

    private String holder(String key, String name) {
        for (Map.Entry<String, Place> e : data.places.entrySet()) {
            if (e.getValue().kind != Kind.SACK) continue;
            for (Item i : e.getValue().items) if (same(i, key, name)) return e.getKey();
        }
        return null;
    }

    private String findSack(String sack) {
        for (Map.Entry<String, Place> e : data.places.entrySet()) {
            if (e.getValue().kind == Kind.SACK && sackName(e.getValue().label).equals(sack)) return e.getKey();
        }
        return null;
    }

    private void clearRecent() {
        revealed.clear();
        moved.clear();
        firstRead.clear();
    }

    /** "Large Enchanted Mining Sack" and "Mining Sack" are the same sack. */
    private static String sackName(String label) {
        return norm(label).replaceFirst("^((small|medium|large|enchanted) )+", "");
    }

    /** Names already normalised: the patterns are far too slow to run again on every comparison. */
    private static final Map<String, String> NORMS = new HashMap<>();

    private static String norm(String name) {
        if (NORMS.size() > 20_000) NORMS.clear();
        return NORMS.computeIfAbsent(name,
                n -> SackMessages.normalizeName(MenuNames.clean(n)).toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean same(Item i, String key, String name) {
        return i.key.equals(key) || norm(i.name).equals(norm(name));
    }

    private static String keyFor(String name, Function<String, String> idByName) {
        Matcher gem = GEM_NAME.matcher(name);
        if (gem.matches()) return (gem.group(1) + "_" + gem.group(2) + "_GEM").toUpperCase(java.util.Locale.ROOT);
        String id = idByName.apply(name);
        return id != null ? id : NAME_PREFIX + norm(name);
    }

    // ------------------------------------------------------------ all places

    /** Adds up stacks of the same item. */
    public static List<Item> merge(List<Item> stacks) {
        Map<String, Item> m = new LinkedHashMap<>();
        for (Item i : stacks) {
            if (i.count <= 0) continue;
            Item have = m.get(i.key);
            if (have == null) m.put(i.key, copy(i.key, i, i.count));
            else have.count += i.count;
        }
        return new ArrayList<>(m.values());
    }

    private static Item copy(String key, Item from, long count) {
        Item i = new Item(key, from.name, from.icon, from.skin, count);
        i.styled = from.styled;
        i.lore = from.lore;
        return i;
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
                Item have = first.get(key);
                if (have == null || have.lore == null && i.lore != null) first.put(key, i);
                hits.computeIfAbsent(key, k -> new ArrayList<>()).add(new Hit(id, p, i.count));
            }
        });
        List<Found> out = new ArrayList<>();
        first.forEach((key, i) -> {
            List<Hit> h = hits.get(key);
            h.sort(Comparator.comparingLong(Hit::count).reversed());
            long total = 0;
            for (Hit hit : h) total += hit.count();
            out.add(new Found(copy(key, i, total), total, h));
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
