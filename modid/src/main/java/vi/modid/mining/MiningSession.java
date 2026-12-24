package vi.modid.mining;

import vi.modid.tracker.PeriodLog;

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

    public record Snapshot(List<Line> lines, double total, long activeMs, boolean paused, boolean started) {}

    public static final class Pile extends PeriodLog.Pile {
        public Map<String, Long> raw = new LinkedHashMap<>(); // raw units, by the name of the chain's lowest tier

        @Override public void fixNulls() {
            if (raw == null) raw = new LinkedHashMap<>();
            raw.values().removeIf(java.util.Objects::isNull);
        }
    }

    private final ItemDatabase db;
    public final PeriodLog<Pile> log = new PeriodLog<>(Pile::new);
    private boolean away;

    public MiningSession(ItemDatabase db) { this.db = db; }

    public synchronized void addItem(String displayName, long amount, long now) {
        ItemDatabase.Match m = db.find(displayName);
        String base = m.chain().tiers.get(0).name();
        long units = amount * m.tier().amount();
        if (amount < 0) {
            // turned into a higher form, or a higher form that turned out not to be new (see SackLedger)
            log.add(p -> p.raw.computeIfPresent(base, (k, have) -> Math.max(0, have + units)));
            return;
        }
        log.activity(now);
        log.add(p -> p.raw.merge(base, units, Long::sum));
    }

    /** idleMs = 0 means never pause for being idle. The clock never runs away from the mining islands. */
    public synchronized void tick(long now, long idleMs, boolean onMiningIsland) {
        away = !onMiningIsland;
        log.tick(now, idleMs, onMiningIsland);
    }

    public synchronized void reset() { log.resetSession(); }

    public synchronized Snapshot snapshot(String view, BazaarPrices prices, boolean sellOffer, double taxFraction, long now) {
        Pile pile = log.get(view);
        List<Line> lines = new ArrayList<>();
        double total = 0;
        for (var e : pile.raw.entrySet()) {
            List<ItemDatabase.Tier> tiers = db.find(e.getKey()).chain().tiers;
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
        long active = log.activeMs(view, now);
        boolean started = !pile.raw.isEmpty();
        return new Snapshot(lines, total, active, started && (away || log.paused(now)), started);
    }
}
