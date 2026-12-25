package vi.modid.cakes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When each Century Cake runs out, per SkyBlock profile, and which reminder is due. No game code in here.
 * The chat wording is confirmed from the owner's logs (October to December 2026):
 *   Yum! You gain +1✯ Magic Find for 48 hours!          (the cake was not active)
 *   Big Yum! You refresh +1✯ Magic Find for 48 hours!   (it still was)
 * Cakes are eaten a whole plate at a time, seconds apart, so one reminder covers all that run out together.
 */
public final class CakeTimers {
    private static final Pattern EAT = Pattern.compile("^(?:Big )?Yum! You (?:gain|refresh) \\+[\\d.,]+(.+?) for (\\d+) hours?!$");
    private static final Pattern NOT_NAME = Pattern.compile("[^A-Za-z ']");
    /** Cakes running out within this long of each other belong to one plate. */
    static final long PLATE_MS = 5 * 60_000L;
    /** Not eaten again for this long: you have stopped using that cake, so stop asking. */
    static final long FORGET_MS = 7 * 24 * 3_600_000L;

    public record Eaten(String stat, long hours) {}

    /** One profile's cakes. Public fields: this is what the config file holds. */
    public static final class Plate {
        /** Stat name to the epoch ms it runs out. */
        public Map<String, Long> ends = new TreeMap<>();
        /** The run-out time the early warning was last given for. */
        public long warnedFor;
        /** When the "ran out" reminder was last given, and for how many cakes. 0 = not yet. */
        public long remindedAt;
        public int remindedCount;
    }

    public enum Kind { SOON, OVER }

    /** stats: the cakes it is about. endsAt: when the first of them runs out. */
    public record Reminder(Kind kind, List<String> stats, long endsAt) {}

    private Map<String, Plate> plates = new HashMap<>();

    /** The cake a chat line is about, or null. */
    public static Eaten parse(String line) {
        Matcher m = EAT.matcher(line);
        if (!m.matches()) return null;
        String stat = NOT_NAME.matcher(m.group(1)).replaceAll("").trim(); // drops the stat's symbol (Rift Time's is a Cyrillic letter)
        return stat.isEmpty() ? null : new Eaten(stat, Long.parseLong(m.group(2)));
    }

    public Map<String, Plate> plates() { return plates; }

    public void load(Map<String, Plate> saved) {
        plates = new HashMap<>();
        if (saved == null) return;
        saved.forEach((k, v) -> { if (v != null && v.ends != null) plates.put(k, v); });
    }

    public Plate plate(String profile) { return plates.get(profile); }

    public void eat(String profile, Eaten cake, long now) {
        Plate p = plates.computeIfAbsent(profile, k -> new Plate());
        p.ends.put(cake.stat(), now + cake.hours() * 3_600_000L);
        if (over(p, now).isEmpty()) { p.remindedAt = 0; p.remindedCount = 0; }
        else p.remindedCount = Math.min(p.remindedCount, over(p, now).size());
    }

    public void forget(String profile) { plates.remove(profile); }

    /** Drops cakes you stopped eating long ago. True if anything changed. */
    public boolean tidy(String profile, long now) {
        Plate p = plates.get(profile);
        return p != null && p.ends.values().removeIf(end -> now - end > FORGET_MS);
    }

    public static List<String> over(Plate p, long now) {
        List<String> out = new ArrayList<>();
        p.ends.forEach((stat, end) -> { if (end <= now) out.add(stat); });
        return out;
    }

    /** When the next cake still active runs out, 0 if none is active. */
    public static long nextEnd(Plate p, long now) {
        return p.ends.values().stream().filter(e -> e > now).mapToLong(Long::longValue).min().orElse(0);
    }

    /**
     * The reminder to give now, or null. Marks it as given. earlyMs and repeatMs may be 0 for off.
     * "Ran out" waits while the rest of the same plate is still running out, so a plate gives one reminder, not twenty.
     */
    public Reminder due(String profile, long now, long earlyMs, long repeatMs) {
        Plate p = plates.get(profile);
        if (p == null || p.ends.isEmpty()) return null;
        List<String> over = over(p, now);
        long next = nextEnd(p, now);
        if (!over.isEmpty()) {
            long newest = over.stream().mapToLong(p.ends::get).max().orElse(0);
            boolean plateDone = next == 0 || next - newest > PLATE_MS;
            boolean more = over.size() > p.remindedCount;
            boolean again = repeatMs > 0 && p.remindedAt > 0 && now - p.remindedAt >= repeatMs;
            if (plateDone && (more || again)) {
                p.remindedAt = now;
                p.remindedCount = over.size();
                return new Reminder(Kind.OVER, over, over.stream().mapToLong(p.ends::get).min().orElse(0));
            }
        }
        if (earlyMs > 0 && next > 0 && next - now <= earlyMs && next > p.warnedFor) {
            List<String> soon = new ArrayList<>();
            long last = next;
            for (Map.Entry<String, Long> e : p.ends.entrySet()) {
                if (e.getValue() < next || e.getValue() > next + PLATE_MS) continue;
                soon.add(e.getKey());
                last = Math.max(last, e.getValue());
            }
            p.warnedFor = last;
            return new Reminder(Kind.SOON, soon, next);
        }
        return null;
    }

    /** "Magic Find Cake", "Speed and Health Cakes", or "20 Century Cakes" for more than three. */
    public static String describe(List<String> stats) {
        int n = stats.size();
        if (n > 3) return n + " Century Cakes";
        if (n == 1) return stats.get(0) + " Cake";
        return String.join(", ", stats.subList(0, n - 1)) + " and " + stats.get(n - 1) + " Cakes";
    }
}
