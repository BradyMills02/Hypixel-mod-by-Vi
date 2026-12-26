package vi.modid.greenhouse;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Every greenhouse crop and mutation, from the bundled SkyShards data (MIT, see SKYSHARDS_LICENSE.txt). */
public final class Plants {
    private static final Map<String, Plant> ALL = new LinkedHashMap<>();
    private static final Map<String, String> EFFECTS = new LinkedHashMap<>();

    static {
        try (InputStream in = Plants.class.getResourceAsStream("/assets/modbyvi/greenhouse/plants.json")) {
            if (in == null) throw new IOException("plants.json is missing");
            read(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private Plants() {}

    public static Collection<Plant> all() { return ALL.values(); }

    public static Plant get(String id) { return ALL.get(id); }

    public static String name(String id) {
        Plant p = ALL.get(id);
        return p == null ? id : p.name();
    }

    public static List<Plant> crops() { return ALL.values().stream().filter(p -> !p.mutation()).toList(); }

    public static List<Plant> mutations() { return ALL.values().stream().filter(Plant::mutation).toList(); }

    public static String effect(String id) { return EFFECTS.getOrDefault(id, id); }

    /** How many rounds of growing it takes to get here from normal crops: 1 = made from normal crops only. */
    public static int tier(Plant p) {
        if (!p.mutation()) return 0;
        int t = 0;
        for (String id : p.needs().keySet()) t = Math.max(t, tier(ALL.get(id)));
        if (p.id().equals("shellfruit")) t = Math.max(tier(ALL.get("turtlellini")), tier(ALL.get("blastberry")));
        return t + 1;
    }

    private static void read(Reader r) {
        JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
        for (var e : o.getAsJsonObject("effects").entrySet()) {
            EFFECTS.put(e.getKey(), e.getValue().getAsJsonObject().get("name").getAsString());
        }
        for (var e : o.getAsJsonObject("crops").entrySet()) ALL.put(e.getKey(), plant(e.getKey(), e.getValue().getAsJsonObject(), false));
        for (var e : o.getAsJsonObject("mutations").entrySet()) ALL.put(e.getKey(), plant(e.getKey(), e.getValue().getAsJsonObject(), true));
    }

    private static Plant plant(String id, JsonObject o, boolean mutation) {
        Map<String, Integer> needs = new LinkedHashMap<>();
        if (o.has("requirements")) {
            for (JsonElement r : o.getAsJsonArray("requirements")) {
                needs.put(r.getAsJsonObject().get("crop").getAsString(), r.getAsJsonObject().get("count").getAsInt());
            }
        }
        Map<String, Double> drops = new LinkedHashMap<>();
        if (o.has("drops")) for (var d : o.getAsJsonObject("drops").entrySet()) drops.put(d.getKey(), d.getValue().getAsDouble());
        List<String> notes = new ArrayList<>();
        for (String key : new String[]{"growing_info", "harvest_info", "notes"}) if (o.has(key)) notes.add(o.get(key).getAsString());
        int decay = whole(o, "decay", 0);
        // a few late mutations have no known number here; the lowest known one is the careful guess
        int uses = decay == 0 ? 0 : whole(o, "minimum_mutations", 6);
        return new Plant(id, o.get("name").getAsString(), mutation, o.get("size").getAsInt(), o.get("ground").getAsString(),
                needs, stages(id, whole(o, "growth_stages", 0)), uses, o.has("spawn_weight") ? o.get("spawn_weight").getAsDouble() : 0,
                o.has("special") ? o.get("special").getAsString() : "",
                mutation ? !o.has("requires_watering") || o.get("requires_watering").getAsBoolean() : waters(id),
                names(o, "positive_buffs"), names(o, "negative_buffs"), drops, notes);
    }

    /** Some are harvested before their last stage. */
    private static int stages(String id, int full) {
        return switch (id) {
            case "magic_jellybean" -> 12;
            case "all_in_aloe" -> 14;
            case "glasscorn" -> 7;
            default -> full;
        };
    }

    private static boolean waters(String crop) {
        return switch (crop) {
            case "cactus", "cocoa_beans", "nether_wart", "red_mushroom", "brown_mushroom", "fire", "dead_plant", "fermento" -> false;
            default -> true;
        };
    }

    private static int whole(JsonObject o, String key, int otherwise) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return otherwise;
        return e.getAsInt();
    }

    private static Set<String> names(JsonObject o, String key) {
        Set<String> s = new LinkedHashSet<>();
        JsonArray a = o.getAsJsonArray(key);
        if (a != null) for (JsonElement e : a) s.add(e.getAsString());
        return s;
    }
}
