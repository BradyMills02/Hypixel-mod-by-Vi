package vi.modid.greenhouse;

import java.util.Locale;
import java.util.Map;

/** Which plant a block or the name of a plant's head stands for. */
public final class PlantNames {
    /** Names on Hypixel's plant heads that differ from the plant's own name. */
    private static final Map<String, String> ALIASES = Map.of(
            "coco", "cocoa_beans", "cocoa", "cocoa_beans", "wildrose", "wild_rose",
            "lonelilly", "lonelily", "plantboy", "plantboy_advance", "snoozlingflower", "snoozling",
            "jerryseed", "jerryflower", "allinaloe", "all_in_aloe");

    private static final Map<String, String> BLOCKS = Map.ofEntries(
            Map.entry("wheat", "wheat"), Map.entry("potatoes", "potato"), Map.entry("carrots", "carrot"),
            Map.entry("pumpkin", "pumpkin"), Map.entry("carved_pumpkin", "pumpkin"), Map.entry("pumpkin_stem", "pumpkin"), Map.entry("attached_pumpkin_stem", "pumpkin"),
            Map.entry("melon", "melon"), Map.entry("melon_stem", "melon"), Map.entry("attached_melon_stem", "melon"),
            Map.entry("cocoa", "cocoa_beans"), Map.entry("sugar_cane", "sugar_cane"), Map.entry("cactus", "cactus"),
            Map.entry("nether_wart", "nether_wart"), Map.entry("red_mushroom", "red_mushroom"),
            Map.entry("brown_mushroom", "brown_mushroom"), Map.entry("sunflower", "sunflower"),
            Map.entry("rose_bush", "wild_rose"), Map.entry("dead_bush", "dead_plant"),
            Map.entry("fire", "fire"), Map.entry("soul_fire", "fire"));

    private PlantNames() {}

    /** Plant id for a Minecraft block name such as "potatoes", or null. */
    public static String fromBlock(String block) { return BLOCKS.get(block); }

    /** Plant id for the name of a head or a menu item, or null. */
    public static String fromName(String name) {
        String n = letters(name);
        if (n.isEmpty()) return null;
        String alias = ALIASES.get(n);
        if (alias != null) return alias;
        for (Plant p : Plants.all()) {
            if (letters(p.name()).equals(n) || letters(p.id()).equals(n)) return p.id();
        }
        // heads can carry a stage or a number behind the name; plain crop names are too common for that
        for (Plant p : Plants.mutations()) if (n.startsWith(letters(p.id()))) return p.id();
        return null;
    }

    private static String letters(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""); }

    /** True if this plant can stand on that Minecraft block. */
    public static boolean groundOk(Plant p, String block) {
        if (p.id().equals("dead_plant")) return true;
        if (matches(p.ground(), block)) return true;
        return switch (p.id()) {
            case "shadevine" -> matches("sand", block);
            case "fire" -> matches("soul_sand", block);
            default -> false;
        };
    }

    private static boolean matches(String ground, String block) {
        return switch (ground) {
            case "farmland" -> block.equals("farmland") || block.endsWith("dirt") || block.equals("grass_block");
            case "sand" -> block.equals("sand") || block.equals("red_sand");
            case "soul_sand" -> block.equals("soul_sand") || block.equals("soul_soil");
            default -> block.equals(ground);
        };
    }
}
