package vi.modid.dungeons;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.client.Chat;
import vi.modid.core.SafeFiles;
import vi.modid.core.Setting;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Waypoints for the dungeon room you are in, imported from the text Odin's "/dwp export" makes. Display only.
 * Saved in config/skyhub_dungeon_waypoints.json; the list an import replaced is kept beside it.
 */
public class DungeonWaypointsFeature extends DungeonFeature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();

    public final Setting.Action importClip = add(new Setting.Action("import", "Import Odin Waypoints From Clipboard", "Import", this::importFromClipboard));
    public final Setting.Bool hideTaken = add(new Setting.Bool("hide_taken", "Hide A Secret Once It's Taken", true));
    public final Setting.Bool titles = add(new Setting.Bool("titles", "Show Waypoint Names", true));
    public final Setting.Slider titleSize = add(new Setting.Slider("title_size", "Name Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Slider width = add(new Setting.Slider("width", "Line Width", 2, 1, 6, 1));

    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("skyhub_dungeon_waypoints.json");
    private Map<String, List<OdinWaypoint>> rooms = Map.of();

    public DungeonWaypointsFeature() {
        super("dungeon_waypoints", "Dungeon Waypoints (beta)",
                "Shows your imported waypoints in the dungeon room you are in. Open your Odin waypoint text, select all, copy, "
                        + "then press Import. Walls hide them, so you see a waypoint once it is in view. Importing "
                        + "again replaces the list. /vidwp import does the same.", "Map");
        Map<String, List<OdinWaypoint>> saved = SafeFiles.readJson(file, GSON, new TypeToken<Map<String, List<OdinWaypoint>>>() {}.getType(), LOGGER);
        if (saved != null) {
            // an empty entry (hand edited file) would crash the drawing
            saved.values().removeIf(Objects::isNull);
            saved.values().forEach(l -> l.removeIf(Objects::isNull));
            rooms = saved;
        }
    }

    /** Waypoints of a room. The same list object until the next import. */
    public List<OdinWaypoint> in(String room) {
        List<OdinWaypoint> l = rooms.get(room);
        return l == null ? List.of() : l;
    }

    public void importFromClipboard() {
        String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
        if (clip == null || clip.isBlank()) { Chat.say("§cYour clipboard is empty. Copy the waypoint text first (Ctrl+A, Ctrl+C)."); return; }
        OdinWaypointParser.Result r;
        try { r = OdinWaypointParser.parse(clip); }
        catch (IllegalArgumentException e) { Chat.say("§c" + e.getMessage()); return; }
        try {
            String json = GSON.toJson(r.rooms());
            // Importing the same list twice must not replace the backup with a copy of itself.
            if (Files.exists(file) && !Files.readString(file).equals(json))
                Files.copy(file, file.resolveSibling("skyhub_dungeon_waypoints.previous.json"), StandardCopyOption.REPLACE_EXISTING);
            SafeFiles.write(file, json);
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", file, e);
            Chat.say("§cCould not save the waypoints, so they will be gone after a restart.");
        }
        rooms = r.rooms();
        Chat.say("Imported §e" + r.count() + "§r waypoints for §e" + rooms.size() + "§r dungeon rooms."
                + (r.skipped() > 0 ? " Skipped " + r.skipped() + " that could not be read." : ""));
        List<String> unknown = rooms.keySet().stream().filter(n -> !DungeonRooms.known(n)).toList();
        if (!unknown.isEmpty()) Chat.say("§7Rooms I don't know, so these won't show: " + String.join(", ", unknown.subList(0, Math.min(10, unknown.size()))));
        if (!isEnabled()) Chat.say("§c" + name() + " is off, so you won't see them. Turn it on in the menu (Right Shift).");
    }
}
