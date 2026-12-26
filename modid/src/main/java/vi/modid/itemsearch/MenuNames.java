package vi.modid.itemsearch;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads SkyBlock menu titles and lore. The wording was checked against SkyblockAPI and SkyOcean; nothing was
 * copied from them. No game classes, so it can be tested alone.
 */
public final class MenuNames {
    /** kind of place, the id it is saved under, and what the player sees. */
    public record Menu(ItemIndex.Kind kind, String id, String label) {}

    private static final Pattern COLOR = Pattern.compile("§.");
    /** Hypixel puts icon characters from the private use area in some titles. */
    private static final Pattern JUNK = Pattern.compile("[^\\p{L}\\p{N}\\p{P}\\p{Zs}\\p{S}]");
    private static final Pattern ENDER = Pattern.compile("^Ender Chest \\((\\d+)/\\d+\\)$");
    private static final Pattern BACKPACK = Pattern.compile("^(.*Backpack).*\\(Slot #(\\d+)\\)$");
    private static final Pattern WARDROBE = Pattern.compile(
            "^(?:\\((\\d+)/\\d+\\) )?(Armor Sets|Equipment Sets|Wardrobe)(?: \\((\\d+)/\\d+\\))?$");
    private static final Pattern ACCESSORY = Pattern.compile(
            "^(?:\\((\\d+)/\\d+\\) )?Accessory Bag(?: \\((\\d+)/\\d+\\))?$");
    private static final Pattern SACK = Pattern.compile("^.* Sack$");
    private static final Pattern STORED = Pattern.compile("^\\s*Stored: ([\\d,.]+[kKmM]?)\\s*/.*$");
    private static final Pattern GEMS = Pattern.compile("^\\s*(Rough|Flawed|Fine): ([\\d,]+).*$");
    private static final Pattern AMOUNT = Pattern.compile("^\\s*Amount: ([\\d,]+).*$");
    private static final Pattern FILTER = Pattern.compile("^\\s*▶ (Rough|Flawed|Fine)\\s*$");
    private static final Pattern EQUIPPED = Pattern.compile("^Slot \\d+: Equipped$");

    private MenuNames() {}

    public static String clean(String s) {
        if (s == null) return "";
        return JUNK.matcher(COLOR.matcher(s).replaceAll("")).replaceAll("").trim().replaceAll("\\s+", " ");
    }

    /** Which storage menu a title belongs to, or null. Island chests are handled by their block instead. */
    public static Menu parse(String title) {
        String t = clean(title);
        Matcher m = ENDER.matcher(t);
        if (m.matches()) return new Menu(ItemIndex.Kind.ENDER_CHEST, "ender_" + m.group(1), "Ender Chest " + m.group(1));
        m = BACKPACK.matcher(t);
        if (m.matches()) return new Menu(ItemIndex.Kind.BACKPACK, "backpack_" + m.group(2), "Backpack " + m.group(2));
        m = WARDROBE.matcher(t);
        if (m.matches()) {
            String page = m.group(1) != null ? m.group(1) : m.group(3) != null ? m.group(3) : "1";
            boolean equip = m.group(2).startsWith("Equipment");
            return new Menu(ItemIndex.Kind.WARDROBE, (equip ? "equipment_" : "wardrobe_") + page,
                    (equip ? "Equipment Wardrobe " : "Wardrobe ") + page);
        }
        m = ACCESSORY.matcher(t);
        if (m.matches()) {
            String page = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : "1";
            return new Menu(ItemIndex.Kind.ACCESSORY_BAG, "accessory_" + page, "Accessory Bag " + page);
        }
        if (t.equals("Personal Vault")) return new Menu(ItemIndex.Kind.VAULT, "vault", "Personal Vault");
        if (SACK.matcher(t).matches()) return new Menu(ItemIndex.Kind.SACK, "sack_" + t, t);
        return null;
    }

    public static boolean isChestTitle(String title) {
        String t = clean(title);
        return t.equals("Chest") || t.equals("Large Chest");
    }

    public static boolean isEquippedButton(String name) { return EQUIPPED.matcher(clean(name)).matches(); }

    /** The "Stored: 1,234/2,240" amount of a sack item, or -1 if the lore has no such line. */
    public static long stored(List<String> lore) {
        for (String line : lore) {
            Matcher m = STORED.matcher(clean(line));
            if (m.matches()) return number(m.group(1));
        }
        return -1;
    }

    /** The gemstone sack lists each quality in one item's lore: "Rough: 12", "Flawed: 3", "Fine: 1". */
    public static Map<String, Long> gems(List<String> lore) {
        Map<String, Long> out = new HashMap<>();
        for (String line : lore) {
            Matcher m = GEMS.matcher(clean(line));
            if (m.matches()) out.put(m.group(1), number(m.group(2)));
        }
        return out;
    }

    /** A filtered gemstone sack item shows just "Amount: 12". -1 if there is no such line. */
    public static long amount(List<String> lore) {
        for (String line : lore) {
            Matcher m = AMOUNT.matcher(clean(line));
            if (m.matches()) return number(m.group(1));
        }
        return -1;
    }

    /** The quality the gemstone sack's filter button has picked, or null for no filter. */
    public static String gemFilter(List<String> lore) {
        for (String line : lore) {
            Matcher m = FILTER.matcher(clean(line));
            if (m.matches()) return m.group(1);
        }
        return null;
    }

    static long number(String s) {
        String t = s.replace(",", "").toLowerCase(java.util.Locale.ROOT);
        double mult = t.endsWith("k") ? 1e3 : t.endsWith("m") ? 1e6 : 1;
        if (mult != 1) t = t.substring(0, t.length() - 1);
        try { return Math.round(Double.parseDouble(t) * mult); }
        catch (NumberFormatException e) { return -1; }
    }
}
