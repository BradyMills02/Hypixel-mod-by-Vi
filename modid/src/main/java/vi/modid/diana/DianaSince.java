package vi.modid.diana;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Mobs since King", "Inqs since Chimera"... lifetime drought counters (they carry over between sessions
 * and mayor terms). Each counter goes up when a matching mob is dug out and resets when its target mob
 * spawns or its target item drops. LS = the count it had the last time it reset (your last streak).
 */
public final class DianaSince {
    /** counts: mob name, or ANY for every Diana mob. resetMob / resetDrop: what ends the streak. */
    public record Counter(String id, String label, int color, String counts, String resetMob, String resetDrop) {}

    public static final String ANY = "*";
    private static final int MYTHIC = 0xFFFF5555, LEGENDARY = 0xFFFF55FF, EPIC = 0xFFAA55FF, GOLD = 0xFFFFAA00;

    public static final List<Counter> COUNTERS = List.of(
            new Counter("mobs_king", "Mobs since King", MYTHIC, ANY, "King Minos", null),
            new Counter("kings_wool", "Kings since Wool", MYTHIC, "King Minos", null, "shimmering wool"),
            new Counter("mobs_manti", "Mobs since Manti", MYTHIC, ANY, "Manticore", null),
            new Counter("manti_core", "Mantis since Core", MYTHIC, "Manticore", null, "manti-core"),
            new Counter("manti_stinger", "Mantis since Stinger", MYTHIC, "Manticore", null, "stinger"),
            new Counter("mobs_inq", "Mobs since Inq", LEGENDARY, ANY, "Minos Inquisitor", null),
            new Counter("inq_chimera", "Inqs since Chimera", LEGENDARY, "Minos Inquisitor", null, "chimera"),
            new Counter("mobs_sphinx", "Mobs since Sphinx", LEGENDARY, ANY, "Sphinx", null),
            new Counter("sphinx_food", "Sphinxes since Food", LEGENDARY, "Sphinx", null, "brain food"),
            new Counter("champ_relic", "Champs since Relic", EPIC, "Minos Champion", null, "minos relic"),
            new Counter("mino_stick", "Minotaurs since Stick", GOLD, "Minotaur", null, "daedalus stick"));

    /** Saved as-is to config/skyhub_diana_since.json. */
    public static final class Data {
        public Map<String, Long> current = new LinkedHashMap<>();
        public Map<String, Long> last = new LinkedHashMap<>();
    }

    private Data data;
    /** Each counter's {current, last} from before it last reset, last -1 = none. */
    private final Map<String, long[]> beforeReset = new java.util.HashMap<>();

    public DianaSince(Data saved) {
        data = saved == null ? new Data() : saved;
        if (data.current == null) data.current = new LinkedHashMap<>();
        if (data.last == null) data.last = new LinkedHashMap<>();
    }

    public synchronized Data data() { return data; }

    public synchronized void onMob(String mob) {
        for (Counter c : COUNTERS) {
            if (mob.equals(c.resetMob())) reset(c.id());          // e.g. King spawned: "Mobs since King" ends
            else if (ANY.equals(c.counts()) || mob.equals(c.counts())) data.current.merge(c.id(), 1L, Long::sum);
        }
    }

    public synchronized void onDrop(String item) {
        String n = item.toLowerCase(Locale.ROOT);
        for (Counter c : COUNTERS) {
            if (c.resetDrop() != null && n.contains(c.resetDrop())) reset(c.id());
        }
    }

    /** The drop was taken away again (Archfiend Helmet), so the streak it ended goes on. */
    public synchronized void onDropDeleted(String item) {
        String n = item.toLowerCase(Locale.ROOT);
        for (Counter c : COUNTERS) {
            long[] before = c.resetDrop() != null && n.contains(c.resetDrop()) ? beforeReset.remove(c.id()) : null;
            if (before == null) continue;
            data.current.merge(c.id(), before[0], Long::sum);
            if (before[1] < 0) data.last.remove(c.id());
            else data.last.put(c.id(), before[1]);
        }
    }

    public synchronized long current(String id) { return data.current.getOrDefault(id, 0L); }

    /** -1 when the counter has never reset. */
    public synchronized long last(String id) { return data.last.getOrDefault(id, -1L); }

    /** Takes over the streaks another tracker saved. */
    public synchronized void take(Map<String, Long> streaks) { data.current.putAll(streaks); }

    public synchronized void resetAll() { data = new Data(); beforeReset.clear(); }

    private void reset(String id) {
        beforeReset.put(id, new long[]{data.current.getOrDefault(id, 0L), last(id)});
        data.last.put(id, data.current.getOrDefault(id, 0L));
        data.current.put(id, 0L);
    }
}
