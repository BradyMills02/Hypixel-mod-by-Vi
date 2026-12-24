package vi.modid.diana;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Diana bookkeeping, with no Minecraft code in it. Feeds every gain into two piles:
 * the current session and the current mayor term (by SkyBlock election year).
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
    /** A crown gain this soon after a "Wow! You dug out X coins!" line came from that treasure burrow. */
    static final long TREASURE_LINK_MS = 5_000;

    public static final String SOURCE_TREASURE = "Treasure Burrows";
    public static final String SOURCE_OTHER = "Mob Kills & Other";

    private DianaStats session = new DianaStats();
    private final Map<Integer, DianaStats> terms;
    private final Map<String, Long> crownLast = new HashMap<>();
    private final Map<String, Deque<Long>> recentDrops = new HashMap<>();
    private long lastActivity, lastTick, lastCoinLine;
    private long leftAt; // when you left the island you dug on, 0 = still there
    private String currentCrown;
    private long currentCrownCoins;
    private boolean dirty;

    public DianaTracker(Map<Integer, DianaStats> savedTerms) {
        this.terms = savedTerms == null ? new LinkedHashMap<>() : savedTerms;
        this.terms.values().forEach(DianaStats::fixNulls);
    }

    // ---- inputs -------------------------------------------------------------------------

    public synchronized void onChat(DianaChat.Event e, long now) {
        switch (e.kind()) {
            case BURROW -> { activity(now); each(now, s -> s.burrows++); }
            case COINS -> {
                activity(now);
                lastCoinLine = now;
                // While a Crown of Avarice is eating coins they never reach the purse; the crown
                // reading picks them up instead, so don't count them twice.
                if (!crownConsuming()) each(now, s -> s.burrowCoins += e.amount());
            }
            case MOB -> { activity(now); each(now, s -> s.mobs.merge(e.item(), 1L, Long::sum)); }
            case DROP -> {
                if (!dianaRecently(now)) return;
                activity(now);
                each(now, s -> s.addItem(e.item(), e.amount()));
                Deque<Long> q = recentDrops.computeIfAbsent(DianaChat.norm(e.item()), k -> new ArrayDeque<>());
                for (long i = 0; i < Math.min(e.amount(), 1000); i++) q.add(now);
            }
        }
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
        if (amount == 0) return;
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
        for (DianaStats s : new DianaStats[]{session, term(now)}) {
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

    /** Call every client tick. Adds time to both piles only while you're actively doing Diana. */
    public synchronized void tick(long now, long pauseAfterMs) {
        long dt = lastTick == 0 ? 0 : Math.min(now - lastTick, 5_000);
        lastTick = now;
        if (dt <= 0 || lastActivity == 0 || isPaused(now, pauseAfterMs)) return;
        session.activeMs += dt;
        DianaStats t = term(now);
        t.activeMs += dt;
        if (currentCrown != null) {
            session.crownMs.merge(currentCrown, dt, Long::sum);
            t.crownMs.merge(currentCrown, dt, Long::sum);
        }
        dirty = true;
    }

    // ---- state --------------------------------------------------------------------------

    public synchronized boolean isPaused(long now, long pauseAfterMs) {
        return lastActivity == 0 || leftAt != 0 || now - lastActivity > pauseAfterMs;
    }

    public synchronized DianaStats session() { return session; }
    public synchronized DianaStats term(long now) { return terms.computeIfAbsent(SkyBlockTime.electionYear(now), k -> new DianaStats()); }
    public synchronized Map<Integer, DianaStats> terms() { return terms; }
    public synchronized String currentCrown() { return currentCrown; }
    public synchronized long currentCrownCoins() { return currentCrownCoins; }
    public synchronized boolean crownConsuming() { return currentCrown != null && currentCrownCoins < CROWN_MAX; }

    public synchronized void resetSession() { session = new DianaStats(); lastActivity = 0; }
    public synchronized void resetTerm(long now) { terms.put(SkyBlockTime.electionYear(now), new DianaStats()); dirty = true; }

    /** True once since the last call if the saved (term) data changed. */
    public synchronized boolean takeDirty() { boolean d = dirty; dirty = false; return d; }

    public synchronized boolean dianaRecentlyNow(long now) { return dianaRecently(now); }

    private boolean dianaRecently(long now) { return leftAt == 0 && claimsSacks(now); }

    private boolean claimsSacks(long now) {
        return lastActivity != 0 && now - lastActivity <= DIANA_WINDOW_MS && (leftAt == 0 || now - leftAt <= LATE_SACK_MS);
    }

    private void activity(long now) { lastActivity = now; leftAt = 0; }

    private void each(long now, java.util.function.Consumer<DianaStats> f) {
        session.touch(now);
        f.accept(session);
        DianaStats t = term(now);
        t.touch(now);
        f.accept(t);
        dirty = true;
    }
}
