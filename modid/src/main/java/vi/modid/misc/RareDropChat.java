package vi.modid.misc;

import vi.modid.skyblock.Text;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the item in a drop line (plain text):
 *   "RARE DROP! Griffin Feather (+312% ✯ Magic Find)"           -> level 1
 *   "VERY RARE DROP! (Overflux Capacitor) (+123% ✯ Magic Find)" -> level 2
 *   "CRAZY RARE DROP! Enchanted Book (Chimera I)"              -> level 3, book "Chimera I"
 *   "INSANE DROP! ..." / "PRAY TO RNGESUS DROP! ..."           -> level 4
 *   "PET DROP! Ender Dragon"                                    -> pet
 *   "RARE DROP! You dug out a Griffin Feather!"                 -> level 1
 */
public final class RareDropChat {
    /** level: 1 RARE, 2 VERY RARE, 3 CRAZY RARE, 4 anything rarer. pet: a pet drop. book: an Enchanted Book. */
    public record Drop(String item, long amount, int level, boolean pet, boolean book) {}

    private static final Pattern DROP = Pattern.compile("^((?:[A-Z]+ ){0,3}?)DROP! (.+)$");
    private static final Pattern TRAILING = Pattern.compile("\\s*\\((?:[^()]*Magic Find[^()]*|[+]?\\d[^()]*)\\)\\s*$");
    private static final Pattern DUG_OUT = Pattern.compile("^You (?:dug out|found|caught) (?:an? )?(.+?)!?$");
    private static final Pattern COUNT = Pattern.compile("^(\\d[\\d,]*)x (.+)$");
    private static final Pattern COUNT_AFTER = Pattern.compile("^(.+?) x(\\d[\\d,]*)$");
    private static final Pattern BOOK = Pattern.compile("^Enchanted Book\\s*\\((.+)\\)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAYER_CHAT = Pattern.compile("^(?:\\[[^\\]]+\\] )*[A-Za-z0-9_]{2,16}: |^(?:Guild|Party|Co-op|Officer) > |^From |^To ");

    private RareDropChat() {}

    public static Drop parse(String raw) {
        String s = Text.strip(raw);
        if (s.isEmpty() || PLAYER_CHAT.matcher(s).find()) return null;
        Matcher m = DROP.matcher(s);
        if (!m.matches()) return null;
        String prefix = m.group(1).trim().toUpperCase(Locale.ROOT);
        String body = m.group(2).trim();
        // strip "(+312% ✯ Magic Find)" and similar, possibly twice
        for (int i = 0; i < 2; i++) body = TRAILING.matcher(body).replaceAll("").trim();
        Matcher d = DUG_OUT.matcher(body);
        if (d.matches()) body = d.group(1).trim();
        if (body.startsWith("(") && body.endsWith(")")) body = body.substring(1, body.length() - 1).trim();
        if (body.endsWith("!")) body = body.substring(0, body.length() - 1).trim();
        long amount = 1;
        Matcher c = COUNT.matcher(body);
        if (c.matches()) { amount = Math.max(1, Text.amount(c.group(1))); body = c.group(2).trim(); }
        else if ((c = COUNT_AFTER.matcher(body)).matches()) { amount = Math.max(1, Text.amount(c.group(2))); body = c.group(1).trim(); }
        boolean book = false;
        Matcher b = BOOK.matcher(body);
        if (b.matches()) { body = b.group(1).trim(); book = true; }
        else if (body.equalsIgnoreCase("Enchanted Book")) book = true;
        if (body.isEmpty()) return null;
        boolean pet = prefix.equals("PET");
        int level = switch (prefix) {
            case "", "RARE", "PET", "BOSS" -> 1;
            case "VERY RARE" -> 2;
            case "CRAZY RARE" -> 3;
            default -> 4;
        };
        return new Drop(body, amount, level, pet, book);
    }
}
