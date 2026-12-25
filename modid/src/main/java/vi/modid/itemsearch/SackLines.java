package vi.modid.itemsearch;

import vi.modid.lodestone.sacks.SackMessages;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the sack chat lines for the item index. Hover lines look like "  +1,234 Item Name (Some Sack, Other Sack)".
 * The formats match what SkyHanni and SkyblockAPI read; nothing was copied from them.
 * Unlike the profit trackers nothing is netted away here: storage changes by exactly what is listed.
 */
public final class SackLines {
    /** One hover line. delta is negative for items that left the sack; sacks may be empty. */
    public record Change(String name, long delta, List<String> sacks) {}

    /** truncated: Hypixel left some items out of the list. */
    public record Parsed(List<Change> changes, boolean truncated) {}

    private static final Pattern LINE = Pattern.compile("^\\s*([+-])\\s*([\\d,]+)\\s+(.+?)(?:\\s*\\(([^()]*)\\))?\\s*$");
    private static final Pattern WINDOW = Pattern.compile("\\(Last (\\d{1,6})\\s*([smh])");
    private static final Pattern MOVED = Pattern.compile("^Moved ([\\d,]+) (.+?) from your Sacks? to your inventory\\.$");
    /** Real lines are far shorter. Longer ones are not read at all. */
    private static final int MAX_LINE = 200, MAX_LINES = 500;
    private static final long MAX_AMOUNT = 1_000_000_000_000L, DEFAULT_WINDOW_MS = 30_000;

    private SackLines() {}

    public static Parsed parse(String hover) {
        List<Change> out = new ArrayList<>();
        boolean truncated = false;
        String[] lines = hover.split("\\R");
        for (int i = 0; i < lines.length && i < MAX_LINES; i++) {
            if (lines[i].length() > MAX_LINE) continue;
            String line = lines[i].replaceAll("§.", "");
            if (line.contains("other item")) {
                truncated = true;
                continue;
            }
            Matcher m = LINE.matcher(line);
            if (!m.matches()) continue;
            long n = amount(m.group(2));
            String name = SackMessages.normalizeName(MenuNames.clean(m.group(3)));
            if (n <= 0 || name.isEmpty()) continue;
            List<String> sacks = new ArrayList<>();
            if (m.group(4) != null) {
                for (String s : m.group(4).split(",")) {
                    String sack = MenuNames.clean(s);
                    if (sack.endsWith("Sack")) sacks.add(sack);
                }
            }
            // the Runes Sack menu is not read, so its counts could never be checked
            if (sacks.size() == 1 && sacks.get(0).equals("Runes Sack")) continue;
            out.add(new Change(name, m.group(1).equals("-") ? -n : n, sacks));
        }
        return new Parsed(out, truncated);
    }

    private static long amount(String s) {
        try { return Math.min(MAX_AMOUNT, Long.parseLong(s.replace(",", ""))); }
        catch (NumberFormatException e) { return -1; }
    }

    /** How far back a "[Sacks] ... (Last 30s.)" message reaches, in milliseconds. */
    public static long window(String plain) {
        Matcher m = WINDOW.matcher(plain);
        if (!m.find()) return DEFAULT_WINDOW_MS;
        long unit = m.group(2).equals("h") ? 3_600_000 : m.group(2).equals("m") ? 60_000 : 1_000;
        return Long.parseLong(m.group(1)) * unit;
    }

    /** "Moved 10 Wheat from your Sacks to your inventory." as a removal, or null. */
    public static Change moved(String plain) {
        if (plain.length() > MAX_LINE) return null;
        Matcher m = MOVED.matcher(plain);
        if (!m.matches()) return null;
        long n = amount(m.group(1));
        String name = SackMessages.normalizeName(MenuNames.clean(m.group(2)));
        return n <= 0 || name.isEmpty() ? null : new Change(name, -n, List.of());
    }
}
