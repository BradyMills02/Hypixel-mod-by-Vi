package vi.modid.dungeons;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import vi.modid.tracker.PeriodLog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The bookkeeping of the Dungeon Profit panel. No Minecraft classes, so it can be tested alone. */
public final class DungeonProfitLogic {
    public static final long BOOK_WINDOW_MS = 10_000, CLOSE_GRACE_MS = 1_000;
    public static final List<String> FLOORS = List.of("E", "F1", "F2", "F3", "F4", "F5", "F6", "F7",
            "M1", "M2", "M3", "M4", "M5", "M6", "M7", "?");

    /** The line Hypixel sends when you have opened a reward chest. Anchored, so a player's message can't match. */
    private static final Pattern REWARDS = Pattern.compile("^(WOOD|GOLD|DIAMOND|EMERALD|OBSIDIAN|BEDROCK) CHEST REWARDS$");
    private static final Pattern CROESUS_RUN = Pattern.compile(
            "^(?:\\(\\d+/\\d+\\) )?(Master )?(?:Mode )?(?:The )?Catacombs - (?:Floor ([IV]+)|(Entrance))\\b.*$");
    private static final List<String> NUMERALS = List.of("I", "II", "III", "IV", "V", "VI", "VII");

    /** A reward chest as last seen in its menu. type is "Wood" ... "Bedrock", unpriced = items without a price. */
    public record Chest(String type, double value, int unpriced, double cost, long seen, Supplier<Chest> again) {
        public Chest(String type, double value, int unpriced, double cost, long seen) {
            this(type, value, unpriced, cost, seen, null);
        }

        /** The same chest at today's prices: prices may not have loaded yet when its menu was read. */
        public Chest priced() { return again == null ? this : again.get(); }
    }

    private static final List<String> PET_RARITIES = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC");

    /** Lowest BIN id of a pet item, "SPIRIT;4" for a Legendary Spirit; "PET" (no price) if petInfo can't be read. */
    public static String petPriceId(String petInfo) {
        try {
            JsonObject o = JsonParser.parseString(petInfo).getAsJsonObject();
            int rarity = PET_RARITIES.indexOf(o.get("tier").getAsString());
            return rarity < 0 ? "PET" : o.get("type").getAsString() + ";" + rarity;
        } catch (RuntimeException e) {
            return "PET";
        }
    }

    /** "Wood" ... "Bedrock" for the reward line, else null. */
    public static String typeOfLine(String line) {
        Matcher m = REWARDS.matcher(line.trim());
        if (!m.matches()) return null;
        return m.group(1).charAt(0) + m.group(1).substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** "F7" or "M7" from a Croesus run menu's title, else null. */
    public static String floorOfTitle(String title) {
        Matcher m = CROESUS_RUN.matcher(title);
        if (!m.matches()) return null;
        if (m.group(3) != null) return "E";
        int n = NUMERALS.indexOf(m.group(2)) + 1;
        return n == 0 ? null : (m.group(1) != null ? "M" : "F") + n;
    }

    /** Which chests are waiting for their chat line, so each one counts once. */
    public static final class State {
        private final Map<String, Chest> waiting = new LinkedHashMap<>();
        private String open, booked;
        private long closedAt;

        /** The open, unopened chest, every tick. */
        public void seen(Chest c) {
            if (!c.type().equals(open)) booked = null;
            open = c.type();
            closedAt = 0;
            if (!c.type().equals(booked)) waiting.put(c.type(), c);
        }

        /** Every tick no reward chest menu is open. A short gap (the menu being sent again) changes nothing. */
        public void closed(long now) {
            if (open == null) return;
            if (closedAt == 0) closedAt = now;
            else if (now - closedAt >= CLOSE_GRACE_MS) left();
        }

        /** A different menu is open: the next chest is a new one. */
        public void left() {
            open = null;
            booked = null;
            closedAt = 0;
        }

        /** A reward line arrived: the chest to count, or null. */
        public Chest opened(String type, long now) {
            Chest c = waiting.remove(type);
            if (c == null || now - c.seen() > BOOK_WINDOW_MS) return null;
            if (type.equals(open)) booked = type; // the menu may still show the chest for a moment
            return c;
        }
    }

    public static final class FloorPile {
        public long runs, chests;
        public double value, cost;
    }

    public static final class Pile extends PeriodLog.Pile {
        public long runs, timedRuns, runMs, chests, unpriced, rerolls;
        public double value, chestCost, rerollCost;
        public Map<String, FloorPile> floors = new LinkedHashMap<>();

        @Override public void fixNulls() {
            if (floors == null) floors = new LinkedHashMap<>();
            floors.values().removeIf(Objects::isNull);
        }

        public double profit() { return value - chestCost - rerollCost; }

        public boolean empty() { return runs == 0 && chests == 0 && rerolls == 0; }

        private FloorPile floor(String f) { return floors.computeIfAbsent(FLOORS.contains(f) ? f : "?", k -> new FloorPile()); }

        public void addRun(String floor, long ms) {
            runs++;
            floor(floor).runs++;
            if (ms > 0) { timedRuns++; runMs += ms; }
        }

        public void addChest(String floor, Chest c) {
            chests++;
            value += c.value();
            chestCost += c.cost();
            unpriced += c.unpriced();
            FloorPile f = floor(floor);
            f.chests++;
            f.value += c.value();
            f.cost += c.cost();
        }

        /** coins 0 = the feather had no price. */
        public void addReroll(String floor, double coins) {
            rerolls++;
            rerollCost += coins;
            if (coins <= 0) unpriced++;
            floor(floor).cost += coins;
        }
    }
}
