package vi.modid.lodestone.inferno;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

import com.google.gson.Gson;
import org.slf4j.Logger;

import vi.modid.core.SafeFiles;
import vi.modid.lodestone.PeriodTracker;

/**
 * Every refuel of the Inferno slots, and what that makes the fuel cost for the panel. The same rule holds for
 * Session, Daily and Total:
 * <pre>
 *   Fuel used = the fuel that burnt during the period. A refuel's price is spread evenly over the time it burns,
 *               so three days of fuel bought on Monday cost a third on Tuesday, not all on Monday and 0 after.
 *   Days      = the time during the period that at least one slot had fuel. Three slots burning side by side for
 *               a day are one day, not three. Less than a day counts as one: drops only come in when you collect,
 *               so a morning with yesterday's drops in it must not be multiplied up to a whole day.
 *   Per day   = (Revenue - Fuel used) / Days
 * </pre>
 * No game classes, so it can be checked on its own.
 */
public final class InfernoFuelLog {
	static final long DAY = 24L * 60 * 60 * 1000;
	/** Older refuels are kept as sums only, so the file stays small. */
	private static final long KEEP = 30 * DAY;

	/** One refuel of one slot, burning from start to end. */
	private static final class Burn {
		int slot;
		long start, end;
		double coins;
		Map<String, Double> unpriced; // Bazaar id -> amount it was made of, until prices have loaded to work out the coins
	}

	/** Fuel burnt before from is already added up in coins and days, the burns cover the rest. */
	private static final class Period {
		long from;
		double coins, days;

		static Period startingAt(long from) {
			Period p = new Period();
			p.from = from;
			return p;
		}
	}

	private static final class Data {
		List<Burn> burns = new ArrayList<>(); // by start
		Period session = new Period(), daily = new Period(), total = new Period();
	}

	private final Path file;
	private final Logger logger;
	private final Data data;

	/** old: the sums from before this log. expiry: when each slot runs out. Both are only used the first time. */
	public InfernoFuelLog(Path file, PeriodTracker old, long[] expiry, long now, Logger logger) {
		this.file = file;
		this.logger = logger;
		Data loaded = SafeFiles.readJson(file, new Gson(), Data.class, logger);
		boolean usable = loaded != null && loaded.burns != null
				&& loaded.session != null && loaded.daily != null && loaded.total != null;
		data = usable ? loaded : new Data();
		data.burns.removeIf(b -> b == null || b.end <= b.start);
		if (loaded != null && !usable) {
			SafeFiles.backUp(file, logger);
		}
		if (!Files.exists(file)) {
			importOld(old, expiry, now);
		}
	}

	/** The old file had coins and days added up over all slots. What has not burnt yet goes in as fuel burning from now. */
	private void importOld(PeriodTracker old, long[] expiry, long now) {
		double left = 0;
		for (long end : expiry) {
			left += Math.max(0, end - now) / (double) DAY;
		}
		data.session = oldSums(old, PeriodTracker.Mode.SESSION, left, now);
		data.total = oldSums(old, PeriodTracker.Mode.TOTAL, left, now);
		double days = oldSum(old, PeriodTracker.Mode.TOTAL, "days"), coins = oldSum(old, PeriodTracker.Mode.TOTAL, "fuel");
		for (int slot = 0; slot < expiry.length; slot++) {
			long length = expiry[slot] - now;
			add(slot, now, length, days > 0 ? coins / days * length / DAY : 0, null, now);
		}
		save(now); // so this happens only once
	}

	private static Period oldSums(PeriodTracker old, PeriodTracker.Mode mode, double left, long now) {
		Period p = Period.startingAt(now);
		double days = oldSum(old, mode, "days"), burnt = Math.max(0, days - left);
		if (days > 0) {
			p.coins = oldSum(old, mode, "fuel") * burnt / days;
			// every slot added its own days, but together they can't have run longer than the time since the first refuel
			p.days = Math.min(burnt, old.activeMs(mode, 0) / (double) DAY);
		}
		return p;
	}

	private static double oldSum(PeriodTracker old, PeriodTracker.Mode mode, String key) {
		PeriodTracker.ItemCount sum = old.items(mode).get(key);
		return sum == null ? 0 : sum.count;
	}

	/** items: what the fuel is made of. {@link #price} turns that into coins. */
	public void add(int slot, long start, long length, Map<String, Double> items, long now) {
		add(slot, start, length, 0, items, now);
	}

	private void add(int slot, long start, long length, double coins, Map<String, Double> unpriced, long now) {
		if (length <= 0) {
			return;
		}
		Burn b = new Burn();
		b.slot = slot;
		b.start = start;
		b.end = start + length;
		b.coins = coins;
		b.unpriced = unpriced;
		data.burns.add(b);
		data.burns.sort(Comparator.comparingLong(x -> x.start));
		save(now);
	}

	/** Prices the fuel that is still waiting for it. Call it once prices have loaded. each: Bazaar id -> coins. */
	public void price(ToDoubleFunction<String> each, long now) {
		boolean any = false;
		for (Burn b : data.burns) {
			if (b.unpriced == null) {
				continue;
			}
			for (var item : b.unpriced.entrySet()) {
				b.coins += each.applyAsDouble(item.getKey()) * item.getValue();
			}
			b.unpriced = null;
			any = true;
		}
		if (any) {
			save(now);
		}
	}

	/** Takes this much time off the end of a slot's fuel. Returns what that fuel cost. */
	public double takeOut(int slot, long length, long now) {
		double refund = 0;
		for (int i = data.burns.size() - 1; i >= 0 && length > 0; i--) {
			Burn b = data.burns.get(i);
			if (b.slot != slot) {
				continue;
			}
			long cut = Math.min(length, b.end - b.start);
			double share = (double) cut / (b.end - b.start), coins = b.coins * share;
			if (b.unpriced != null) {
				b.unpriced.replaceAll((id, amount) -> amount * (1 - share));
			}
			refund += coins;
			length -= cut;
			b.coins -= coins;
			b.end -= cut;
			if (b.end <= b.start) {
				data.burns.remove(i);
			}
		}
		save(now);
		return refund;
	}

	public double fuelUsed(PeriodTracker.Mode mode, long now) {
		Period p = period(mode, now);
		return p.coins + burnt(p.from, now);
	}

	public double perDay(PeriodTracker.Mode mode, double revenue, long now) {
		Period p = period(mode, now);
		return (revenue - fuelUsed(mode, now)) / Math.max(1, p.days + daysBurning(p.from, now));
	}

	public void reset(PeriodTracker.Mode mode, long now) {
		Period fresh = Period.startingAt(now);
		switch (mode) {
			case SESSION -> data.session = fresh;
			case DAILY -> data.daily = fresh;
			case TOTAL -> data.total = fresh;
		}
		save(now);
	}

	private Period period(PeriodTracker.Mode mode, long now) {
		return switch (mode) {
			case SESSION -> data.session;
			case TOTAL -> data.total;
			case DAILY -> {
				ZoneId zone = ZoneId.systemDefault();
				long midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli();
				if (data.daily.from < midnight) {
					data.daily = Period.startingAt(midnight);
				}
				yield data.daily;
			}
		};
	}

	/** Coins of the fuel that burnt between these times. */
	private double burnt(long from, long to) {
		double coins = 0;
		for (Burn b : data.burns) {
			long time = Math.min(b.end, to) - Math.max(b.start, from);
			if (time > 0) {
				coins += b.coins * time / (b.end - b.start);
			}
		}
		return coins;
	}

	/** Days between these times that at least one slot was burning. */
	private double daysBurning(long from, long to) {
		long time = 0, counted = from; // everything before counted is in time
		for (Burn b : data.burns) {
			long start = Math.max(b.start, counted), end = Math.min(b.end, to);
			if (end > start) {
				time += end - start;
				counted = end;
			}
		}
		return (double) time / DAY;
	}

	private void save(long now) {
		sumUpOld(now - KEEP);
		try {
			SafeFiles.write(file, new Gson().toJson(data));
		} catch (IOException e) {
			logger.warn("Failed to save {}", file, e);
		}
	}

	private void sumUpOld(long cut) {
		for (Period p : new Period[]{data.session, data.total}) {
			if (p.from < cut) {
				p.coins += burnt(p.from, cut);
				p.days += daysBurning(p.from, cut);
				p.from = cut;
			}
		}
		data.burns.removeIf(b -> b.end <= cut);
	}
}
