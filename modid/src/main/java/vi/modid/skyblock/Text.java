package vi.modid.skyblock;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Small text and item helpers shared by the fishing, foraging and rare-drop features. */
public final class Text {
    private static final Pattern COLOR = Pattern.compile("§.");
    private static final Pattern TRAILING_PARENS = Pattern.compile("\\s*\\([^)]*\\)\\s*$");

    private Text() {}

    /** Removes § colour codes and trims. */
    public static String strip(String s) { return s == null ? "" : COLOR.matcher(s).replaceAll("").trim(); }

    /** "Enchanted Raw Salmon (Fishing Sack)" -> "Enchanted Raw Salmon". */
    public static String dropParens(String s) { return TRAILING_PARENS.matcher(s).replaceAll("").trim(); }

    /** Lowercase, letters/digits/spaces only. Used to compare names. */
    public static String norm(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : strip(s).toCharArray()) if (Character.isLetterOrDigit(ch) || ch == ' ') b.append(Character.toLowerCase(ch));
        return b.toString().trim().replaceAll("\\s+", " ");
    }

    /** "1,234" / "1.5k" / "2M" -> number; 0 if it can't be read. */
    public static long amount(String s) {
        if (s == null) return 0;
        String t = s.replace(",", "").trim().toLowerCase(Locale.ROOT);
        double mult = 1;
        if (t.endsWith("k")) { mult = 1e3; t = t.substring(0, t.length() - 1); }
        else if (t.endsWith("m")) { mult = 1e6; t = t.substring(0, t.length() - 1); }
        else if (t.endsWith("b")) { mult = 1e9; t = t.substring(0, t.length() - 1); }
        try { return Math.round(Double.parseDouble(t) * mult); }
        catch (NumberFormatException e) { return 0; }
    }

    /** First hover text found on a chat component or any of its siblings, or null. */
    public static String hoverText(Component c) {
        if (c.getStyle().getHoverEvent() instanceof HoverEvent.ShowText st) return st.value().getString();
        for (Component sibling : c.getSiblings()) {
            String r = hoverText(sibling);
            if (r != null) return r;
        }
        return null;
    }

    /**
     * Every hover text on a chat component and its siblings, joined by newlines. A [Sacks] message has one hover
     * per part: "+12 items" (Added items) and "-3 items" (Removed items).
     */
    public static String allHoverText(Component c) {
        StringBuilder b = new StringBuilder();
        collectHovers(c, b);
        return b.isEmpty() ? null : b.toString();
    }

    private static void collectHovers(Component c, StringBuilder b) {
        if (c.getStyle().getHoverEvent() instanceof HoverEvent.ShowText st && b.indexOf(st.value().getString()) < 0) { // "+12" and "items" may share one
            if (!b.isEmpty()) b.append('\n');
            b.append(st.value().getString());
        }
        for (Component sibling : c.getSiblings()) collectHovers(sibling, b);
    }

    /** Plain name of an item as shown in game, colour codes removed. */
    public static String name(ItemStack stack) { return stack.isEmpty() ? "" : strip(stack.getHoverName().getString()); }

    /** The item's lore lines, plain text. */
    public static List<String> lore(ItemStack stack) {
        List<String> out = new ArrayList<>();
        if (stack.isEmpty()) return out;
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) for (Component c : lore.lines()) out.add(strip(c.getString()));
        return out;
    }

    /** SkyBlock item id (e.g. "ROD_OF_THE_SEA"), or "" for non-SkyBlock items. */
    public static String skyblockId(ItemStack stack) {
        if (stack.isEmpty()) return "";
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return "";
        CompoundTag tag = data.copyTag();
        return tag.getStringOr("id", "");
    }

    /** SkyBlock item uuid (only unique items like armor, tools and accessories have one), or "". */
    public static String skyblockUuid(ItemStack stack) {
        if (stack.isEmpty()) return "";
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr("uuid", "");
    }

    /**
     * The rarity line at the bottom of SkyBlock lore ends with the item type, e.g. "LEGENDARY FISHING ROD",
     * "EPIC AXE", "RARE FISHING WEAPON". True if that line ends with one of the given types.
     */
    public static boolean itemTypeIs(ItemStack stack, String... types) {
        List<String> lore = lore(stack);
        for (int i = lore.size() - 1; i >= 0 && i >= lore.size() - 3; i--) {
            // an upgraded (recombobulated) item has a scrambled letter on both sides: "a MYTHIC FISHING ROD a"
            String l = lore.get(i).toUpperCase(Locale.ROOT).replaceAll("^A\\s+|\\s+A$", "").trim();
            for (String t : types) if (l.endsWith(" " + t) || l.equals(t)) return true;
        }
        return false;
    }

    public static String titleCase(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.toLowerCase(Locale.ROOT).replace('_', ' ').split(" ")) {
            if (w.isEmpty()) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    public static String coins(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.ROOT, "%.1fK", v / 1e3);
        return String.valueOf(Math.round(v));
    }

    public static String count(long n) { return String.format(Locale.ROOT, "%,d", n); }

    /** 1h 5m / 4m 10s / 2d 3h 1m */
    public static String duration(long ms) {
        long s = ms / 1000, d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (d > 0) return d + "d " + h + "h " + m + "m";
        if (h > 0) return h + "h " + m + "m";
        return m + "m " + sec + "s";
    }

    /** Per-hour rate, or 0 until a minute of active time has passed (early rates are noise). */
    public static double perHour(double amount, long activeMs) {
        return activeMs >= 60_000 ? amount / (activeMs / 3_600_000.0) : 0;
    }

    /** "1.2K/h", "35/h", "4.5/h" (money=true uses the coin format). */
    public static String rate(double amount, long activeMs, boolean money) {
        if (activeMs < 60_000) return "";
        double r = perHour(amount, activeMs);
        return (money ? coins(r) : String.format(Locale.ROOT, r >= 100 ? "%,.0f" : "%.1f", r)) + "/h";
    }

    /** ARGB colour for a SkyBlock rarity name. */
    public static int rarityColor(String tier) {
        if (tier == null) return 0xFFFFFFFF;
        return switch (tier.toUpperCase(Locale.ROOT)) {
            case "UNCOMMON" -> 0xFF55FF55;
            case "RARE" -> 0xFF5555FF;
            case "EPIC" -> 0xFFAA00AA;
            case "LEGENDARY" -> 0xFFFFAA00;
            case "MYTHIC" -> 0xFFFF55FF;
            case "DIVINE" -> 0xFF55FFFF;
            case "SPECIAL", "VERY_SPECIAL" -> 0xFFFF5555;
            default -> 0xFFFFFFFF;
        };
    }

    public static final List<String> RARITIES = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE", "SPECIAL", "VERY_SPECIAL");

    /** 0 = COMMON ... higher = rarer; -1 if unknown. */
    public static int rarityRank(String tier) { return tier == null ? -1 : RARITIES.indexOf(tier.toUpperCase(Locale.ROOT)); }
}
