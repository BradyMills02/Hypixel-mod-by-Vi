package vi.modid.lodestone.sacks;

import java.util.HashMap;
import java.util.Map;

/**
 * Ported from Lodestone Profit Tracker verbatim. "You Supercrafted X xN!" (and the
 * cross-message gemstone-tier compaction removal, see {@link SackMessages}) both arrive
 * *before* the matching "[Sacks] +N X" addition line that would otherwise double-count the
 * crafted/compacted amount as freshly mined. This records a pending negative offset and
 * nets it off whichever later addition(s) for that exact item name actually show up --
 * order-correct regardless of how the addition splits across one or more messages.
 */
public final class PendingCraftOffsets {
	private static final long KEEP_MS = 60_000;
	private final Map<String, Long> pending = new HashMap<>();
	private final Map<String, Long> recordedAt = new HashMap<>();

	public void record(String displayName, long amount) {
		expire();
		pending.merge(displayName, amount, Long::sum);
		recordedAt.put(displayName, System.currentTimeMillis());
	}

	/** Nets any pending offset off this addition; returns what's left to actually credit (never negative). */
	public long consume(String displayName, long amount) {
		expire();
		Long owed = pending.get(displayName);
		if (owed == null || owed <= 0) {
			return amount;
		}
		long used = Math.min(owed, amount);
		long remaining = owed - used;
		if (remaining > 0) {
			pending.put(displayName, remaining);
		} else {
			pending.remove(displayName);
		}
		return amount - used;
	}

	private void expire() {
		long old = System.currentTimeMillis() - KEEP_MS;
		pending.keySet().removeIf(name -> recordedAt.getOrDefault(name, 0L) < old);
	}
}
