package vi.modid.crystalhollows;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the pickup banner from chat (colour codes already removed). Picking a crystal up does not put an item in the
 * inventory; Hypixel prints this instead, one line at a time:
 * <pre>
 *   (a bar of ▬)
 *              ✦ CRYSTAL FOUND (1/5)
 *                 Amethyst Crystal
 *   ...
 *   (a bar of ▬)
 * </pre>
 * Both patterns are anchored to the whole line, so player chat (which starts with a name), "You placed the X
 * Crystal!" and the Nucleus loot bundle do not match.
 */
final class CrystalChat {
    private static final String NAMES = "(Amethyst|Jade|Amber|Sapphire|Topaz)";
    private static final Pattern HEADER = Pattern.compile(
            "^[\\s✦]*CRYSTAL FOUND(?:\\s*\\(\\d/5\\))?(?:[\\s:!-]*" + NAMES + " Crystal)?[\\s!.]*$");
    private static final Pattern NAME = Pattern.compile("^[\\s✦]*" + NAMES + " Crystal[\\s!.]*$");
    private static final Pattern BAR = Pattern.compile("^\\s*▬{8,}\\s*$");
    private static final int WINDOW = 5;

    private int linesLeft;

    /** Feed one chat line; returns the crystal that was just found, or null. */
    String feed(String line) {
        Matcher h = HEADER.matcher(line);
        if (h.matches()) {
            linesLeft = h.group(1) == null ? WINDOW : 0;
            return h.group(1);
        }
        if (linesLeft <= 0) return null;
        if (BAR.matcher(line).matches()) { linesLeft = 0; return null; }
        linesLeft--;
        Matcher n = NAME.matcher(line);
        if (!n.matches()) return null;
        linesLeft = 0;
        return n.group(1);
    }

    void reset() { linesLeft = 0; }
}
