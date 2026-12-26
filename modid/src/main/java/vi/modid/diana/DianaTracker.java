package vi.modid.diana;

import vi.modid.tracker.IdleClock;
import vi.modid.tracker.Periods;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Diana bookkeeping, with no Minecraft code in it. Feeds every gain into three piles:
 * the current session, today and the current mayor term (by SkyBlock election year). Total is all terms added up.
 *
 * Crowns of Avarice: each crown is remembered by its item UUID with the last coin count we saw.
 * Only increases on the SAME crown count, so swapping crowns mid-session never shows up as a
 * fake jump; swapping back to an earlier crown picks up where it left off.
 */
public final class DianaTracker {
    public static final long CROWN_MAX = 1_000_000_000L;
    /** Rare drops and sack items only count if Diana activity happened this recently. */
    static final long DIANA_WINDOW_MS = 120_000;
    /** A [Sacks] line can come in this long after you got the items, so it still counts after you leave the Hub. */
    static final long LATE_SACK_MS = 30_000;
    /** A RARE DROP chat line and the later [Sacks] line for the same item are one drop, not two. */
    static final long SACK_DEDUPE_MS = 90_000;
    /** A drop this soon after a LOOT SHARE line came from someone else's mob. */
    static final long SHARE_MS = 2_000;
    /** The Archfiend Helmet's line comes right after the drop it changed. */
    static final long HELMET_MS = 2_000;
    /** A crown gain this soon after a "Wow! You dug out X coins!" line came from that treasure burrow. */
    static final long TREASURE_LINK_MS = 5_000;

    public static final String SOURCE_TREASURE = "Treasure Burrows";
    public static final String SOURCE_OTHER = "Mob Kills & Other";

    private Periods<DianaStats> periods = new Periods<>(); // Session and Daily; Total is every term together
    private final IdleClock clock = new IdleClock();
    private final Map<Integer, DianaStats> terms;
    private final Map<String, Long> crownLast = new HashMap<>();
    private final Map<String, Deque<Long>> recentDrops = new HashMap<>();
    private final Deque<MobDrop> mobDrops = new ArrayDeque<>(); // counted just now, the helmet may still change them
    private long lastActivity, lastCoinLine, lastShare;
    private long leftAt; // when you left the island you dug on, 0 = still there
    private String currentCrown;
    private long currentCrownCoins;
    private boolean dirty;

    public DianaTracker(Map<Integer, DianaStats> savedTerms) {
        this.terms = savedTerms == null ? new LinkedHashMap<>() : savedTerms;
        this.terms.values().forEach(DianaStats::fixNulls);
        load(null);
    }

    /** Takes over the saved Session and Daily (null = nothing saved). */
    public synchronized void load(Periods<DianaStats> saved) {
        periods = saved == null ? new Periods<>() : saved;
        if (periods.session == null) periods.session = new DianaStats();
        periods.session.fixNulls();
        if (periods.daily != null) periods.daily.fixNulls();
        roll(System.currentTimeMillis());
    }

    public synchronized Periods<DianaStats> periods() { return periods; }

    private void roll(long now) {
        String today = LocalDate.now().toString();
        if (!today.equals(periods.day) && periods.daily != null) addTime(clock.take(), now); // belongs to the old day
        if (periods.roll(today, DianaStats::new)) dirty = true;
    }

    // ---- inputs -------------------------------------------------------------------------

    public synchronized void onChat(DianaChat.Event e, long now) {
        switch (e.kind()) {
            case BURROW -> { activity(now); each(now, s -> s.burrows++); }
            case COINS -> {
                activity(now);
                lastCoinLine = now;
                each(now, s -> s.coinFinds.merge(Long.toString(e.amount()), 1L, Long::sum));
                // While a Crown of Avarice is eating coins they never reach the purse; the crown
                // reading picks them up instead, so don't count them twice.
                if (!crownConsuming()) each(now, s -> s.burrowCoins += e.amount());
            }
            case MOB -> { activity(now); each(now, s -> s.mobs.merge(e.item(), 1L, Long::sum)); }
            case DROP -> {
                // a dug out drop can only be Diana, so the first one after you arrive counts too
                if (!DianaDrops.counts(e) || !e.dugOut() && !dianaRecently(now)) return;
                activity(now);
                if (e.dugOut()) each(now, s -> s.treasures.merge(e.item(), 1L, Long::sum));
                each(now, s -> s.addItem(e.item(), e.amount()));
                // kept apart, so it does not count towards your own mobs' drop chance
                if (shared(e, now)) each(now, s -> s.lootShared.merge(e.item(), e.amount(), Long::sum));
                expectInSacks(e.item(), e.amount(), now);
                mobDrops.removeIf(d -> now - d.at() > HELMET_MS);
                // the helmet leaves what you dig out alone
                if (!e.dugOut()) mobDrops.add(new MobDrop(e.item(), e.amount(), shared(e, now), now));
            }
        }
    }

    /** A counted drop from a mob. */
    public record MobDrop(String item, long amount, boolean shared, long at) {}

    /** So the [Sacks] line that follows a drop message doesn't count the same items again. */
    private void expectInSacks(String item, long amount, long now) {
        Deque<Long> q = recentDrops.computeIfAbsent(DianaChat.norm(item), k -> new ArrayDeque<>());
        for (long i = 0; i < Math.min(amount, 1000); i++) q.add(now);
    }

    /** The High Class Archfiend Helmet doubled or deleted a drop. Returns the drop it was, or null if none of ours. */
    public synchronized MobDrop onArchfiend(DianaChat.Helmet h, long now) {
        String name = DianaChat.norm(h.item());
        mobDrops.removeIf(d -> now - d.at() > HELMET_MS);
        MobDrop drop = mobDrops.stream().filter(d -> DianaChat.norm(d.item()).equals(name)).findFirst()
                // "a Chimera" for the drop "Chimera I"
                .orElseGet(() -> mobDrops.stream().filter(d -> DianaChat.norm(d.item()).startsWith(name + " "))
                        .findFirst().orElse(null));
        if (drop == null) return null;
        mobDrops.remove(drop); // one helmet line for each drop
        long change = h.doubled() ? drop.amount() : -drop.amount();
        each(now, s -> {
            s.items.merge(drop.item(), change, (have, more) -> have + more > 0 ? have + more : null);
            if (drop.shared()) s.lootShared.merge(drop.item(), change, (have, more) -> have + more > 0 ? have + more : null);
        });
        if (h.doubled()) expectInSacks(drop.item(), drop.amount(), now);
        else {
            Deque<Long> q = recentDrops.get(DianaChat.norm(drop.item()));
            for (long i = 0; q != null && !q.isEmpty() && i < drop.amount(); i++) q.pollLast();
        }
        return drop;
    }

    /** A LOOT SHARE line: you helped with someone else's mob. */
    public synchronized void onLootShare(long now) { lastShare = now; }

    /** Whether this drop is from someone else's mob. */
    public synchronized boolean shared(DianaChat.Event e, long now) {
        return !e.dugOut() && lastShare != 0 && now - lastShare <= SHARE_MS;
    }

    /** You left the island: Diana is over until you dig again. */
    public synchronized void left(long now) { if (lastActivity != 0 && leftAt == 0) leftAt = now; }

    /** One line of a [Sacks] hover message. */
    public synchronized void onSackItem(String name, long amount, long now) {
        if (!claimsSacks(now)) return;
        if (amount < 0) {
            // the sacks turned these into an enchanted item (in the same message), so they are not counted twice
            String used = name.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
            final long back = amount;
            each(now, s -> s.items.computeIfPresent(used, (k, have) -> have + back > 0 ? have + back : null));
            return;
        }
        // your other gathering goes into the sacks too, so only items Diana can drop count
        if (amount == 0 || !DianaDrops.isDianaItem(name)) return;
        Deque<Long> q = recentDrops.get(DianaChat.norm(name));
        while (q != null && !q.isEmpty() && amount > 0) {
            if (now - q.peekFirst() <= SACK_DEDUPE_MS) amount--; // already counted from the drop message
            q.pollFirst();
        }
        if (amount <= 0) return;
        String clean = name.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
        final long n = amount;
        each(now, s -> s.addItem(clean, n));
    }

    /** Called a few times a second with the Crown of Avarice on your head (uuid + collected_coins), or null uuid if none. */
    public synchronized void onHelmet(String uuid, long coins, long now) {
        currentCrown = uuid;
        currentCrownCoins = coins;
        if (uuid == null) return;
        // remember the crown's total in any pile that's already tracking Diana, so the HUD/GUI can show it
        for (DianaStats s : new DianaStats[]{periods.session, daily(now), term(now)}) {
            if (s.started()) {
                Long prev = s.crownTotals.put(uuid, coins);
                if (prev == null || prev != coins) dirty = true;
            }
        }
        Long last = crownLast.put(uuid, coins);
        if (last == null || coins <= last) return; // first sighting = baseline; a drop = something odd, re-baseline
        // the crown eats coins from any mob anywhere: they are Diana coins only while you're digging, and never start or extend that
        if (!dianaRecently(now)) return;
        long gained = coins - last;
        String source = now - lastCoinLine <= TREASURE_LINK_MS ? SOURCE_TREASURE : SOURCE_OTHER;
        each(now, s -> {
            s.addCrown(uuid, gained, source);
            s.crownTotals.put(uuid, coins);
        });
    }

    /** Call every client tick. Time counts while digs and drops keep coming. idleMs 0 = never pause. */
    public synchronized void tick(long now, long idleMs) {
        roll(now);
        clock.tick(now, idleMs, leftAt == 0);
    }

    private void addTime(long ms, long now) {
        if (ms <= 0) return;
        for (DianaStats s : new DianaStats[]{periods.session, periods.daily, term(now)}) {
            s.activeMs += ms;
            s.treasureMs += ms;
            if (currentCrown != null) s.crownMs.merge(currentCrown, ms, Long::sum);
        }
        dirty = true;
    }

    /** Adds the held back time to the piles, so it isn't lost on quit. */
    public synchronized void flush(long now) {
        roll(now);
        addTime(clock.take(), now);
    }

    // ---- state --------------------------------------------------------------------------

    public synchronized boolean isPaused(long now) { return leftAt != 0 || clock.paused(now); }
    /** Time not yet added to the saved piles. */
    public synchronized long pendingMs(long now) { return clock.pending(now); }

    public synchronized DianaStats session() { return periods.session; }
    public synchronized DianaStats daily(long now) { roll(now); return periods.daily; }

    /** Every saved mayor term added together. */
    public synchronized DianaStats total() {
        DianaStats sum = new DianaStats();
        terms.values().forEach(sum::addAll);
        return sum;
    }

    public synchronized DianaStats term(long now) { return terms.computeIfAbsent(SkyBlockTime.electionYear(now), k -> new DianaStats()); }
    public synchronized Map<Integer, DianaStats> terms() { return terms; }

    /** Merges what SBO saved into the mayor terms. Session and Daily stay as they are. */
    public synchronized void importSbo(Map<Integer, DianaStats> events, java.util.function.UnaryOperator<String> sameItem) {
        events.forEach((year, sbo) -> SboImport.merge(terms.computeIfAbsent(year, k -> new DianaStats()), sbo, sameItem));
        dirty = true;
    }

    public synchronized String currentCrown() { return currentCrown; }
    public synchronized long currentCrownCoins() { return currentCrownCoins; }
    public synchronized boolean crownConsuming() { return currentCrown != null && currentCrownCoins < CROWN_MAX; }

    public synchronized void resetSession() {
        addTime(clock.take(), System.currentTimeMillis());
        periods.session = new DianaStats();
        lastActivity = 0;
        clock.stop();
        dirty = true;
    }
    public synchronized void resetTerm(long now) { terms.put(SkyBlockTime.electionYear(now), new DianaStats()); dirty = true; }

    /** True once since the last call if the saved (term) data changed. */
    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    public synchronized boolean dianaRecentlyNow(long now) { return dianaRecently(now); }

    private boolean dianaRecently(long now) { return leftAt == 0 && claimsSacks(now); }

    private boolean claimsSacks(long now) {
        return lastActivity != 0 && now - lastActivity <= DIANA_WINDOW_MS && (leftAt == 0 || now - leftAt <= LATE_SACK_MS);
    }

    private void activity(long now) {
        lastActivity = now;
        leftAt = 0;
        roll(now);
        addTime(clock.activity(now), now);
    }

    private void each(long now, java.util.function.Consumer<DianaStats> f) {
        roll(now);
        for (DianaStats s : new DianaStats[]{periods.session, periods.daily, term(now)}) {
            s.touch(now);
            s.sboOnly = false; // we counted some of it ourselves now
            f.accept(s);
        }
        dirty = true;
    }
}
