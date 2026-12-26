package vi.modid.mining;

import vi.modid.misc.BuffTimers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What is in each forge slot and when it is done. No game classes, so it can be checked on its own.
 * Both sources show the time still left (Quick Forge already taken off), so nothing has to be worked out from recipes:
 *   The Forge menu, lore of slots 10 to 16:  Time Remaining: 1d 4h 5m   /   Time Remaining: Completed!
 *   Tab list "Forges:" widget:               1) Refined Diamond: 2h 30m   /   1) Name: Ready!   /   2) EMPTY   /   3) LOCKED
 * Wording taken from NotEnoughUpdates, Skyblocker and SkyblockAPI; not yet seen in our own logs.
 */
public final class ForgeTimers {
    public static final int SLOTS = 7;
    /** Menu slot of forge slot 1. The others follow it. */
    public static final int FIRST_MENU_SLOT = 10;
    private static final Pattern UNUSED = Pattern.compile("^Slot #\\d+$");
    private static final Pattern LEFT = Pattern.compile("^Time Remaining: (.+)$");
    private static final Pattern TAB = Pattern.compile("^([1-7])\\) (?:(EMPTY|LOCKED)|(.+): (.+))$");

    /** One slot in use. Saved as it is. */
    public static final class Item {
        public String name;
        /** When it is done (epoch ms). */
        public long end;
        /** The ready alert has been given (or the player saw it finished in the menu). */
        public boolean alerted;
    }

    /** What one profile has. */
    public static final class Profile {
        /** Slot 1 to 7. Empty and locked slots are not in here. */
        public Map<Integer, Item> slots = new TreeMap<>();
        /** The forge has been read at least once, so no slots means nothing is forging. */
        public boolean seen;
    }

    private ForgeTimers() {}

    /** One slot of The Forge menu. False if it told us nothing (not loaded yet, or wording we don't know). */
    public static boolean menuSlot(Profile p, int slot, String rawName, List<String> lore, long now) {
        if (slot < 1 || slot > SLOTS) return false;
        String name = BuffTimers.clean(rawName);
        if (name.isEmpty()) return false;
        if (UNUSED.matcher(name).matches()) {
            p.slots.remove(slot);
            p.seen = true;
            return true;
        }
        for (String raw : lore) {
            Matcher m = LEFT.matcher(BuffTimers.clean(raw));
            if (!m.matches()) continue;
            if (!set(p, slot, name, m.group(1), now)) return false;
            Item item = p.slots.get(slot);
            if (item.end <= now) item.alerted = true; // the player is looking at it
            return true;
        }
        return false;
    }

    /** One line of the tab list's Forges widget. True if it was a forge slot line we understood. */
    public static boolean tabLine(Profile p, String raw, long now) {
        Matcher m = TAB.matcher(BuffTimers.clean(raw));
        if (!m.matches()) return false;
        int slot = Integer.parseInt(m.group(1));
        if (m.group(2) != null) {
            p.slots.remove(slot);
            p.seen = true;
            return true;
        }
        return set(p, slot, m.group(3).trim(), m.group(4), now);
    }

    private static boolean set(Profile p, int slot, String name, String left, long now) {
        boolean ready = left.startsWith("Ready") || left.startsWith("Completed");
        BuffTimers.Time shown = ready ? null : BuffTimers.time(left);
        if (!ready && shown == null) return false;
        Item old = p.slots.get(slot);
        boolean same = old != null && name.equals(old.name);
        Item item = same ? old : new Item();
        item.name = name;
        if (ready) {
            // keep the old finish time if it had already passed
            item.end = same && old.end <= now ? old.end : now;
        } else {
            boolean wasDone = same && old.end <= now;
            item.end = now + BuffTimers.fit(same ? Math.max(0, old.end - now) : 0, shown);
            // a few seconds left just after we called it ready is rounding, anything longer is a new run
            if (!wasDone || shown.ms() >= 60_000) item.alerted = false;
        }
        p.slots.put(slot, item);
        p.seen = true;
        return true;
    }

    /** Names that have finished since the last call, each given once. */
    public static List<String> newlyReady(Profile p, long now) {
        List<String> out = new ArrayList<>();
        for (Item item : p.slots.values()) {
            if (item.alerted || item.end > now) continue;
            item.alerted = true;
            out.add(item.name);
        }
        return out;
    }
}
