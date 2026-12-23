package vi.modid.dungeons;

import vi.modid.core.SafeFiles;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Setting;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Party Finder helper: missing classes and your class on each group's tooltip, a chat summary when someone joins,
 * and a personal avoid list (config/skyhub_pf_avoid.txt, managed with /viavoid). Display only: never kicks anyone.
 */
public class PartyFinderFeature extends DungeonFeature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    public static final List<String> CLASSES = List.of("Archer", "Berserk", "Healer", "Mage", "Tank");

    public final Setting.Choice myClass = add(new Setting.Choice("my_class", "My Class",
            List.of("Any", "Archer", "Berserk", "Healer", "Mage", "Tank"), "Any"));
    public final Setting.Bool tooltip = add(new Setting.Bool("tooltip", "Missing Classes On Group Tooltips", true));
    public final Setting.Bool joinChat = add(new Setting.Bool("join_chat", "Chat Line With Party Classes When Someone Joins", true));
    public final Setting.Bool dupeAlert = add(new Setting.Bool("dupe_alert", "Alert When Someone Joins As My Class", true));
    public final Setting.Bool avoidAlert = add(new Setting.Bool("avoid_alert", "Alert When Someone On My Avoid List Joins", true));
    public final Setting.Slider minLevel = add(new Setting.Slider("min_level", "Warn If Joiner's Class Level Is Below", 0, 0, 50, 1));

    /** lower-case name -> note */
    private final Map<String, String> avoid = new LinkedHashMap<>();
    private Path file;

    public PartyFinderFeature() {
        super("party_finder", "Party Finder Helper (beta)",
                "Shows missing classes on Party Finder groups, a party summary when someone joins, and warns about "
                        + "duplicate classes, low class levels and players on your avoid list (/viavoid add <name> [note]).",
                "Party");
    }

    public void init(Path configDir) {
        file = configDir.resolve("skyhub_pf_avoid.txt");
        avoid.clear();
        if (!Files.exists(file)) return;
        try {
            // lenient decoding: one odd character must not lose the whole list
            for (String line : new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\\R")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                int sp = t.indexOf(' ');
                String name = sp < 0 ? t : t.substring(0, sp);
                avoid.put(name.toLowerCase(Locale.ROOT), sp < 0 ? "" : t.substring(sp + 1).trim());
            }
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", file, e);
            SafeFiles.backUp(file, LOGGER);
        }
    }

    private void save() {
        if (file == null) return;
        List<String> out = new ArrayList<>();
        out.add("# Party Finder avoid list for Lodestone. One player per line: name, then an optional note.");
        for (var e : avoid.entrySet()) out.add(e.getValue().isEmpty() ? e.getKey() : e.getKey() + " " + e.getValue());
        try { SafeFiles.write(file, String.join("\n", out) + "\n"); }
        catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
    }

    /** null if not on the list, else the note ("" when none). */
    public String avoidNote(String name) { return avoid.get(name.toLowerCase(Locale.ROOT)); }

    public void addAvoid(String name, String note) { avoid.put(name.toLowerCase(Locale.ROOT), note == null ? "" : note.trim()); save(); }

    public boolean removeAvoid(String name) {
        boolean had = avoid.remove(name.toLowerCase(Locale.ROOT)) != null;
        if (had) save();
        return had;
    }

    public Map<String, String> avoidList() { return avoid; }
}
