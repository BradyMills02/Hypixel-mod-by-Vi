package vi.modid.crystalhollows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads crystal state from tab list and chat text. No game classes, so it can be checked on its own. */
final class CrystalText {
    private static final Pattern CRYSTAL = Pattern.compile("\\b(Jade|Amber|Amethyst|Topaz|Sapphire)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_FOUND = Pattern.compile("\\bnot\\s+found\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLACED = Pattern.compile("\\bplaced\\b", Pattern.CASE_INSENSITIVE);
    private static final String KING_LINE = "[npc] king yolkar:";

    private CrystalText() {}

    /**
     * Crystal name to whether you have it, for each crystal the tab list has a status line for. "Not Found" means you
     * do not; "Placed" and "Not Placed" both mean you do. The exact layout does not matter.
     */
    static Map<String, Boolean> tabCrystals(List<String> lines) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (String line : lines) {
            Matcher m = CRYSTAL.matcher(line);
            if (!m.find()) continue;
            boolean has;
            if (NOT_FOUND.matcher(line).find()) has = false;
            else if (PLACED.matcher(line).find()) has = true;
            else continue;
            String n = m.group(1).toLowerCase(Locale.ROOT);
            out.put(Character.toUpperCase(n.charAt(0)) + n.substring(1), has);
        }
        return out;
    }

    /** King Yolkar telling you to get to the Queen while the stench lasts. */
    static boolean kingSendsYouOn(String line) {
        String l = line.trim().toLowerCase(Locale.ROOT);
        return l.startsWith(KING_LINE) && (l.contains("stench goes away") || l.contains("sneak past"));
    }

    /** King's Scent is gone: its 20 minutes are over, you touched water in the Hollows, or you took the Amber crystal. */
    static boolean scentGone(String line) {
        return line.trim().startsWith("The Goblin King's foul stench has dissipated");
    }
}
