package vi.modid.greenhouse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The best known layout for every mutation in the slots that are unlocked. With every slot unlocked they come with the
 * mod; otherwise they are worked out in the background, which takes a few seconds.
 */
public final class Suggestions {
    private static final int TRIES = 300_000;
    private static final Map<String, String> BUNDLED = new HashMap<>();

    static {
        try (InputStream in = Suggestions.class.getResourceAsStream("/assets/modbyvi/greenhouse/layouts.json")) {
            if (in == null) throw new IOException("layouts.json is missing");
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var e : o.entrySet()) BUNDLED.put(e.getKey(), e.getValue().getAsString());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The layouts for one set of unlocked slots. A mutation that doesn't fit maps to null. */
    private static final class Set {
        final String slots;
        final Map<String, Layout> layouts = new LinkedHashMap<>();
        volatile boolean cancelled;

        Set(String slots) { this.slots = slots; }
    }

    private static final int TOTAL = (int) Plants.mutations().stream().filter(Plant::sprouts).count();
    private static Set current = new Set("");

    private Suggestions() {}

    /** Starts working them out if these slots are new. Cheap to call every frame. */
    public static synchronized void want(boolean[] open) {
        StringBuilder s = new StringBuilder();
        for (boolean b : open) s.append(b ? '1' : '0');
        String slots = s.toString();
        if (slots.equals(current.slots)) return;
        current.cancelled = true;
        Set set = current = new Set(slots);
        if (slots.indexOf('0') < 0) {
            BUNDLED.forEach((id, code) -> set.layouts.put(id, Layout.fromCode(code)));
            return;
        }
        boolean[] mine = open.clone();
        List<Plant> all = Plants.mutations().stream().filter(Plant::sprouts).toList();
        Thread t = new Thread(() -> {
            for (Plant p : all) {
                Layout l = LayoutSuggester.suggest(p, mine, TRIES, 1, () -> set.cancelled);
                synchronized (Suggestions.class) {
                    if (set.cancelled) return;
                    set.layouts.put(p.id(), l);
                }
            }
        }, "Greenhouse layouts");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** The layout for a mutation, or null if it doesn't fit or isn't worked out yet. Copy it before changing it. */
    public static synchronized Layout get(String id) { return current.layouts.get(id); }

    public static synchronized boolean known(String id) { return current.layouts.containsKey(id); }

    /** How many are worked out. Changes while they are being made, so it also says when to look again. */
    public static synchronized int done() { return current.layouts.size(); }

    public static int total() { return TOTAL; }
}
