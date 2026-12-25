package vi.modid.crystalhollows;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the reward lists Hypixel prints in chat for treasure chests and the Crystal Nucleus: a heading, reward lines
 * that start with exactly four spaces, and a bar at the end. Plain Java.
 */
final class LootBlock {
    enum Kind { CHEST, NUCLEUS }

    record Item(Kind kind, String name, long count) {}

    /** What a line turned out to be. item is null unless it was a reward. */
    record Result(Kind started, Kind ended, Item item) {}

    static final Result NOTHING = new Result(null, null, null);
    /** Four spaces, maybe a gem symbol, the name, maybe an amount. Headings are centred, so they have more spaces. */
    private static final Pattern REWARD = Pattern.compile("^ {4}(?! )(?:[^\\w\\s+\\[(] ?)?(.+?)(?: x([\\d,]+))?\\s*$");
    private static final Pattern BAR = Pattern.compile("^\\s*[▬-]{20,}\\s*$");
    private static final List<String> CHEST_HEADINGS = List.of("CHEST LOCKPICKED", "LOOT CHEST COLLECTED");
    private static final String NUCLEUS_HEADING = "CRYSTAL NUCLEUS LOOT BUNDLE";
    private static final long TIMEOUT_MS = 3_000; // a list arrives at once, so an unclosed one ends itself

    private Kind open;
    private long openedAt;

    /** One chat line with colour codes removed but its leading spaces kept. */
    Result feed(String line, long now) {
        String t = line.trim();
        if (open != null && now - openedAt > TIMEOUT_MS) open = null;
        Kind heading = CHEST_HEADINGS.contains(t) ? Kind.CHEST : t.startsWith(NUCLEUS_HEADING) ? Kind.NUCLEUS : null;
        if (heading != null) {
            open = heading;
            openedAt = now;
            return new Result(heading, null, null);
        }
        if (open == null) return NOTHING;
        if (BAR.matcher(line).matches()) {
            Kind k = open;
            open = null;
            return new Result(null, k, null);
        }
        Matcher m = REWARD.matcher(line);
        if (!m.matches()) return NOTHING;
        String name = m.group(1).trim();
        if (name.startsWith("+") || name.equals("REWARDS") || name.contains("Experience")) return NOTHING; // "+50 HOTM Experience"
        long count;
        try { count = m.group(2) == null ? 1 : Long.parseLong(m.group(2).replace(",", "")); }
        catch (NumberFormatException e) { return NOTHING; }
        return new Result(null, null, new Item(open, name, count));
    }

    static boolean isPowder(String name) { return name.endsWith(" Powder"); }
}
