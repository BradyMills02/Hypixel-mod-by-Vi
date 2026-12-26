package vi.modid.waypoints;

import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.skyblock.SkyBlockLocation;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Your own waypoints, saved per island in config/skyhub_waypoints.json, made with /viwp. The ones saved while the
 * island wasn't known (under "Unknown") show on every island. Optionally a temporary waypoint
 * when someone posts coordinates in party chat ("x: 12, y: 70, z: -5"). Display only.
 */
public class WaypointsFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String UNKNOWN = "Unknown";

    public static final class Waypoint {
        public String name;
        public int x, y, z;
        public Waypoint() {}
        public Waypoint(String name, int x, int y, int z) { this.name = name; this.x = x; this.y = y; this.z = z; }
    }

    /** A waypoint from chat: disappears after a while or when you reach it. */
    public record TempWaypoint(String name, int x, int y, int z, long until) {}

    public final Setting.Bool showBeam = add(new Setting.Bool("beam", "Draw A Beam Up From Each Waypoint", true));
    public final Setting.Bool showDistance = add(new Setting.Bool("distance", "Show Distance In The Label", true));
    public final Setting.Slider maxDistance = add(new Setting.Slider("max_distance", "Hide Waypoints Farther Than (blocks)", 500, 50, 2000, 50));
    public final Setting.Choice color = add(new Setting.Choice("color", "Colour", List.of("Aqua", "Gold", "Green", "Pink", "White"), "Aqua"));
    public final Setting.Bool fromParty = add(new Setting.Bool("from_party", "Temporary Waypoint From Party Chat Coords", true));
    public final Setting.Bool fromAll = add(new Setting.Bool("from_all", "Temporary Waypoint From All Chat Coords", false));
    public final Setting.Slider tempMinutes = add(new Setting.Slider("temp_minutes", "Temporary Waypoints Last (min)", 2, 1, 10, 1));
    public final Setting.Action clearHere = add(new Setting.Action("clear_here", "Waypoints On This Island", "Clear", () -> clear(currentIsland())).askFirst());
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Coordinate Chat Lines (debug)", false));

    private final Map<String, List<Waypoint>> byIsland = new TreeMap<>();
    public final List<TempWaypoint> temp = new ArrayList<>();
    private Path file;

    public WaypointsFeature() {
        super("custom_waypoints", "Custom Waypoints",
                "Your own waypoints per island (/viwp add <name>), plus temporary ones from coords posted in party chat.",
                Category.SOCIAL, "Waypoints");
    }

    /** The tab list's area, or Hypixel's own location when the tab list doesn't show one. Routes use this too. */
    public static String currentIsland() {
        String i = SkyBlockLocation.islandKey();
        if (!UNKNOWN.equals(i)) return i;
        String map = HypixelLocation.currentMap();
        if (map == null || map.isBlank()) return UNKNOWN;
        return map.equalsIgnoreCase("Moonglade Marsh") ? "Galatea" : map; // the name islandKey() gives it
    }

    public int argb() {
        return switch (color.get()) {
            case "Gold" -> 0xFFFFD54F;
            case "Green" -> 0xFF55FF55;
            case "Pink" -> 0xFFFF77FF;
            case "White" -> 0xFFFFFFFF;
            default -> 0xFF55FFFF;
        };
    }

    public void init(Path configDir) {
        file = configDir.resolve("skyhub_waypoints.json");
        Map<String, List<Waypoint>> m = SafeFiles.readJson(file, GSON, new TypeToken<Map<String, List<Waypoint>>>() {}.getType(), LOGGER);
        if (m != null) byIsland.putAll(m);
        byIsland.values().removeIf(java.util.Objects::isNull);
        for (List<Waypoint> l : byIsland.values()) l.removeIf(w -> w == null || w.name == null);
    }

    private void save() {
        if (file == null) return;
        try { SafeFiles.write(file, GSON.toJson(byIsland)); }
        catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
    }

    public List<Waypoint> on(String island) { return byIsland.getOrDefault(island, List.of()); }

    /** What to show now: this island's waypoints, then the ones saved while the island wasn't known. */
    public List<Waypoint> here() {
        String island = currentIsland();
        if (UNKNOWN.equals(island) || on(UNKNOWN).isEmpty()) return on(island);
        List<Waypoint> l = new ArrayList<>(on(island));
        l.addAll(on(UNKNOWN));
        return l;
    }

    public void add(String island, Waypoint w) {
        byIsland.computeIfAbsent(island, k -> new ArrayList<>()).add(w);
        save();
    }

    /** Removes by name (case ignored) or by its number in /viwp list. Returns the removed waypoint, or null. */
    public Waypoint remove(String nameOrNumber) {
        List<Waypoint> l = here();
        Waypoint hit = null;
        try {
            int n = Integer.parseInt(nameOrNumber.trim());
            if (n >= 1 && n <= l.size()) hit = l.get(n - 1);
        } catch (NumberFormatException ignored) {}
        if (hit == null) for (Waypoint w : l) if (w.name.equalsIgnoreCase(nameOrNumber.trim())) { hit = w; break; }
        if (hit == null) return null;
        for (List<Waypoint> saved : byIsland.values()) saved.remove(hit);
        byIsland.values().removeIf(List::isEmpty);
        save();
        return hit;
    }

    public void clear(String island) { byIsland.remove(island); temp.clear(); save(); }

    public Map<String, Integer> counts() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (var e : byIsland.entrySet()) m.put(e.getKey(), e.getValue().size());
        return m;
    }
}
