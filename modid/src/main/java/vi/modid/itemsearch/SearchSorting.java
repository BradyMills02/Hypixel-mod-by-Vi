package vi.modid.itemsearch;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/*
 * Sort orders and search matching adapted from SkyOcean (SortModes.kt, ItemSearchScreen.kt), MIT licence,
 * see assets/modbyvi/itemsearch/SKYOCEAN_LICENSE.txt. No game classes, so it can be tested alone.
 */
public final class SearchSorting {
    private SearchSorting() {}

    private static final Pattern CODES = Pattern.compile("\u00a7.");
    private static final Pattern RARITY = Pattern.compile(
            "\\b(UNCOMMON|COMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|VERY SPECIAL|SPECIAL)\\b");
    private static final List<String> TIERS = List.of(
            "COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE", "SPECIAL", "VERY SPECIAL");

    /** What sorting looks at. rarity is from {@link #rarity}, price is for the whole amount. */
    public record Sortable(String name, long count, int rarity, double price) {}

    public enum Mode {
        AMOUNT("Amount"), PRICE("Price"), RARITY("Rarity");

        public final String label;

        Mode(String label) { this.label = label; }

        /** Ascending (the default) is biggest first, as SkyOcean does it; names are A to Z. */
        public Comparator<Sortable> comparator(boolean ascending) {
            Comparator<Sortable> name = Comparator.comparing(Sortable::name, String.CASE_INSENSITIVE_ORDER);
            Comparator<Sortable> amount = Comparator.comparingLong(Sortable::count).reversed();
            Comparator<Sortable> rarity = Comparator.comparingInt(Sortable::rarity).reversed();
            Comparator<Sortable> price = Comparator.comparingDouble(Sortable::price).reversed();
            Comparator<Sortable> c = switch (this) {
                case AMOUNT -> amount.thenComparing(name).thenComparing(rarity);
                case PRICE -> price.thenComparing(name);
                case RARITY -> rarity.thenComparing(amount).thenComparing(name);
            };
            return ascending ? c : c.reversed();
        }
    }

    /**
     * How rare an item is, higher is rarer, -1 if unknown. The rarity line near the bottom of the lore wins
     * (an upgraded item is above its item list tier), else the item list's tier, e.g. "VERY_SPECIAL".
     */
    public static int rarity(List<String> lore, String tier) {
        if (lore != null) {
            for (int i = lore.size() - 1; i >= 0 && i >= lore.size() - 3; i--) {
                String line = CODES.matcher(lore.get(i)).replaceAll("").trim();
                // the rarity line is all capitals, with one scrambled letter each side when upgraded
                line = line.replaceAll("^\\S\\s+|\\s+\\S$", "");
                var m = RARITY.matcher(line);
                if (line.equals(line.toUpperCase(Locale.ROOT)) && m.find() && m.start() == 0) return TIERS.indexOf(m.group(1));
            }
        }
        return tier == null ? -1 : TIERS.indexOf(tier.replace('_', ' '));
    }

    /** Every word of the query is in the name, or the whole query is in one lore line. */
    public static boolean matches(String query, String name, List<String> lore) {
        String q = query.toLowerCase(Locale.ROOT).trim();
        if (q.isEmpty()) return true;
        String n = name.toLowerCase(Locale.ROOT);
        boolean all = true;
        for (String w : q.split("\\s+")) all &= n.contains(w);
        if (all) return true;
        if (lore != null) {
            for (String l : lore) if (CODES.matcher(l).replaceAll("").toLowerCase(Locale.ROOT).contains(q)) return true;
        }
        return false;
    }

    /** The short number on a slot: 950, 1k, 64k, 2M. */
    public static String shortCount(long n) {
        if (n < 1_000) return Long.toString(n);
        if (n < 999_500) return Math.round(n / 1_000.0) + "k";
        if (n < 999_500_000) return Math.round(n / 1_000_000.0) + "M";
        return Math.round(n / 1_000_000_000.0) + "B";
    }
}
