package vi.modid.rift;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rounds of your Split or Steal games. Wording confirmed in the owner's logs (26 games, December 2026):
 * "ROUND 6: You chose STEAL and gained 5,000 Motes!", and the last one is "ROUND 7 (FINAL): You chose ...".
 * A game lasts 5 to 9 rounds. Only a game that reached its FINAL line is kept.
 */
public final class SplitOrStealRounds {
    private static final Pattern ROUND = Pattern.compile("^ROUND (\\d{1,2})( \\(FINAL\\))?: You chose (STEAL|SPLIT)\\b(?:.*? ([\\d,]+) Motes?)?.*");

    /**
     * One finished game. alwaysSplit = the opponent split in every round. Games saved before 0.33.0 don't have it (null)
     * and count: the owner only plays the NPC that always splits.
     */
    public record Game(long time, int rounds, Boolean alwaysSplit) {
        boolean counts() { return alwaysSplit == null || alwaysSplit; }
    }

    /** A round line from chat. */
    public record Round(int number, boolean last, boolean opponentSplit) {}

    private final List<Game> games = new ArrayList<>();

    /** The round this chat line reports (colour codes already removed), or null for any other line. */
    public static Round read(String line) {
        Matcher m = ROUND.matcher(line);
        if (!m.matches()) return null;
        int motes = m.group(4) == null ? 0 : Integer.parseInt(m.group(4).replace(",", ""));
        return new Round(Integer.parseInt(m.group(1)), m.group(2) != null, opponentSplit(m.group(3).equals("STEAL"), motes));
    }

    /**
     * What the opponent did follows from what you got. You steal: 5,000 if they split, 1,000 if they steal too.
     * You split: 3,000 if they split, nothing if they steal.
     */
    private static boolean opponentSplit(boolean youStole, int motes) { return motes > (youStole ? 1_000 : 0); }

    public void add(Game g) { games.add(g); }
    public void clear() { games.clear(); }
    public List<Game> all() { return games; }

    /** The games that count: only against an opponent that always split, or every one. */
    public List<Game> counted(boolean onlySplitter) {
        return games.stream().filter(g -> !onlySplitter || g.counts()).toList();
    }

    /** Average rounds, or 0 with no games. */
    public static double average(List<Game> list) {
        return list.stream().mapToInt(Game::rounds).average().orElse(0);
    }
}
