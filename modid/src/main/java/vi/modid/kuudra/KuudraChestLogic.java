/*
 * Adapted from IQ Addons (github.com/pehenrii/IQ), utils/ChestProfitUtil.java, events/dispatcher/detector/
 * ChestInteractionDetector.java, model/profit/chest/type/ChestKeyType.java and manager/calculator/impl/
 * SalvageValueCalculator.java, Apache License 2.0. Changed for Mod by Vi: rewritten without Minecraft classes,
 * a chest is only counted when its chat line arrives, and totals are kept per period and per key tier.
 */
package vi.modid.kuudra;

import vi.modid.tracker.PeriodLog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The maths and the chest bookkeeping of the Kuudra Profit panel. No Minecraft classes, so it can be tested alone. */
public final class KuudraChestLogic {
    public static final long BOOK_WINDOW_MS = 10_000, CLOSE_GRACE_MS = 1_000;
    public static final List<String> TIERS = List.of("Basic", "Hot", "Burning", "Fiery", "Infernal", "?");
    /** Key prices from IQ, Basic to Infernal. Not confirmed in game, so the panel says "est.". */
    private static final long[] KEY_COINS = {200_000, 400_000, 750_000, 1_500_000, 3_000_000}; // shop price before any discount
    private static final int[] KEY_MATERIAL = {2, 4, 16, 40, 80};

    private static final Pattern COUNT = Pattern.compile("^(.*?)\\s+x([\\d,]+)$");
    private static final Pattern TIER = Pattern.compile("\\b(basic|hot|burning|fiery|infernal)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARMOUR = Pattern.compile("^(CRIMSON|AURORA|TERROR|FERVOR|HOLLOW)_(HELMET|CHESTPLATE|LEGGINGS|BOOTS)$");

    public enum Type { PAID, FREE }

    /** One loot slot: shown name (for stars), price id and how many. */
    public record Item(String id, String name, long count) {}

    /** A chest as last seen in its menu. */
    public record Chest(Type type, String tier, List<Item> items, long seen) {}

    /** Coins for one of this id, 0 if there is no price. */
    public interface Prices { double each(String id); }

    public record Value(double coins, int unpriced) {}

    public static final class TierPile {
        public long paid;
        public double value, cost;
    }

    public static final class Pile extends PeriodLog.Pile {
        public long runs, failed, timedRuns, runMs, free, paid, unpriced, unknownKeys;
        public double value, keyCost, rerollCost;
        public Map<String, TierPile> tiers = new LinkedHashMap<>();

        @Override public void fixNulls() {
            if (tiers == null) tiers = new LinkedHashMap<>();
            tiers.values().removeIf(java.util.Objects::isNull);
        }

        public double profit() { return value - keyCost - rerollCost; }

        public boolean empty() { return runs == 0 && failed == 0 && free == 0 && paid == 0 && rerollCost == 0 && unpriced == 0; }

        private TierPile tier(String t) { return tiers.computeIfAbsent(t, k -> new TierPile()); }

        public void addRun(long ms, boolean completed) {
            if (!completed) { failed++; return; }
            runs++;
            if (ms > 0) { timedRuns++; runMs += ms; }
        }

        /** keyCoins below 0 = the tier is not known, so the key cost is not either. */
        public void addChest(Type type, String tier, Value v, double keyCoins, int keyUnpriced) {
            value += v.coins();
            unpriced += v.unpriced();
            if (type == Type.FREE) { free++; return; }
            paid++;
            TierPile t = tier(tier);
            t.paid++;
            t.value += v.coins();
            if (keyCoins < 0) { unknownKeys++; return; }
            keyCost += keyCoins;
            unpriced += keyUnpriced;
            t.cost += keyCoins;
        }

        public void addReroll(Type type, String tier, double coins) {
            rerollCost += coins;
            if (coins <= 0) unpriced++;
            if (type == Type.PAID) tier(tier).cost += coins;
        }
    }

    // ------------------------------------------------------------------ reading text

    public static Type typeOfTitle(String title) {
        return title.contains("Paid Chest") ? Type.PAID : title.contains("Free Chest") ? Type.FREE : null;
    }

    /** The reward line in chat. Lines with a colon are left out, so players can't fake it. */
    public static Type typeOfLine(String line) {
        if (line.indexOf(':') >= 0) return null;
        return line.contains("PAID CHEST REWARDS") ? Type.PAID : line.contains("FREE CHEST REWARDS") ? Type.FREE : null;
    }

    /** "Crimson Essence x1,234" -> name and count; without " xN" the stack size counts. */
    public static Item parseName(String id, String name, int stack) {
        Matcher m = COUNT.matcher(name.trim());
        if (m.matches()) {
            try { return new Item(id, m.group(1), Long.parseLong(m.group(2).replace(",", ""))); }
            catch (NumberFormatException ignored) {}
        }
        return new Item(id, name.trim(), Math.max(1, stack));
    }

    /** Key tier from the info item's lore, "?" if no line names one. */
    public static String tierOf(List<String> lore) {
        for (String line : lore) {
            if (!line.toLowerCase(Locale.ROOT).contains("kuudra")) continue;
            Matcher m = TIER.matcher(line);
            if (m.find()) {
                String t = m.group(1).toLowerCase(Locale.ROOT);
                return Character.toUpperCase(t.charAt(0)) + t.substring(1);
            }
        }
        return "?";
    }

    // ------------------------------------------------------------------ prices

    /**
     * Plain Crimson style armour is worth the essence it salvages into, not its auction price.
     * essenceBonus is the Kuudra pet's extra Crimson Essence in percent, on the essence a chest gives.
     */
    public static Value value(List<Item> items, Prices prices, double essenceBonus) {
        double coins = 0;
        int unpriced = 0;
        for (Item i : items) {
            double each = ARMOUR.matcher(i.id()).matches()
                    ? prices.each("ESSENCE_CRIMSON") * salvageEssence(i.name())
                    : best(i.id(), prices);
            if (each > 0) coins += each * i.count() * (i.id().equals("ESSENCE_CRIMSON") ? 1 + essenceBonus / 100 : 1);
            else unpriced++;
        }
        return new Value(coins, unpriced);
    }

    /** "A|B" is a book with several enchants: the most valuable of them, never the sum. */
    private static double best(String ids, Prices prices) {
        double best = 0;
        for (String id : ids.split("\\|")) best = Math.max(best, prices.each(id));
        return best;
    }

    static int salvageEssence(String name) {
        int stars = (int) name.chars().filter(c -> c == '✪').count(), cost = 0;
        for (int s = 1; s <= stars; s++) cost += 20 + s * 5;
        return 108 + (int) Math.floor(cost * 0.63);
    }

    /** Coins for a paid chest's key and how many parts had no price; null if the tier is unknown. */
    public static Value keyCost(String tier, String materialId, double discountPercent, Prices prices) {
        int t = TIERS.indexOf(tier);
        if (t < 0 || t >= KEY_COINS.length) return null;
        double star = prices.each("CORRUPTED_NETHER_STAR"), material = prices.each(materialId);
        return new Value(KEY_COINS[t] * (1 - discountPercent / 100) + 2 * star + KEY_MATERIAL[t] * material, (star > 0 ? 0 : 1) + (material > 0 ? 0 : 1));
    }

    // ------------------------------------------------------------------ menu and chat state

    /** Which chests are waiting for their chat line, and which rerolls the open menu has shown. */
    public static final class State {
        private final Map<Type, Chest> waiting = new LinkedHashMap<>();
        private Type open, booked;
        private Boolean chestUsed, shardUsed;
        private long closedAt;

        /** Every tick a chest menu is open. Returns the rerolls just made: true = chest, false = shard. */
        public List<Boolean> menu(Type type, Boolean chestRerolled, Boolean shardRerolled) {
            if (open != type) forget();
            open = type;
            closedAt = 0;
            List<Boolean> made = new ArrayList<>();
            if (Boolean.FALSE.equals(chestUsed) && Boolean.TRUE.equals(chestRerolled)) made.add(true);
            if (Boolean.FALSE.equals(shardUsed) && Boolean.TRUE.equals(shardRerolled)) made.add(false);
            if (chestRerolled != null) chestUsed = chestRerolled;
            if (shardRerolled != null) shardUsed = shardRerolled;
            return made;
        }

        /** The loot of the open, unopened chest. */
        public void seen(Chest c) {
            if (c.type() != booked) waiting.put(c.type(), c);
        }

        /** Every tick no chest menu is open. A short gap (the menu being sent again) changes nothing. */
        public void closed(long now) {
            if (open == null) return;
            if (closedAt == 0) closedAt = now;
            else if (now - closedAt >= CLOSE_GRACE_MS) forget();
        }

        /** A different menu is open: the next chest is a new one, even within the short gap. */
        public void left() { forget(); }

        private void forget() {
            open = null;
            booked = null;
            chestUsed = null;
            shardUsed = null;
            closedAt = 0;
        }

        /** A reward line arrived: the chest to count, or null. */
        public Chest opened(Type type, long now) {
            Chest c = waiting.remove(type);
            if (c == null || now - c.seen() > BOOK_WINDOW_MS) return null;
            if (open == type) booked = type; // the menu may still show the old loot for a moment
            return c;
        }
    }
}
