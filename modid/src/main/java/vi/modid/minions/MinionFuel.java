package vi.modid.minions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minion fuel facts (from the Hypixel SkyBlock wiki's Minion Fuel table) and the parser for the remaining-time line
 * Hypixel puts on the fuel in a minion's menu. Durations are real time; fuel keeps burning while you're offline.
 */
public final class MinionFuel {
    public static final long HOUR = 3_600_000L, DAY = 24 * HOUR;
    /** Marker for fuel that never runs out (Solar Panel, lava/magma/plasma buckets, Everburning Flame...). */
    public static final long INFINITE = Long.MAX_VALUE;

    /** Lowercase item name -> how long ONE of it lasts. Checked as "name equals". */
    private static final Map<String, Long> DURATION = new LinkedHashMap<>();
    static {
        DURATION.put("coal", 30 * 60_000L);
        DURATION.put("block of coal", 5 * HOUR);
        DURATION.put("enchanted bread", 12 * HOUR);
        DURATION.put("enchanted coal", DAY);
        DURATION.put("enchanted charcoal", DAY + DAY / 2);
        DURATION.put("hamster wheel", DAY);
        DURATION.put("foul flesh", 5 * HOUR);
        DURATION.put("tasty cheese", HOUR);
        DURATION.put("catalyst", 3 * HOUR);
        DURATION.put("hyper catalyst", 6 * HOUR);
        for (String s : List.of("solar panel", "enchanted lava bucket", "magma bucket", "plasma bucket",
                "everburning flame", "thorny vines", "dayswitch", "nightswitch")) DURATION.put(s, INFINITE);
    }

    // "Time Remaining: 2d 4h 10m", "5 days left", "1 hour 30 minutes remaining"... wording unconfirmed, so loose.
    private static final Pattern PART = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(days?|d|hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMAINING_LINE = Pattern.compile("(?i)\\b(remaining|left|runs out|expires?)\\b");
    private static final Pattern INFINITE_LINE = Pattern.compile("(?i)\\b(infinite|unlimited|forever|never runs out)\\b");

    private MinionFuel() {}

    /** True for any Inferno Minion fuel (Inferno Fuel / Heavy / Hypergolic + a distillate). Each lasts 24h. */
    public static boolean isInferno(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("inferno") && (n.contains("fuel") || n.contains("heavy") || n.contains("hypergolic"));
    }

    /** How long one of this fuel lasts, INFINITE for permanent fuels, or null if it isn't a fuel we know. */
    public static Long durationOf(String name) {
        if (isInferno(name)) return DAY;
        return DURATION.get(name.toLowerCase(Locale.ROOT).trim());
    }

    /** Result of reading the remaining-time line: millis (or INFINITE) and whether it was only shown in days. */
    public record Remaining(long ms, boolean coarse) {}

    /** Reads the remaining fuel time from lore lines, or null if no such line is there. */
    public static Remaining parseRemaining(List<String> lore) {
        for (String line : lore) {
            if (!REMAINING_LINE.matcher(line).find()) continue;
            if (INFINITE_LINE.matcher(line).find()) return new Remaining(INFINITE, false);
            Matcher m = PART.matcher(line);
            long total = 0;
            boolean any = false, belowDays = false;
            while (m.find()) {
                double v = Double.parseDouble(m.group(1));
                char unit = Character.toLowerCase(m.group(2).charAt(0));
                long mult = switch (unit) { case 'd' -> DAY; case 'h' -> HOUR; case 'm' -> 60_000L; default -> 1000L; };
                if (unit != 'd') belowDays = true;
                total += Math.round(v * mult);
                any = true;
            }
            if (any) return new Remaining(total, !belowDays);
        }
        return null;
    }
}
