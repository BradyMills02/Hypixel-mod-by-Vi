package vi.modid.items;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.LowestBinPrices;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Splits a SkyBlock item into what went into it (base item, enchant books, potato books, recombobulator, ...)
 * and prices each part. Everything is read from the item's hidden SkyBlock data (custom_data), not the lore,
 * so it doesn't depend on tooltip wording. Prices are what buying each part costs now (Bazaar instant buy,
 * else lowest BIN). Stars, reforges and gemstones aren't priced.
 */
public final class ItemBreakdown {

    /** One row. coins = 0 when unknown. xpLevels = -1 when the part costs no XP or the cost is unknown. */
    public record Part(String name, int count, double coins, int xpLevels, boolean xpUnknown, Kind kind) {}

    public enum Kind { BASE, ENCHANT, ULTIMATE, UPGRADE }

    /** Simple "applied N times" upgrades: custom_data key -> (display name, item id). */
    private static final String[][] COUNTED = {
            {"art_of_war_count", "The Art of War", "THE_ART_OF_WAR"},
            {"wood_singularity_count", "Wood Singularity", "WOOD_SINGULARITY"},
            {"farming_for_dummies_count", "Farming for Dummies", "FARMING_FOR_DUMMIES"},
            {"jalapeno_count", "Jalapeno Book", "JALAPENO_BOOK"},
            {"mana_disintegrator_count", "Mana Disintegrator", "MANA_DISINTEGRATOR"},
            {"tuned_transmission", "Transmission Tuner", "TRANSMISSION_TUNER"},
            {"polarvoid", "Polarvoid Book", "POLARVOID_BOOK"},
    };

    /** Yes/no upgrades: custom_data key -> (display name, item id). */
    private static final String[][] FLAGS = {
            {"rarity_upgrades", "Recombobulator 3000", "RECOMBOBULATOR_3000"},
            {"artOfPeaceApplied", "The Art of Peace", "THE_ART_OF_PEACE"},
            {"ethermerge", "Etherwarp Merger", "ETHERWARP_MERGER"},
            {"ethermerge", "Etherwarp Conduit", "ETHERWARP_CONDUIT"},
            {"divan_powder_coating", "Divan Powder Coating", "DIVAN_POWDER_COATING"},
            {"stats_book", "Book of Stats", "BOOK_OF_STATS"},
    };

    /** Enchants that level up with use: only the tier I book exists. */
    private static final Set<String> STACKING = Set.of(
            "absorb", "champion", "compact", "cultivating", "expertise", "hecatomb", "toxophilite");

    /** Items that come with Efficiency above V: how many of those levels are built in. */
    private static final Map<String, Integer> BUILT_IN_SILEX = Map.of("STONK_PICKAXE", 1, "PROMISING_SPADE", 5);

    private ItemBreakdown() {}

    public static List<Part> parts(CompoundTag tag) {
        List<Part> out = new ArrayList<>();
        String id = tag.getStringOr("id", "");
        boolean book = id.equals("ENCHANTED_BOOK");

        if (!book && !id.isEmpty()) out.add(new Part("Base item", 1, buyPrice(id), -1, false, Kind.BASE));

        CompoundTag ench = tag.getCompoundOrEmpty("enchantments");
        List<String> keys = new ArrayList<>(ench.keySet());
        keys.sort((a, b) -> Boolean.compare(b.startsWith("ultimate_"), a.startsWith("ultimate_")));
        for (String key : keys) {
            int tier = ench.getIntOr(key, 0);
            if (tier <= 0) continue;
            // Efficiency above V is not a book: it is Silex, one per level, on top of Efficiency V.
            if (!book && key.equals("efficiency") && tier > 5) {
                int builtIn = BUILT_IN_SILEX.getOrDefault(id, 0);
                int silex = tier - 5 - builtIn;
                if (builtIn == 0) out.add(new Part(enchantName(key, 5), 1, ItemPricer.bazaar().instantBuy(bookId(key, 5)),
                        EnchantXp.levels(key, 5), false, Kind.ENCHANT));
                if (silex > 0) out.add(new Part("Silex", silex, buyPrice("SIL_EX") * silex, -1, false, Kind.UPGRADE));
                continue;
            }
            int bookTier = STACKING.contains(key) ? 1 : tier;
            int lv = EnchantXp.levels(key, bookTier);
            double coins = ItemPricer.bazaar().instantBuy(bookId(key, bookTier));
            out.add(new Part(enchantName(key, tier), 1, coins, lv, lv < 0,
                    key.startsWith("ultimate_") ? Kind.ULTIMATE : Kind.ENCHANT));
        }

        int potato = tag.getIntOr("hot_potato_count", 0);
        if (potato > 0) {
            int hot = Math.min(10, potato), fuming = Math.max(0, potato - 10);
            out.add(new Part("Hot Potato Book", hot, buyPrice("HOT_POTATO_BOOK") * hot, -1, false, Kind.UPGRADE));
            if (fuming > 0)
                out.add(new Part("Fuming Potato Book", fuming, buyPrice("FUMING_POTATO_BOOK") * fuming, -1, false, Kind.UPGRADE));
        }
        for (String[] c : COUNTED) {
            int n = tag.getIntOr(c[0], 0);
            if (n > 0) out.add(new Part(c[1], n, buyPrice(c[2]) * n, -1, false, Kind.UPGRADE));
        }
        for (String[] f : FLAGS) {
            if (!book && !f[2].equals(id) && tag.getIntOr(f[0], 0) > 0)
                out.add(new Part(f[1], 1, buyPrice(f[2]), -1, false, Kind.UPGRADE));
        }
        ListTag scrolls = tag.getListOrEmpty("ability_scroll");
        for (int i = 0; i < scrolls.size(); i++) {
            String s = scrolls.getStringOr(i, "");
            if (!s.isEmpty()) out.add(new Part(Text.titleCase(s.toLowerCase(Locale.ROOT).replace('_', ' ')), 1,
                    buyPrice(s), -1, false, Kind.UPGRADE));
        }
        return out;
    }

    /** The id this item is sold under on the Bazaar. Books have one per enchant, so a book with several has none (""). */
    public static String bazaarId(CompoundTag tag) {
        String id = tag.getStringOr("id", "");
        if (!id.equals("ENCHANTED_BOOK")) return id;
        CompoundTag ench = tag.getCompoundOrEmpty("enchantments");
        if (ench.keySet().size() != 1) return "";
        String key = ench.keySet().iterator().next();
        return bookId(key, ench.getIntOr(key, 0));
    }

    private static String bookId(String enchant, int tier) { return "ENCHANTMENT_" + enchant.toUpperCase(Locale.ROOT) + "_" + tier; }

    /** What buying one costs right now: Bazaar instant buy, else auction lowest BIN, else 0. */
    public static double buyPrice(String id) {
        BazaarPrices bz = ItemPricer.bazaar();
        double p = bz.instantBuy(id);
        return p > 0 ? p : LowestBinPrices.SHARED.price(id);
    }

    static String enchantName(String key, int tier) {
        // these two keep "Ultimate" in their name in game
        boolean drop = key.startsWith("ultimate_") && !key.equals("ultimate_wise") && !key.equals("ultimate_jerry");
        String k = drop ? key.substring("ultimate_".length()) : key;
        String name = Text.titleCase(k.replace('_', ' '));
        for (var e : ItemPricer.RENAMED_ENCHANTS.entrySet()) if (e.getValue().equalsIgnoreCase(k)) name = e.getKey();
        return name + " " + roman(tier);
    }

    static String roman(int n) {
        if (n <= 0 || n > 39) return String.valueOf(n);
        String[] tens = {"", "X", "XX", "XXX"};
        String[] ones = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX"};
        return tens[n / 10] + ones[n % 10];
    }
}
