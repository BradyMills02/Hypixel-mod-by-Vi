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
    private static final Pattern ROUND = Pattern.compile("^ROUND (\\d{1,2})( \\(FINAL\\))?: You chose .+");

    /** One finished game. marshall = he was standing next to you while you played. */
    public record Game(long time, int rounds, boolean marshall) {}

    /** A round line from chat. */
    public record Round(int number, boolean last) {}

    private final List<Game> games = new ArrayList<>();

    /** The round this chat line reports (colour codes already removed), or null for any other line. */
    public static Round read(String line) {
        Matcher m = ROUND.matcher(line);
        return m.matches() ? new Round(Integer.parseInt(m.group(1)), m.group(2) != null) : null;
    }

    public void add(Game g) { games.add(g); }
    public void clear() { games.clear(); }
    public List<Game> all() { return games; }

    /** The games that count: only Marshall's, or every one. */
    public List<Game> counted(boolean onlyMarshall) {
        return games.stream().filter(g -> !onlyMarshall || g.marshall()).toList();
    }

    /** Average rounds, or 0 with no games. */
    public static double average(List<Game> list) {
        return list.stream().mapToInt(Game::rounds).average().orElse(0);
    }
}
