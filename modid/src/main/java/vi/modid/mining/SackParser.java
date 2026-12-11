package vi.modid.mining;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the hover text of Hypixel's "[Sacks] +X items" chat message. Only gains (+) are counted. */
public final class SackParser {
    public record Entry(String name, long amount) {}

    private static final Pattern LINE = Pattern.compile("^\\s*\\+\\s*([\\d,]+)\\s+(.+?)\\s*$");
    private static final Pattern SIGNED = Pattern.compile("^\\s*([+-])\\s*([\\d,]+)\\s+(.+?)\\s*$");

    private SackParser() {}

    public static List<Entry> parse(String hoverText) {
        List<Entry> out = new ArrayList<>();
        for (String line : hoverText.split("\\R")) {
            Matcher m = LINE.matcher(line);
            if (!m.matches()) continue;
            try {
                out.add(new Entry(m.group(2), Long.parseLong(m.group(1).replace(",", ""))));
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    /**
     * Gains and losses. Personal Compactors now compact inside your Sacks, so one [Sacks] message can say
     * "+1 Enchanted Fig Log" and "-160 Fig Log": the raw items you already counted were turned into the enchanted one.
     * Losses are returned (as negative amounts) only when the same message also has a gain - a message with only
     * losses is you taking items out or using them, which isn't a tracker's business.
     */
    public static List<Entry> parseChanges(String hoverText) {
        List<Entry> out = new ArrayList<>();
        boolean anyGain = false;
        for (String line : hoverText.split("\\R")) {
            Matcher m = SIGNED.matcher(line);
            if (!m.matches()) continue;
            try {
                long n = Long.parseLong(m.group(2).replace(",", ""));
                boolean gain = m.group(1).equals("+");
                anyGain |= gain;
                out.add(new Entry(m.group(3), gain ? n : -n));
            } catch (NumberFormatException ignored) {}
        }
        if (!anyGain) out.clear();
        return out;
    }
}
