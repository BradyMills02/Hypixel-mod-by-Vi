package vi.modid.bazaar;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure logic for Bazaar price alerts: typed prices, readable names, search and arm / re-arm. No game classes. */
public final class AlertLogic {
    private static final Pattern PRICE = Pattern.compile("^(\\d+(?:\\.\\d*)?|\\.\\d+)\\s*([kmb])?$");
    private static final Pattern ENCHANT = Pattern.compile("^ENCHANTMENT_(.+)_(\\d{1,3})$");

    /** Legacy ids whose words say nothing about the item. */
    private static final Map<String, String> LEGACY_NAMES = Map.ofEntries(
            Map.entry("LOG", "Oak Log"), Map.entry("LOG:1", "Spruce Log"), Map.entry("LOG:2", "Birch Log"),
            Map.entry("LOG:3", "Jungle Log"), Map.entry("LOG_2", "Acacia Log"), Map.entry("LOG_2:1", "Dark Oak Log"),
            Map.entry("INK_SACK", "Ink Sac"), Map.entry("INK_SACK:3", "Cocoa Beans"), Map.entry("INK_SACK:4", "Lapis Lazuli"),
            Map.entry("RAW_FISH", "Raw Fish"), Map.entry("RAW_FISH:1", "Raw Salmon"), Map.entry("RAW_FISH:2", "Clownfish"),
            Map.entry("RAW_FISH:3", "Pufferfish"), Map.entry("SAND:1", "Red Sand"));

    private AlertLogic() {}

    /** "1500", "1,500", "1.5k", "2m", "1b" -> coins; 0 if it is not a usable price. */
    public static double parsePrice(String text) {
        if (text == null) return 0;
        Matcher m = PRICE.matcher(text.replace(",", "").trim().toLowerCase(Locale.ROOT));
        if (!m.matches()) return 0;
        double v = Double.parseDouble(m.group(1));
        String suffix = m.group(2);
        if (suffix != null) v *= suffix.equals("k") ? 1e3 : suffix.equals("m") ? 1e6 : 1e9;
        return v > 0 && v <= 1e15 ? v : 0;
    }

    public static String formatPrice(double v) {
        if (!(v > 0)) return "none";
        String s = String.format(Locale.ROOT, v >= 1_000_000 ? "%,.0f" : "%,.1f", v);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    /** A readable name for a Bazaar product id that the item list does not know. */
    public static String prettyName(String id) {
        String legacy = LEGACY_NAMES.get(id);
        if (legacy != null) return legacy;
        Matcher m = ENCHANT.matcher(id);
        if (m.matches()) {
            String base = m.group(1);
            // In game most ultimate enchants drop the word "Ultimate".
            if (base.equals("ULTIMATE_REITERATE")) base = "DUPLEX";
            else if (base.startsWith("ULTIMATE_") && !base.equals("ULTIMATE_WISE") && !base.equals("ULTIMATE_JERRY")) {
                base = base.substring("ULTIMATE_".length());
            }
            return title(base) + " " + roman(Integer.parseInt(m.group(2))) + " (Enchanted Book)";
        }
        if (id.startsWith("SHARD_")) return title(id.substring(6)) + " Shard";
        if (id.startsWith("ESSENCE_")) return title(id.substring(8)) + " Essence";
        return title(id);
    }

    /** Text the picker searches: the name, plus the words of the id so "sharpness 7" and "ultimate" work too. */
    public static String searchKey(String id, String name) {
        String key = name + " " + (id.startsWith("ENCHANTMENT_") ? id.replace('_', ' ') : "");
        return key.toLowerCase(Locale.ROOT);
    }

    /** Every typed word has to appear somewhere in the key. */
    public static boolean matches(String searchKey, String query) {
        for (String w : query.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
            if (!searchKey.contains(w)) return false;
        }
        return true;
    }

    public static List<String> words(String id) {
        List<String> out = new ArrayList<>();
        for (String w : id.split("[_: ]+")) if (!w.isEmpty()) out.add(w);
        return out;
    }

    private static String title(String id) {
        StringBuilder b = new StringBuilder();
        for (String w : words(id)) {
            if (!b.isEmpty()) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1).toLowerCase(Locale.ROOT));
        }
        return b.isEmpty() ? id : b.toString();
    }

    private static String roman(int n) {
        String[] r = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 1 && n <= r.length ? r[n - 1] : String.valueOf(n);
    }

    /**
     * Checks one alert against a new price. Returns true when it starts firing now: the condition is true and it was
     * armed. A firing alert stops by itself once the condition is false, which also re-arms a dismissed one.
     * A missing or zero price changes nothing.
     */
    public static boolean step(PriceAlert a, double price) {
        if (!a.enabled || !(price > 0) || Double.isInfinite(price)) return false;
        boolean met = a.above ? price >= a.target : price <= a.target;
        if (!met) {
            a.armed = true;
            a.firing = false;
            return false;
        }
        if (!a.armed) return false;
        a.armed = false;
        a.firing = true;
        return true;
    }

    /** Silences this crossing. It stays unarmed until the price has moved away. False if it was not firing. */
    public static boolean dismiss(PriceAlert a) {
        if (!a.firing) return false;
        a.firing = false;
        return true;
    }

    /** Back to waiting, used when an alert is switched off or on. */
    public static void reset(PriceAlert a) {
        a.armed = true;
        a.firing = false;
    }

    /** Whether to post the reminder lines now: right away for a new alert, otherwise once per interval. */
    public static boolean remindNow(boolean newFire, boolean anyFiring, long now, long last, long intervalMs) {
        return anyFiring && (newFire || now - last >= intervalMs);
    }
}
