package vi.modid.mining;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Accumulates everything collected as RAW units per item chain, then on demand re-packs each
 * chain into the highest tier that is sack-safe (enchanted form, or Flawless for gems),
 * with the remainder spilling into lower tiers. That's how "3 Enchanted Coal + 40 Coal" and
 * "500 Rough + 2 Flawed" end up shown in their most compact form.
 */
public final class MiningSession {
    public record Line(String name, long count, double value, boolean priced) {}

    public record Snapshot(List<Line> lines, double total, double perHour,
                           long activeMs, boolean paused, boolean started) {}

    private final ItemDatabase db;
    private final Map<String, Long> rawByChain = new LinkedHashMap<>();
    private final Map<String, ItemDatabase.Chain> chains = new LinkedHashMap<>();
    private long activeMs, lastGain, lastTick;
    private boolean started, away;

    public MiningSession(ItemDatabase db) { this.db = db; }

    public synchronized void addItem(String displayName, long amount, long now) {
        ItemDatabase.Match m = db.find(displayName);
        if (amount < 0) {
            // compaction inside the sacks: raw items turned into their enchanted form (the gain is in the same message)
            Long have = rawByChain.get(m.chain().key);
            if (have != null) rawByChain.put(m.chain().key, Math.max(0, have + amount * m.tier().amount()));
            return;
        }
        if (!started) { started = true; lastTick = now; }
        lastGain = now;
        chains.putIfAbsent(m.chain().key, m.chain());
        rawByChain.merge(m.chain().key, amount * m.tier().amount(), Long::sum);
    }

    /** pauseAfterMs = 0 means never pause for being idle. The clock never runs away from the mining islands. */
    public synchronized void tick(long now, long pauseAfterMs, boolean onMiningIsland) {
        away = !onMiningIsland;
        if (!started) return;
        long dt = Math.min(now - lastTick, 5_000);
        lastTick = now;
        if (!away && !isIdle(now, pauseAfterMs)) activeMs += dt;
    }

    private boolean isIdle(long now, long pauseAfterMs) {
        return pauseAfterMs > 0 && now - lastGain > pauseAfterMs;
    }

    public synchronized void reset() {
        rawByChain.clear();
        chains.clear();
        activeMs = lastGain = lastTick = 0;
        started = false;
    }

    public synchronized Snapshot snapshot(BazaarPrices prices, boolean sellOffer, double taxFraction,
                                          long now, long pauseAfterMs) {
        List<Line> lines = new ArrayList<>();
        double total = 0;
        for (var e : rawByChain.entrySet()) {
            List<ItemDatabase.Tier> tiers = chains.get(e.getKey()).tiers;
            long left = e.getValue();
            for (int i = tiers.size() - 1; i >= 0 && left > 0; i--) {
                ItemDatabase.Tier t = tiers.get(i);
                // skip a tier with no Bazaar price (bad id / empty book) and use the one below it
                if (i > 0 && prices.isLoaded() && !prices.hasPrice(t.id(), sellOffer)) continue;
                long n = left / t.amount();
                if (n <= 0) continue;
                double value = n * prices.price(t.id(), sellOffer) * (1 - taxFraction);
                lines.add(new Line(t.name(), n, value, prices.hasPrice(t.id(), sellOffer)));
                total += value;
                left -= n * t.amount();
            }
        }
        lines.sort(Comparator.comparingDouble(Line::value).reversed());
        double perHour = activeMs >= 5_000 ? total / (activeMs / 3_600_000.0) : 0;
        return new Snapshot(lines, total, perHour, activeMs, started && (away || isIdle(now, pauseAfterMs)), started);
    }
}
