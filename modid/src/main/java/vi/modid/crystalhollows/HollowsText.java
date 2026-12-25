package vi.modid.crystalhollows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The names of the places in the Crystal Hollows and the chat, action bar and name tag wording the Hollows tools look
 * for. No game classes, so it can be checked on its own.
 */
final class HollowsText {
    static final String TEMPLE = "Jungle Temple", DIVAN = "Mines of Divan", CITY = "Lost Precursor City",
            KHAZAD = "Khazad-dûm", KING = RoutePlanner.KING, QUEEN = RoutePlanner.QUEEN, ODAWA = "Odawa", XALX = "Xalx",
            FAIRY = "Fairy Grotto", LAIR = "Dragon's Lair", CORLEONE = "Corleone", KEY_GUARDIAN = "Key Guardian",
            TARGET = "Compass Target";

    /** short name for the map, colour. */
    record Place(String label, int color) {}

    static final Map<String, Place> PLACES = new LinkedHashMap<>();
    static {
        PLACES.put(TEMPLE, new Place("Temple", 0xFFD9A3FF));
        PLACES.put(DIVAN, new Place("Divan", 0xFF7CFFA0));
        PLACES.put(CITY, new Place("City", 0xFF8FDCFF));
        PLACES.put(KHAZAD, new Place("Khazad", 0xFFFFE066));
        PLACES.put(KING, new Place("King", 0xFFFFC04D));
        PLACES.put(QUEEN, new Place("Queen", 0xFFFF9A3D));
        PLACES.put(ODAWA, new Place("Odawa", 0xFFFF77FF));
        PLACES.put(XALX, new Place("Xalx", 0xFF66FF66));
        PLACES.put(FAIRY, new Place("Fairy", 0xFFFF99DD));
        PLACES.put(LAIR, new Place("Dragon", 0xFFFFD84F));
        PLACES.put(CORLEONE, new Place("Corleone", 0xFFDDDDDD));
        PLACES.put(KEY_GUARDIAN, new Place("Guardian", 0xFFFF7777));
        PLACES.put(TARGET, new Place("Target", 0xFFFFFFFF));
    }

    private static final Map<String, String> NPC_LINES = Map.of(
            "Kalhuiki Door Guardian", TEMPLE,
            "King Yolkar", KING,
            "Golden Dragon", LAIR,
            "Odawa", ODAWA,
            "Xalx", XALX);
    private static final Pattern NPC = Pattern.compile("^\\[NPC\\] ([^:]+):");
    /** Places the sidebar names while you stand in them, that are not already stops of the route. */
    private static final List<String> SIDEBAR = List.of(FAIRY, LAIR);

    private static final Map<Pattern, String> WORDS = new LinkedHashMap<>();
    static {
        word("queen", QUEEN);
        word("king|yolkar", KING);
        word("temple", TEMPLE);
        word("divan|divans", DIVAN);
        word("city|precursor", CITY);
        word("khazad\\S*|bal", KHAZAD);
        word("odawa", ODAWA);
        word("xalx", XALX);
        word("fairy|grotto", FAIRY);
        word("dragon|lair", LAIR);
        word("corleone", CORLEONE);
        word("key guardian", KEY_GUARDIAN);
    }
    /** Three numbers like "520 107 512", "x520, y107, z512" or "520, 107, 512", not part of a longer number. */
    private static final Pattern COORDS = Pattern.compile(
            "(?<![\\d.,-])(?:x:? ?)?(\\d{3})[, ] ?(?:y:? ?)?(\\d{2,3})[, ] ?(?:z:? ?)?(\\d{3})(?![\\d])", Pattern.CASE_INSENSITIVE);

    private static final Pattern TREASURE = Pattern.compile("TREASURE: ([\\d,]+(?:\\.\\d+)?)m");
    private static final Pattern WORM = Pattern.compile("\\[Lv\\d+\\]\\W*(Worm|Scatha)\\b");
    private static final Pattern GOBLIN = Pattern.compile("\\b(Golden|Diamond) Goblin\\b");
    private static final Pattern GOBLIN_SPAWN = Pattern.compile("^A (Golden|Diamond) Goblin has spawned!$");

    private HollowsText() {}

    private static void word(String regex, String place) {
        WORDS.put(Pattern.compile("\\b(?:" + regex + ")\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS), place);
    }

    /** The place whose NPC says this chat line to you, so you are standing next to it, or null. */
    static String npcPlace(String line) {
        Matcher m = NPC.matcher(line);
        return m.find() ? NPC_LINES.get(m.group(1).trim()) : null;
    }

    static String sidebarPlace(String line) {
        for (String s : SIDEBAR) if (line.contains(s)) return s;
        return null;
    }

    record Shared(String place, int x, int y, int z) {}

    /**
     * A place another player shares in chat, e.g. "[MVP+] Name: jungle temple 270 120 300". Only when it names exactly
     * one place and the numbers are inside the Hollows; anything less clear is left alone.
     */
    static Shared shared(String line) {
        int colon = line.indexOf(": ");
        if (colon < 0 || line.startsWith("[NPC]")) return null;
        String said = line.substring(colon + 1);
        Matcher m = COORDS.matcher(said);
        if (!m.find()) return null;
        int x = Integer.parseInt(m.group(1)), y = Integer.parseInt(m.group(2)), z = Integer.parseInt(m.group(3));
        if (!HollowsZone.inside(x, y, z)) return null;
        String found = null;
        for (var e : WORDS.entrySet()) {
            if (!e.getKey().matcher(said).find()) continue;
            if (found != null) return null;
            found = e.getValue();
        }
        return found == null ? null : new Shared(found, x, y, z);
    }

    /** The metal detector's distance on the action bar, or -1. */
    static double treasure(String actionBar) {
        Matcher m = TREASURE.matcher(actionBar);
        return m.find() ? Double.parseDouble(m.group(1).replace(",", "")) : -1;
    }

    static boolean treasureFound(String line) { return line.startsWith("You found") && line.contains("with your Metal Detector"); }

    /** "Worm" or "Scatha" in a mob's name tag, or null. */
    static String worm(String tag) {
        Matcher m = WORM.matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    static boolean wormSpawns(String line) { return line.startsWith("You hear the sound of something approaching"); }

    /** "Golden" or "Diamond" in a goblin's name tag, or null. */
    static String goblin(String tag) {
        Matcher m = GOBLIN.matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    static String goblinSpawns(String line) {
        Matcher m = GOBLIN_SPAWN.matcher(line);
        return m.matches() ? m.group(1) : null;
    }

    /** Baby Bal pets from a nucleus run are told to the whole lobby. True if this one is yours. */
    static boolean balDropped(String line, String me) {
        String l = line.toLowerCase(Locale.ROOT);
        return l.contains("has obtained") && l.contains("[lvl 1] bal!")
                && Pattern.compile("(?<!\\w)" + Pattern.quote(me) + "(?!\\w)").matcher(line).find();
    }

    /**
     * What the Wishing Compass points at when it is used in this area, or TARGET if that can't be told. held is
     * whether you have the area's crystal: then the compass looks for something else.
     */
    static String compassTarget(HollowsZone zone, boolean held, boolean jungleKey, boolean kingsScent) {
        if (held) return TARGET;
        return switch (zone) {
            case JUNGLE -> jungleKey ? TEMPLE : ODAWA;
            case MITHRIL -> DIVAN;
            case GOBLIN -> kingsScent ? QUEEN : KING;
            case PRECURSOR -> CITY;
            case MAGMA -> KHAZAD;
            default -> TARGET;
        };
    }
}
