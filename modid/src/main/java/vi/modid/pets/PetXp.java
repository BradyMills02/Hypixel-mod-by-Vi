package vi.modid.pets;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pet XP per hour and time to the top level, from the tab list's Pet lines. No game classes, so it can be checked on its own. */
public final class PetXp {
    /** XP needed for each level. A rarity starts further down the list: see OFFSETS. */
    private static final int[] TABLE = {100, 110, 120, 130, 145, 160, 175, 190, 210, 230, 250, 275, 300, 330, 360, 400,
            440, 490, 540, 600, 660, 730, 800, 880, 960, 1050, 1150, 1260, 1380, 1510, 1650, 1800, 1960, 2130, 2310,
            2500, 2700, 2920, 3160, 3420, 3700, 4000, 4350, 4750, 5200, 5700, 6300, 7000, 7800, 8700, 9700, 10800,
            12000, 13300, 14700, 16200, 17800, 19500, 21300, 23200, 25200, 27400, 29800, 32400, 35200, 38200, 41400,
            44800, 48400, 52200, 56200, 60400, 64800, 69400, 74200, 79200, 84700, 90700, 97200, 104200, 111700,
            119700, 128200, 137200, 146700, 156700, 167700, 179700, 192700, 206700, 221700, 237700, 254700, 272700,
            291700, 311700, 333700, 357700, 383700, 411700, 441700, 476700, 516700, 561700, 611700, 666700, 726700,
            791700, 861700, 936700, 1016700, 1101700, 1191700, 1286700, 1386700, 1496700, 1616700, 1746700, 1886700};
    private static final int[] OFFSETS = {0, 6, 11, 16, 20}; // common, uncommon, rare, epic, legendary and mythic
    private static final int DRAGON_LEVEL = 1_886_700; // every level from 100 to 200
    /** Longer without XP than this counts as away: that time is left out of the rate. */
    static final long IDLE_MS = 180_000;
    private static final long WINDOW_MS = 900_000, MIN_MS = 60_000;

    private static final Pattern XP = Pattern.compile(
            "^(?:(MAX LEVEL)|\\+([\\d,.]+[kKMB]?) XP|([\\d,.]+[kKMB]?)/([\\d,.]+[kKMB]?) XP(?: \\([\\d.]+%\\))?)$");

    /** One reading. next is 0 once the pet is at the top (max), where current is the XP past it, or -1 if not shown. */
    public record Reading(String pet, int level, double current, double next, double nextStep, boolean max) {}

    private record Step(long ms, double xp) {}

    private final Deque<Step> steps = new ArrayDeque<>();
    private Reading last;
    private long lastGain;

    /** The pet and XP in the tab list's Pet lines, or null when they are not there. */
    public static Reading read(List<String> section) {
        if (section.isEmpty()) return null;
        PetText.Name name = PetText.item(section.get(0));
        if (name == null) return null;
        for (int i = 1; i < section.size(); i++) {
            Matcher m = XP.matcher(section.get(i).trim());
            if (!m.matches()) continue;
            if (m.group(1) != null) return new Reading(name.name(), name.level(), -1, 0, 0, true);
            if (m.group(2) != null) return new Reading(name.name(), name.level(), amount(m.group(2)), 0, 0, true);
            return new Reading(name.name(), name.level(), amount(m.group(3)), amount(m.group(4)), step(m.group(4)), false);
        }
        return null;
    }

    private static double unit(String s) {
        return switch (Character.toLowerCase(s.charAt(s.length() - 1))) {
            case 'k' -> 1e3;
            case 'm' -> 1e6;
            case 'b' -> 1e9;
            default -> 1;
        };
    }

    static double amount(String s) {
        double unit = unit(s);
        String n = (unit == 1 ? s : s.substring(0, s.length() - 1)).replace(",", "");
        try {
            return Double.parseDouble(n) * unit;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** How much a shortened number like 1.4M can be off by. */
    private static double step(String s) {
        int dot = s.indexOf('.'), digits = dot < 0 ? 0 : (int) s.substring(dot + 1).chars().filter(Character::isDigit).count();
        return unit(s) / Math.pow(10, digits);
    }

    public static boolean isDragon(String pet) {
        return pet.equals("Golden Dragon") || pet.equals("Jade Dragon") || pet.equals("Rose Dragon");
    }

    public static int cap(String pet) { return isDragon(pet) ? 200 : 100; }

    /** Which rarity's start in the table gives this "XP for the next level", or -1. */
    static int offset(Reading r) {
        if (isDragon(r.pet())) return 20;
        if (r.level() < 1 || r.level() >= 100) return -1;
        int best = -1;
        double off = Math.max(1, r.nextStep());
        for (int o : OFFSETS) {
            double d = Math.abs(TABLE[o + r.level() - 1] - r.next());
            if (d <= off) { best = o; off = d; }
        }
        return best;
    }

    private static double need(int level, int offset) {
        return level < 100 ? TABLE[offset + level - 1] : DRAGON_LEVEL;
    }

    /** XP still missing to the top level, or -1 when the numbers do not fit the table. */
    public static double remaining(Reading r) {
        if (r.max() || r.level() >= cap(r.pet())) return 0;
        int o = offset(r);
        if (o < 0) return -1;
        double left = Math.max(0, r.next() - r.current());
        for (int l = r.level() + 1; l < cap(r.pet()); l++) left += need(l, o);
        return left;
    }

    /** XP gained from one reading to the next, or -1 when it cannot be the same pet carrying on. */
    static double gain(Reading a, Reading b) {
        if (!a.pet().equals(b.pet()) || b.level() < a.level() || b.level() > a.level() + 5) return -1;
        if (b.level() == a.level()) {
            if (a.max() != b.max() || b.current() < a.current()) return -1;
            return b.current() - a.current();
        }
        if (a.max()) return -1;
        int o = offset(a);
        if (o < 0) return -1;
        double xp = Math.max(0, a.next() - a.current()) + Math.max(0, b.current()); // past the top level: only what shows
        for (int l = a.level() + 1; l < b.level(); l++) xp += need(l, o);
        return xp;
    }

    /** Forget the pet and its rate (another pet was equipped). */
    public void reset() {
        steps.clear();
        last = null;
        lastGain = 0;
    }

    /** Takes a new reading. The first XP gain only starts the clock, as we do not know how long it took. */
    public void add(Reading r, long now) {
        double xp = last == null ? -1 : gain(last, r);
        if (xp < 0) {
            reset();
            last = r;
            return;
        }
        last = r;
        if (xp == 0) return;
        if (lastGain > 0 && now - lastGain <= IDLE_MS) steps.add(new Step(now - lastGain, xp));
        lastGain = now;
        long total = steps.stream().mapToLong(Step::ms).sum();
        while (!steps.isEmpty() && total - steps.peekFirst().ms() >= WINDOW_MS) total -= steps.removeFirst().ms();
    }

    public Reading last() { return last; }

    /** XP per hour, or -1 while there is not yet a minute of gains to go on. */
    public double perHour() {
        long ms = steps.stream().mapToLong(Step::ms).sum();
        return ms < MIN_MS ? -1 : steps.stream().mapToDouble(Step::xp).sum() * 3_600_000 / ms;
    }

    public boolean paused(long now) { return lastGain > 0 && now - lastGain > IDLE_MS; }

    /** The one line shown to the player. */
    public String line(long now) {
        if (last == null) return "Pet XP: turn on the Pet widget in the tab list (/widget)";
        double rate = perHour();
        boolean top = last.max() || last.level() >= cap(last.pet());
        if (rate < 0) return top ? "Pet XP: max level" : "Pet XP: no rate yet" + (paused(now) ? " (paused)" : "");
        String out = "Pet XP: " + shortNumber(rate) + "/h";
        if (top) out += ", max level";
        else {
            double left = remaining(last);
            if (left >= 0 && rate > 0) out += ", level " + cap(last.pet()) + " in " + time(left / rate);
        }
        return paused(now) ? out + " (paused)" : out;
    }

    static String shortNumber(double v) {
        if (v >= 1e6) return String.format(Locale.ROOT, "%.1fM", v / 1e6);
        if (v >= 1e3) return String.format(Locale.ROOT, "%.1fk", v / 1e3);
        return String.valueOf(Math.round(v));
    }

    static String time(double hours) {
        long m = Math.max(1, Math.round(hours * 60));
        if (m >= 100_000 * 60L) return "a very long time";
        if (m >= 1440) return m / 1440 + "d " + m % 1440 / 60 + "h";
        return m >= 60 ? m / 60 + "h " + m % 60 + "m" : m + "m";
    }
}
