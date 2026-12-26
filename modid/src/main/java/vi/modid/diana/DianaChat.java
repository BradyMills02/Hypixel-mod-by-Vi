package vi.modid.diana;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises the Diana chat lines we care about. Works on the plain message text
 * (colour codes stripped). No Minecraft classes here, so it can be tested on its own.
 */
public final class DianaChat {
    public enum Kind { BURROW, COINS, MOB, DROP }

    /** dugOut: a drop that came straight out of a treasure burrow ("RARE DROP! You dug out a Griffin Feather!"). */
    public record Event(Kind kind, String item, long amount, boolean dugOut) {
        public Event(Kind kind, String item, long amount) { this(kind, item, amount, false); }
    }

    private static final Pattern COLOR = Pattern.compile("§.");
    private static final Pattern BURROW = Pattern.compile(
            "^(?:You dug out a Griffin Burrow!|You finished the Griffin burrow chain!).*");
    private static final Pattern COINS = Pattern.compile("^Wow! You dug out ([\\d,.]+) coins!.*");
    // "RARE DROP! Chimera I (+312% ✯ Magic Find)", "VERY RARE DROP! ...", "RARE DROP! You dug out a Griffin Feather!"
    private static final Pattern DROP = Pattern.compile("^(?:[A-Z]+ )*DROP! (.+)$");
    private static final Pattern MAGIC_FIND = Pattern.compile("\\s*\\([^)]*Magic Find\\)\\s*$");
    private static final Pattern DUG_OUT = Pattern.compile("^You dug out (?:an? )?(.+?)!?$");
    // "Uh oh! You dug out a Minos Hunter!", "Woah! You dug out a Minos Inquisitor!" (prefix varies)
    private static final Pattern MOB_LINE = Pattern.compile("^(?!.*DROP!)[A-Za-z ,'!?]{0,24}You dug out (?:a |an |the )?(.+?)!?$");
    /** Diana mobs, longest first so "Minos Champion" wins over shorter matches. Siamese Lynxes come as a pair. */
    public static final java.util.List<String> MOBS = java.util.List.of(
            "Minos Inquisitor", "Minos Champion", "Gaia Construct", "Stranded Nymph", "Siamese Lynx",
            "Minos Hunter", "Cretan Bull", "King Minos", "Manticore", "Minotaur", "Sphinx", "Harpy");
    // "Enchanted Book (Chimera I)" -> "Chimera I"
    private static final Pattern BOOK = Pattern.compile("^Enchanted Book(?:\\s*\\((.+)\\))?$", Pattern.CASE_INSENSITIVE);
    // What the High Class Archfiend Helmet did to the drop just before. Wording from SBO, not seen in game yet.
    private static final Pattern HELMET = Pattern.compile(
            "^(?:JACKPOT|WOMP WOMP)! You(?:r High Class Archfiend Helmet)? just (DOUBLED|DELETED) an? (.+?)(?: x[\\d,]+)?!$");

    /** The helmet doubled the drop, or else deleted it. */
    public record Helmet(boolean doubled, String item) {}
    private static final Pattern COUNT = Pattern.compile("^(\\d[\\d,]*)x (.+)$");
    // "LOOT SHARE You received ... for assisting Steve!" comes just before the drops from someone else's mob
    private static final Pattern LOOT_SHARE = Pattern.compile("^LOOT SHARE You received .+ for assisting .+");

    // "CAUGHT! You cocooned a Empyrean Harpy!" ("a" even before a vowel). Other mobs' cocoons use the same line.
    private static final Pattern COCOON = Pattern.compile("^CAUGHT! You cocooned an? (.+?)!.*$");

    // Mob nametags have a level or a health bar; anything else with a mob's name in it is not a mob.
    private static final Pattern MOB_TAG = Pattern.compile("\\[Lv\\s?\\d+]|[❤\\uE010]");
    private static final Pattern DEAD_TAG = Pattern.compile("(?:^|\\s)0(?:/[\\d.,]+[kKmMbB]?)?[❤\\uE010]");

    private DianaChat() {}

    /** The Diana mob in a "You cocooned a ..." line without its tier word, or null for any other line or mob. */
    public static String cocoonedMob(String raw) {
        Matcher m = COCOON.matcher(clean(raw));
        return m.matches() ? mobIn(m.group(1)) : null;
    }

    /** The Archfiend Helmet line, or null for anything else. */
    public static Helmet helmet(String raw) {
        Matcher m = HELMET.matcher(clean(raw));
        return m.matches() ? new Helmet(m.group(1).equals("DOUBLED"), unwrapBook(m.group(2))) : null;
    }

    /** " ☠ You were killed by Minos Hunter." */
    public static boolean isKilled(String raw) { return clean(raw).startsWith("☠ You were killed by "); }

    public static boolean isLootShare(String raw) { return LOOT_SHARE.matcher(clean(raw)).matches(); }

    /** The Diana mob named somewhere in this text (chat or a nametag), or null. */
    public static String mobIn(String text) {
        String low = text.toLowerCase(java.util.Locale.ROOT);
        for (String mob : MOBS) if (low.contains(mob.toLowerCase(java.util.Locale.ROOT))) return mob;
        return null;
    }

    public static String clean(String raw) { return COLOR.matcher(raw).replaceAll("").trim(); }

    /** The Diana mob a floating nametag belongs to, or null if it isn't a Diana mob's nametag. */
    public static String mobInTag(String tag) {
        if (!MOB_TAG.matcher(tag).find()) return null;
        String mob = mobIn(tag);
        // the two Siamese Lynxes have their own names above their heads
        return mob == null && (tag.contains("Bagheera") || tag.contains("Azrael")) ? "Siamese Lynx" : mob;
    }

    /** True once a nametag's health has reached 0. */
    public static boolean isDeadTag(String tag) { return DEAD_TAG.matcher(tag).find(); }

    /** Returns null for anything that isn't a Diana line we track. */
    public static Event parse(String raw) {
        String s = clean(raw);
        if (BURROW.matcher(s).matches()) return new Event(Kind.BURROW, null, 1);

        Matcher m = COINS.matcher(s);
        if (m.matches()) {
            long coins = parseAmount(m.group(1));
            return coins > 0 ? new Event(Kind.COINS, null, coins) : null;
        }

        m = MOB_LINE.matcher(s);
        if (m.matches()) {
            String mob = mobIn(m.group(1));
            if (mob != null) return new Event(Kind.MOB, mob, 1);
        }

        m = DROP.matcher(s);
        if (m.matches()) {
            String body = MAGIC_FIND.matcher(m.group(1)).replaceAll("").trim();
            Matcher d = DUG_OUT.matcher(body);
            boolean dugOut = d.matches();
            if (dugOut) body = d.group(1).trim();
            long count = 1;
            Matcher c = COUNT.matcher(body);
            if (c.matches()) { count = parseAmount(c.group(1)); body = c.group(2).trim(); }
            if (body.endsWith("!")) body = body.substring(0, body.length() - 1).trim();
            body = unwrapBook(body);
            if (body.isEmpty()) return null;
            return new Event(Kind.DROP, body, Math.max(1, count), dugOut);
        }
        return null;
    }

    /** "Enchanted Book (Chimera I)" -> "Chimera I". A plain "Enchanted Book" stays, as it could be any book. */
    public static String unwrapBook(String name) {
        Matcher b = BOOK.matcher(name.trim());
        if (!b.matches()) return name;
        return b.group(1) != null ? b.group(1).trim() : name;
    }

    /** Lowercase, letters/digits/spaces only, trailing "(Some Sack)" removed. Used to match names. */
    public static String norm(String s) {
        String t = s.replaceAll("\\s*\\([^)]*\\)\\s*$", "");
        StringBuilder b = new StringBuilder();
        for (char ch : t.toCharArray()) if (Character.isLetterOrDigit(ch) || ch == ' ') b.append(Character.toLowerCase(ch));
        return b.toString().trim().replaceAll("\\s+", " ");
    }

    private static long parseAmount(String s) {
        try { return (long) Double.parseDouble(s.replace(",", "")); }
        catch (NumberFormatException e) { return 0; }
    }
}
