package vi.modid.misc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Booster Cookie and God Potion time: reading Hypixel's text and keeping the time left. No game classes, so it can
 * be checked on its own. The cookie runs on real time. The God Potion only runs while you play, and stops on a
 * private island and in the Catacombs.
 */
public final class BuffTimers {
    public static final long COOKIE_MS = 4L * 86_400_000;
    private static final Pattern TOKEN = Pattern.compile(
            // short units, or the words the tab list uses: "10 months, 19 days", "12 Hours"
            "(\\d{1,5})\\s*((?i:years?|months?|weeks?|days?|hours?|minutes?|seconds?)|y|mo|w|d|h|m|s)(?![a-z])");
    private static final Pattern ICONS = Pattern.compile("[\\uE000-\\uF8FF]");
    private static final Pattern ATE = Pattern.compile("^You consumed a Booster Cookie!.*");
    private static final Pattern DRANK = Pattern.compile("^(?:[A-Z]+! )?The God Potion grants you powers for ([0-9ydhms ]+)!.*");
    private static final Pattern CLOCK = Pattern.compile("Remaining: (\\d{1,4}(?::\\d\\d){1,3})");

    /** A time as shown, and the smallest step it was shown in (what is left off can be anything below that). */
    public record Time(long ms, long step) {}

    /** What one profile has. Saved as it is. */
    public static final class Profile {
        /** When the cookie ends (epoch ms). 0 = never seen, -1 = none. */
        public long cookieEnd;
        /** God Potion time left. -1 = never seen, -2 = none. */
        public long godLeft = -1;
    }

    private BuffTimers() {}

    public static String clean(String line) {
        return ICONS.matcher(line.replaceAll("§.", "")).replaceAll("").trim();
    }

    public static Time time(String s) {
        Matcher m = TOKEN.matcher(s);
        long ms = 0, step = Long.MAX_VALUE;
        while (m.find()) {
            String word = m.group(2).toLowerCase(Locale.ROOT);
            long unit = switch (word.startsWith("mo") ? "mo" : word.substring(0, 1)) {
                case "y" -> 365L * 86_400_000;
                case "mo" -> 30L * 86_400_000;
                case "w" -> 7L * 86_400_000;
                case "d" -> 86_400_000L;
                case "h" -> 3_600_000L;
                case "m" -> 60_000L;
                default -> 1_000L;
            };
            ms += Long.parseLong(m.group(1)) * unit;
            step = Math.min(step, unit);
        }
        return step == Long.MAX_VALUE ? null : new Time(ms, step);
    }

    /** Keeps our own count while it fits what Hypixel shows, else moves it just inside. */
    public static long fit(long ours, Time shown) {
        if (ours < shown.ms()) return shown.ms();
        return ours >= shown.ms() + shown.step() ? shown.ms() + shown.step() - 1000 : ours;
    }

    private static void cookie(Profile p, Time t, long now) {
        p.cookieEnd = now + fit(p.cookieEnd > 0 ? p.cookieEnd - now : 0, t);
    }

    private static void god(Profile p, Time t) {
        p.godLeft = fit(Math.max(0, p.godLeft), t);
    }

    /** Set so that the next tick reports it as run out, or just "none" if we never saw it running. */
    private static void noCookie(Profile p) { p.cookieEnd = p.cookieEnd > 0 ? 1 : -1; }

    /**
     * The text under the tab list. noEffects is true when it says no effects are active at all, which the caller
     * has to see for a while before believing it.
     */
    public static boolean footer(Profile p, String footer, long now) {
        List<String> lines = new ArrayList<>();
        for (String raw : footer.split("\n")) {
            String line = clean(raw);
            if (!line.isEmpty()) lines.add(line);
        }
        boolean noEffects = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.contains("Cookie Buff") && i + 1 < lines.size()) {
                String next = lines.get(i + 1);
                Time t = time(next);
                if (next.startsWith("Not active")) noCookie(p);
                else if (t != null) cookie(p, t, now);
            }
            int god = line.indexOf("God Potion active!");
            if (god >= 0) {
                Time t = time(line.substring(god + "God Potion active!".length()));
                if (t != null) god(p, t);
            }
            if (line.startsWith("No effects active")) noEffects = true;
        }
        return noEffects;
    }

    /** The "God Potion: 4d" line of the tab list's Active Effects widget. */
    public static boolean tabLine(Profile p, String raw) {
        String line = clean(raw);
        if (!line.startsWith("God Potion:")) return false;
        Time t = time(line.substring("God Potion:".length()));
        if (t != null) god(p, t);
        return t != null;
    }

    /** True if the chat line was about one of the two. */
    public static boolean chat(Profile p, String raw, long now) {
        String line = clean(raw);
        if (ATE.matcher(line).matches()) {
            p.cookieEnd = Math.max(now, p.cookieEnd) + COOKIE_MS;
            return true;
        }
        Matcher m = DRANK.matcher(line);
        if (!m.matches()) return false;
        Time t = time(m.group(1));
        if (t == null) return false;
        p.godLeft = Math.max(0, p.godLeft) + t.ms();
        return true;
    }

    /** The cookie item's lore in the SkyBlock Menu or the Booster Cookie menu. */
    public static void cookieLore(Profile p, List<String> lore, long now) {
        for (String raw : lore) {
            String line = clean(raw);
            if (line.startsWith("Duration:")) {
                Time t = time(line);
                if (t != null) cookie(p, t, now);
            } else if (line.startsWith("Status: Not active") || line.equals("Booster Cookie active!")
                    && lore.stream().anyMatch(l -> clean(l).equals("You do not currently have a"))) {
                noCookie(p);
            }
        }
    }

    /** "Remaining: 105:01:34" on the God Potion in the /effects menu (seconds, minutes, hours, days from the right). */
    public static void effectsLore(Profile p, List<String> lore) {
        for (String raw : lore) {
            Matcher m = CLOCK.matcher(clean(raw));
            if (!m.find()) continue;
            String[] parts = m.group(1).split(":");
            long[] units = {1_000, 60_000, 3_600_000, 86_400_000};
            long ms = 0;
            for (int i = 0; i < parts.length; i++) ms += Long.parseLong(parts[parts.length - 1 - i]) * units[i];
            p.godLeft = ms;
            return;
        }
    }

    public static boolean godPaused(String island) {
        return island.equalsIgnoreCase("Private Island") || island.contains("Catacombs");
    }

    /** Counts the God Potion down by time played. An unknown island ("" = not on SkyBlock) does not count. */
    public static void play(Profile p, long ms, String island) {
        if (p.godLeft > 0 && !island.isEmpty() && !godPaused(island)) p.godLeft = Math.max(0, p.godLeft - ms);
    }

    /** True once, when the cookie has just run out. */
    public static boolean cookieRanOut(Profile p, long now) {
        if (p.cookieEnd <= 0 || p.cookieEnd > now) return false;
        p.cookieEnd = -1;
        return true;
    }

    /** True once, when the God Potion has just run out. */
    public static boolean godRanOut(Profile p) {
        if (p.godLeft != 0) return false;
        p.godLeft = -2;
        return true;
    }

    public static String format(long ms) {
        long s = ms / 1000, d = s / 86_400, h = s % 86_400 / 3600, m = s % 3600 / 60;
        if (d > 0) return d + "d " + h + "h";
        if (h > 0) return h + "h " + m + "m";
        return m > 0 ? m + "m " + s % 60 + "s" : s % 60 + "s";
    }
}
