package vi.modid.fishing;

import vi.modid.skyblock.Text;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises the fishing chat lines we track, on plain text (colours removed). No Minecraft code, so it can be
 * tested on its own.
 *   "GOOD CATCH! You caught 5,000 Coins!"          -> COINS
 *   "GREAT CATCH! You found a Fairy Helmet."      -> TREASURE (item)
 *   "TROPHY FISH! You caught a Sulphur Skitter BRONZE."  -> TROPHY
 *   "♔ TROPHY FROG! You caught Reality Hopper BRONZE x2!" -> TROPHY, 2 (format confirmed from Feesh)
 *   "It's a Double Hook!"                          -> DOUBLE_HOOK
 *   any sea creature's catch line                  -> SEA_CREATURE
 */
public final class FishingChat {
    public enum Kind { SEA_CREATURE, DOUBLE_HOOK, TREASURE, COINS, TROPHY }

    /** tier: GOOD/GREAT/OUTSTANDING for treasure, BRONZE..DIAMOND for trophies. frog: trophy frog (not fish). */
    public record Event(Kind kind, String name, long amount, String tier, boolean frog, SeaCreatureData.SeaCreature creature) {}

    private static final Pattern DOUBLE_HOOK = Pattern.compile("^It's a Double Hook!.*");
    private static final Pattern COINS = Pattern.compile("^\\W*(GOOD|GREAT|OUTSTANDING) CATCH! You (?:caught|found) ([\\d,.]+) Coins!?.*");
    private static final Pattern TREASURE = Pattern.compile("^\\W*(GOOD|GREAT|OUTSTANDING) CATCH! You (?:found|caught) (.+?)[.!]?$");
    // Real lines start with an icon and can end in " x2": "♔ TROPHY FROG! You caught Reality Hopper BRONZE x2!"
    private static final Pattern TROPHY = Pattern.compile("^\\W*TROPHY (FISH|FROG)! You caught (?:an? )?(.+?) (BRONZE|SILVER|GOLD|DIAMOND)(?: x(\\d+))?[.!]?$");
    private static final Pattern COUNT = Pattern.compile("^(?:an? )?(?:(\\d[\\d,]*)x? )?(.+)$");
    private static final Pattern TRAILING_COUNT = Pattern.compile("^(.+?) x(\\d[\\d,]*)$"); // "Water Snake Shard x3"

    private FishingChat() {}

    public static Event parse(String raw) {
        String s = Text.strip(raw);
        if (s.isEmpty()) return null;
        if (DOUBLE_HOOK.matcher(s).matches()) return new Event(Kind.DOUBLE_HOOK, null, 1, null, false, null);

        Matcher m = COINS.matcher(s);
        if (m.matches()) return new Event(Kind.COINS, "Coins", Text.amount(m.group(2)), m.group(1), false, null);

        m = TROPHY.matcher(s);
        if (m.matches()) return new Event(Kind.TROPHY, m.group(2).trim(), m.group(4) != null ? Math.max(1, Text.amount(m.group(4))) : 1,
                m.group(3), m.group(1).equals("FROG"), null);

        m = TREASURE.matcher(s);
        if (m.matches()) {
            Matcher c = COUNT.matcher(m.group(2).trim());
            long n = 1;
            String item = m.group(2).trim();
            if (c.matches()) {
                if (c.group(1) != null) n = Math.max(1, Text.amount(c.group(1)));
                item = c.group(2).trim();
            }
            if (item.toLowerCase(Locale.ROOT).startsWith("a ")) item = item.substring(2);
            Matcher t = TRAILING_COUNT.matcher(item);
            if (t.matches()) {
                n = Math.max(1, Text.amount(t.group(2)));
                item = t.group(1);
            }
            return new Event(Kind.TREASURE, item, n, m.group(1), false, null);
        }

        SeaCreatureData.SeaCreature sc = SeaCreatureData.match(s);
        if (sc != null) return new Event(Kind.SEA_CREATURE, sc.name(), 1, sc.rarity(), false, sc);
        return null;
    }
}
