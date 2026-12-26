package vi.modid.routes;

import vi.modid.core.Clipboard;
import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.client.Chat;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.waypoints.WaypointsFeature;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Routes to follow while mining or foraging: an ordered list of points drawn as a line with numbered markers,
 * highlighting the next point and moving on when you reach it. Routes can be imported from the clipboard in the
 * formats people share online (see {@link RouteParser}), recorded in game, and copied out again as ColeWeight JSON.
 * Display only, and nothing is drawn through blocks. Saved in config/skyhub_routes_&lt;kind&gt;.json.
 */
public class RoutesFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String NONE = "None";

    public enum Kind {
        MINING("mining", "Mining", Category.MINING),
        FORAGING("foraging", "Foraging", Category.FORAGING);
        public final String id, label;
        public final Category category;
        Kind(String id, String label, Category category) { this.id = id; this.label = label; this.category = category; }
    }

    public final Kind kind;
    private final List<Route> routes = new ArrayList<>();
    /** Options of the "Route" picker: "None" then every route name. Kept in step with {@link #routes}. */
    private final List<String> routeNames = new ArrayList<>(List.of(NONE));
    private final Path file;

    public final Setting.Choice active;
    public final Setting.Action importClip;
    public final Setting.Action exportClip;
    public final Setting.Action restart;
    public final Setting.Bool loop = add(new Setting.Bool("loop", "Route Loops Back To The Start", true));
    public final Setting.Slider reach = add(new Setting.Slider("reach", "Count A Point As Reached Within (blocks)", 3, 1, 10, 1));
    public final Setting.Slider ahead = add(new Setting.Slider("ahead", "Points Shown Ahead (0 = whole route)", 0, 0, 30, 1));
    public final Setting.Bool tracer = add(new Setting.Bool("tracer", "Line From You To The Next Point", true));
    public final Setting.Bool numbers = add(new Setting.Bool("numbers", "Show Point Numbers", true));
    public final Setting.Slider width = add(new Setting.Slider("width", "Line Width", 2, 1, 6, 1));
    public final Setting.Choice color;
    public final Setting.Slider maxDistance = add(new Setting.Slider("max_distance", "Hide Points Farther Than (blocks)", 150, 30, 500, 10));
    public final Setting.Action delete;
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Route Imports (debug)", false));

    /** Index of the next point to walk to in the active route. Not saved; restarts at 0. */
    public int next;
    public final RouteProgress progress = new RouteProgress();
    private String lastActive = NONE;

    public RoutesFeature(Kind kind) {
        super(kind.id + "_routes", kind.label + " Routes",
                "Follow a " + kind.label.toLowerCase(Locale.ROOT) + " route: a line through numbered points that moves on as you reach each one. "
                        + "Copy a route you found online, then press Import. /viroute " + kind.id + " for commands.",
                kind.category);
        this.kind = kind;
        this.file = FabricLoader.getInstance().getConfigDir().resolve("skyhub_routes_" + kind.id + ".json");
        load(); // before the config is read, so the saved "Route" choice is a known option
        active = add(new Setting.Choice("active", "Route", routeNames, NONE));
        importClip = add(new Setting.Action("import", "Import Route From Clipboard", "Import", () -> importFromClipboard(null)));
        exportClip = add(new Setting.Action("export", "Copy Route To Clipboard (ColeWeight)", "Copy", this::exportToClipboard));
        restart = add(new Setting.Action("restart", "Start Route From Point 1", "Restart", () -> { next = 0; Chat.say("Route restarted."); }));
        color = add(new Setting.Choice("color", "Colour", List.of("Green", "Aqua", "Gold", "Pink", "White"), kind == Kind.MINING ? "Aqua" : "Green"));
        delete = add(new Setting.Action("delete", "Delete Selected Route", "Delete", () -> {
            Route r = activeRoute();
            if (r == null) { Chat.say("§cNo route selected."); return; }
            remove(r.name);
        }).askFirst());
        // Move the picker and buttons to the top of the settings list, in the order declared above.
        List<Setting<?>> s = settings();
        List<Setting<?>> top = List.of(active, importClip, exportClip, restart);
        s.removeAll(top);
        s.addAll(0, top);
        s.remove(color);
        s.add(s.indexOf(width) + 1, color);
    }

    public static String currentIsland() { return WaypointsFeature.currentIsland(); }

    public int argb() {
        return switch (color.get()) {
            case "Aqua" -> 0xFF55FFFF;
            case "Gold" -> 0xFFFFD54F;
            case "Pink" -> 0xFFFF77FF;
            case "White" -> 0xFFFFFFFF;
            default -> 0xFF55FF55;
        };
    }

    // ---- storage -------------------------------------------------------------------------------------------

    private void load() {
        List<Route> l = SafeFiles.readJson(file, GSON, new TypeToken<List<Route>>() {}.getType(), LOGGER);
        if (l != null) {
            for (Route route : l) if (route != null && route.name != null && route.points != null) routes.add(route);
            if (routes.size() < l.size()) SafeFiles.backUp(file, LOGGER); // the next save would drop the broken ones
        }
        syncNames();
    }

    private void save() {
        try { SafeFiles.write(file, GSON.toJson(routes)); }
        catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
    }

    private void syncNames() {
        routeNames.clear();
        routeNames.add(NONE);
        for (Route r : routes) routeNames.add(r.name);
        if (active != null && !routeNames.contains(active.get())) active.set(NONE);
    }

    public List<Route> routes() { return routes; }

    public Route find(String name) {
        for (Route r : routes) if (r.name.equalsIgnoreCase(name.trim())) return r;
        return null;
    }

    /** The selected route, or null. Resets progress when the selection changed (also from the menu). */
    public Route activeRoute() {
        String a = active.get();
        if (!a.equals(lastActive)) { lastActive = a; next = 0; }
        return NONE.equals(a) ? null : find(a);
    }

    public void select(Route r) {
        active.set(r == null ? NONE : r.name);
        next = 0;
        lastActive = active.get();
        vi.modid.core.ConfigManager.save();
    }

    private String uniqueName(String base) {
        String b = base == null || base.isBlank() ? "Route" : base.trim();
        if (b.length() > 24) b = b.substring(0, 24).trim();
        if (b.equalsIgnoreCase(NONE)) b = "Route";
        if (find(b) == null) return b;
        for (int i = 2; ; i++) if (find(b + " " + i) == null) return b + " " + i;
    }

    public Route create(String name) {
        Route r = new Route(uniqueName(name), currentIsland());
        routes.add(r);
        syncNames();
        save();
        return r;
    }

    public void remove(String name) {
        Route r = find(name);
        if (r == null) { Chat.say("§cNo route called that. /viroute " + kind.id + " list shows them."); return; }
        routes.remove(r);
        syncNames();
        save();
        vi.modid.core.ConfigManager.save();
        Chat.say("Deleted route §e" + r.name + "§r.");
    }

    /** Saves after the points of a route were changed in place. */
    public void changed() { save(); }

    // ---- import / export -----------------------------------------------------------------------------------

    public void importFromClipboard(String name) {
        Minecraft mc = Minecraft.getInstance();
        String clip;
        try { clip = mc.keyboardHandler.getClipboard(); }
        catch (Exception e) { clip = null; }
        if (clip == null || clip.isBlank()) { Chat.say("§cYour clipboard is empty. Copy a route first (Ctrl+C), then import."); return; }
        RouteParser.Result res;
        try { res = RouteParser.parse(clip); }
        catch (Exception e) { LOGGER.warn("[routes] import failed", e); res = new RouteParser.Result("error", List.of()); }
        if (debug.get()) {
            String head = clip.length() > 300 ? clip.substring(0, 300) + "..." : clip;
            LOGGER.info("[routes] import {} ({} chars): format={} groups={} points={} | {}", kind.id, clip.length(),
                    res.format(), res.groups().size(), res.pointCount(), head.replace('\n', ' '));
        }
        if (res.groups().isEmpty()) {
            Chat.say("§cCouldn't find any route points in your clipboard. Supported: ColeWeight/SkyHanni JSON, Skytils, Skyblocker, or one \"x y z\" per line.");
            return;
        }
        Route first = null;
        for (RouteParser.Group g : res.groups()) {
            String base = name != null ? name : g.name() != null ? g.name() : "Imported";
            if (name != null && res.groups().size() > 1 && g.name() != null) base = name + " " + g.name();
            Route r = create(base);
            r.points.addAll(g.points());
            if (first == null) first = r;
            Chat.say("Imported §e" + r.name + "§r: " + r.points.size() + " points (" + res.format() + ") for " + r.island + ".");
        }
        save();
        select(first);
        if ("Unknown".equals(first.island))
            Chat.say("§7Not sure which island you're on, so it shows everywhere. Use /viroute " + kind.id + " here on the right island to fix that.");
        sayIfOff();
    }

    /** Nothing is drawn while the feature is off, so say why. */
    public void sayIfOff() {
        if (!isEnabled()) Chat.say("§c" + name() + " is off, so you won't see the route. Turn it on in the menu (Right Shift).");
    }

    public void exportToClipboard() {
        Route r = activeRoute();
        if (r == null) { Chat.say("§cSelect a route first."); return; }
        if (!Clipboard.copy(RouteParser.toColeWeight(r))) return;
        Chat.say("Copied §e" + r.name + "§r (" + r.points.size() + " points) as ColeWeight JSON.");
    }

    /** True if the route belongs on the island the player is on now. */
    public static boolean onIsland(Route r) {
        return r.island == null || "Unknown".equals(r.island) || r.island.equals(currentIsland());
    }
}
