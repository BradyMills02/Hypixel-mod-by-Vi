package vi.modid.slayer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides which drop lines came from a slayer boss. Other things also say "RARE DROP!" (mobs, fishing, mining,
 * dungeons), so a line only counts right around a boss kill. Plain Java, so it can be tried without the game.
 */
final class SlayerDrops {
    static final Pattern DROP = Pattern.compile(
            "^(?:RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS|RNGESUS INCARNATE|EXTRAORDINARILY RARE)?\\s*DROP!\\s+"
            // "(24x Foul Flesh) (+233% ✯ Magic Find)" or "24x Foul Flesh (+208 ✯ Magic Find)"
            + "(?:\\((?:(\\d+)x\\s+)?(.+?)\\)|(?:(\\d+)x\\s+)?(.+?))\\s*(?:\\([^()]*Magic Find\\))?$");
    private static final Pattern DIED = Pattern.compile("^(?:NICE! )?SLAYER BOSS SLAIN!?$|^SLAYER QUEST COMPLETE!?$");
    /** Fishing, mining and digging wording: an item name never has these words. */
    private static final Pattern OTHER_SOURCE = Pattern.compile("(?i)\\b(?:you|your|caught|found|dug)\\b");
    /** The drop lines can arrive just before or just after the kill line. */
    static final long BEFORE_KILL_MS = 2_000, AFTER_KILL_MS = 10_000;

    private static final Pattern SLAIN = Pattern.compile("^(?:NICE! )?SLAYER BOSS SLAIN!?$");
    private static final Pattern COMPLETE = Pattern.compile("^SLAYER QUEST COMPLETE!?$");
    private static final Pattern QUEST_OVER = Pattern.compile("^SLAYER QUEST (?:STARTED|FAILED)!?$");
    /** Both kill lines can arrive for one boss. */
    private static final long SAME_KILL_MS = 5_000;

    record Drop(String name, long count) {}
    private record Held(Drop drop, long at) {}

    private final List<Held> held = new ArrayList<>();
    private long diedAt = Long.MIN_VALUE / 2;
    private long killedAt = Long.MIN_VALUE / 2;
    /** A "SLAIN" boss was counted and its "COMPLETE" line (when claimed at Maddox) has not come yet. */
    private boolean claimDue;

    /** True when this chat line means one more boss was killed. */
    boolean newKill(String line, long now) {
        if (QUEST_OVER.matcher(line).matches()) claimDue = false;
        boolean slain = SLAIN.matcher(line).matches();
        if (!slain && !COMPLETE.matcher(line).matches()) return false;
        boolean claim = !slain && claimDue;
        claimDue = slain;
        if (claim || now - killedAt <= SAME_KILL_MS) return false;
        killedAt = now;
        return true;
    }

    /** The drops to count now that this chat line has arrived. */
    List<Drop> accept(String line, boolean questOnSidebar, long now) {
        held.removeIf(h -> now - h.at() > BEFORE_KILL_MS);
        if (DIED.matcher(line).matches()) {
            diedAt = now;
            List<Drop> out = held.stream().map(Held::drop).toList();
            held.clear();
            return out;
        }
        Drop d = parse(line);
        if (d == null) return List.of();
        if (now - diedAt <= AFTER_KILL_MS) return List.of(d);
        if (questOnSidebar) held.add(new Held(d, now)); // counts only if the boss dies in a moment
        return List.of();
    }

    void clear() {
        held.clear();
        diedAt = Long.MIN_VALUE / 2;
    }

    static Drop parse(String line) {
        Matcher m = DROP.matcher(line);
        if (!m.matches()) return null;
        boolean inParens = m.group(2) != null;
        String name = m.group(inParens ? 2 : 4).trim(), count = m.group(inParens ? 1 : 3);
        if (name.isEmpty() || OTHER_SOURCE.matcher(name).find()) return null;
        if (count != null && count.length() > 9) return null; // not a real amount
        return new Drop(name, count != null ? Long.parseLong(count) : 1);
    }
}
