package vi.modid.hunting;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The chat lines that mean you got new shards. Only these count: a line that just names a shard (moving it into the
 * Hunting Box, fusing, buying, another player talking) does not. The wording matches SkyHanni's shard patterns.
 */
public final class ShardChat {
    /** {@code name} is what the line calls the shard; it still has to be a real shard name. */
    public record Gain(String name, int amount) {}

    /** Icons and spaces in front of a line, such as the fishing symbol before "GOOD CATCH!". */
    private static final Pattern LEADING_ICONS = Pattern.compile("^[^A-Za-z\\[]+");

    private static final String N = "(?<amount>\\d[\\d,]*)";
    private static final String NAME = "(?<name>.+?)";

    private static final List<Pattern> GAINS = List.of(
            Pattern.compile("^(?:[A-Z][A-Z ]*CATCH! )?You caught (?:(?:a|an) )*(?:x" + N + " )?" + NAME
                    + " Shards?(?: x(?<after>\\d[\\d,]*))?!$"),
            Pattern.compile("^LOOT SHARE!? You received (?:(?:a|an) |" + N + "x? )?" + NAME
                    + " Shards? (?:for assisting|from) .*!$"),
            Pattern.compile("^CHARM! You charmed .+ and received " + N + " " + NAME + " Shards?!$"),
            Pattern.compile("^CAPTURE! You .+ (?:gained|gave you) (?:(?:a|an) |" + N + "x )" + NAME + " Shard!$"),
            Pattern.compile("^FLOOR DROP! You found (?:(?:a|an) )?" + NAME + " Shard on the ground!$"),
            Pattern.compile("^SHARD! Your contribution earned you (?:the|a|an) " + NAME + " Shard!$"),
            // this one has no word "Shard" in it
            Pattern.compile("^You have been given (?:a|an) " + NAME + "(?: Shard)?!$"));

    private ShardChat() {}

    /** The shards a line (colour codes already removed) gave you, or null if it is not a known catch line. */
    public static Gain parse(String line) {
        String s = LEADING_ICONS.matcher(line).replaceFirst("");
        for (Pattern p : GAINS) {
            Matcher m = p.matcher(s);
            if (!m.matches()) continue;
            String amount = group(m, "amount");
            if (amount == null) amount = group(m, "after");
            return new Gain(m.group("name"), amount == null ? 1 : Math.max(1, ShardMenuReader.num(amount)));
        }
        return null;
    }

    private static String group(Matcher m, String name) {
        return m.pattern().namedGroups().containsKey(name) ? m.group(name) : null;
    }
}
