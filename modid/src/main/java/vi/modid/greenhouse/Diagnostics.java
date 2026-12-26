package vi.modid.greenhouse;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the Crop Diagnostics menu that the Plant Diagnostics Tool opens. Plain text in, so it can be tested. */
public final class Diagnostics {
    private static final Pattern STAGE = Pattern.compile("^Stage: (?:(\\d+)\\s*/\\s*(\\d+)|FULLY GROWN|DEAD).*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEXT = Pattern.compile("^Next Stage: (.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LASTS = Pattern.compile("^Lasts for: (.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WATER = Pattern.compile("^Water: (-?\\d+)\\s*/\\s*\\d+.*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern STATUS = Pattern.compile("^Status: (.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PART = Pattern.compile("(\\d+)\\s*([dhms])");

    private Diagnostics() {}

    /** The plant, and when the menu says the greenhouse grows next (0 = it doesn't say). */
    public record Result(GreenhouseData.Reading reading, long next) {}

    /** @param lore every line of the menu's items without colours. Null when there is no stage in it yet. */
    public static Result parse(String plant, List<String> lore, long now) {
        GreenhouseData.Reading r = new GreenhouseData.Reading();
        r.name = plant;
        r.readAt = now;
        long next = 0;
        Integer water = null;
        boolean found = false;
        for (String line : lore) {
            String l = line.strip();
            Matcher m = STAGE.matcher(l);
            if (m.matches()) {
                found = true;
                if (m.group(1) != null) {
                    r.stage = Integer.parseInt(m.group(1));
                    r.stages = Integer.parseInt(m.group(2));
                } else if (l.toUpperCase(java.util.Locale.ROOT).contains("DEAD")) r.status = "DEAD";
            } else if ((m = NEXT.matcher(l)).matches()) {
                long ms = duration(m.group(1));
                if (ms > 0) next = now + ms;
            } else if ((m = LASTS.matcher(l)).matches()) {
                long ms = duration(m.group(1));
                if (ms > 0) r.dryAt = now + ms;
            } else if ((m = WATER.matcher(l)).matches()) water = Integer.parseInt(m.group(1));
            else if ((m = STATUS.matcher(l)).matches() && !r.status.equals("DEAD")) r.status = m.group(1).strip();
        }
        if (!found) return null;
        if (water != null && water <= -100) r.dryAt = now;
        return new Result(r, next);
    }

    /** "1h 40m 20s" in milliseconds, 0 if there is no time in it. */
    static long duration(String s) {
        long ms = 0;
        Matcher m = PART.matcher(s);
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            ms += n * switch (m.group(2)) {
                case "d" -> 86_400_000L;
                case "h" -> 3_600_000L;
                case "m" -> 60_000L;
                default -> 1000L;
            };
        }
        return ms;
    }
}
