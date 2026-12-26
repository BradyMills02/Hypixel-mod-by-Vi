package vi.modid.lodestone;

import vi.modid.core.Profiles;
import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Generic per-item Session/Daily/Total profit tracker, persisted to one JSON file per SkyBlock profile.
 * Ported from Lodestone Profit Tracker's three-period design (ProfitSession/
 * DailyProfitTracker/TotalProfitTracker), consolidated into one reusable class instead of
 * three area-specific classes each, since every area needs the identical behavior:
 * Session (manual reset, persists across restarts), Daily (resets at local midnight),
 * Total (never resets) -- each with its own idle auto-pause so profit/hr doesn't inflate
 * from time spent away.
 */
public final class PeriodTracker {
	public enum Mode {SESSION, DAILY, TOTAL}

	private static final Gson GSON = new GsonBuilder().create();
	private static final long SAVE_EVERY_MS = 30_000;

	public static final class ItemCount {
		public double count;
		public long lastUpdatedAtMillis;
	}

	private static final class Period {
		Map<String, ItemCount> items = new LinkedHashMap<>();
		long periodStartMillis;
		long lastActivityMillis;
		long pausedAccumulatedMillis;
	}

	private static final class Data {
		Period session = new Period();
		Period daily = new Period();
		Period total = new Period();
		String dailyDate = "";
		long savedAtMillis; // 0 in older files, which were written at every item

		Period[] all() {
			return new Period[]{session, daily, total};
		}
	}

	private final String name;
	private Path file;
	private final Logger logger;
	private Data data = new Data();
	private boolean dirty;
	private long lastSave;

	/** name: the file, listed in {@link Profiles}. */
	public PeriodTracker(String name, Logger logger) {
		this.name = name;
		this.logger = logger;
		Profiles.store(this::saveOnExit, this::load);
		// straight from the network thread: the game drops tasks that are still waiting for its own when you leave a server
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> saveOnExit());
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> saveOnExit());
	}

	private synchronized void load() {
		file = Profiles.file(name);
		data = new Data();
		dirty = false;
		Data loaded = SafeFiles.readJson(file, GSON, Data.class, logger);
		if (loaded != null) {
			if (usable(loaded.session) && usable(loaded.daily) && usable(loaded.total)) {
				data = loaded;
			} else {
				logger.warn("Damaged {}, keeping a copy as .bad", file);
				SafeFiles.backUp(file, logger);
			}
		}
		long now = System.currentTimeMillis();
		skipClosedTime(now);
		if (data.session.periodStartMillis == 0) {
			data.session.periodStartMillis = now;
		}
		if (data.total.periodStartMillis == 0) {
			data.total.periodStartMillis = now;
		}
		checkDailyRollover(now);
	}

	/** The clocks carry on where they stood when the game was closed. */
	private void skipClosedTime(long now) {
		long closedAt = data.savedAtMillis;
		if (closedAt == 0) {
			for (Period p : data.all()) {
				closedAt = Math.max(closedAt, p.lastActivityMillis);
			}
		}
		for (Period p : data.all()) {
			if (p.lastActivityMillis > 0 && now > closedAt) {
				p.periodStartMillis += now - closedAt;
				p.lastActivityMillis += now - closedAt;
			}
		}
	}

	private static boolean usable(Period p) {
		return p != null && p.items != null && !p.items.containsValue(null);
	}

	public synchronized void save() {
		dirty = false;
		lastSave = System.currentTimeMillis();
		data.savedAtMillis = lastSave;
		try {
			SafeFiles.write(file, GSON.toJson(data));
		} catch (IOException e) {
			logger.warn("Failed to save {}", file, e);
		}
	}

	/** Even with nothing new, so the time the clocks stopped is known. */
	private synchronized void saveOnExit() {
		if (dirty || data.session.lastActivityMillis > 0 || data.daily.lastActivityMillis > 0 || data.total.lastActivityMillis > 0) {
			save();
		}
	}

	private void checkDailyRollover(long now) {
		String today = LocalDate.now().toString();
		if (!today.equals(data.dailyDate)) {
			data.dailyDate = today;
			data.daily = freshPeriod();
		}
	}

	/** Call every tick so a daily rollover happens even with no new activity, and new items reach the disk now and then. */
	public synchronized void tick() {
		long now = System.currentTimeMillis();
		checkDailyRollover(now);
		if (dirty && now - lastSave >= SAVE_EVERY_MS) {
			save();
		}
	}

	/** Something new arrived that is counted in another file of the same tracker: keeps this clock in step. */
	public synchronized void touch(long idleAfterMs) {
		long now = System.currentTimeMillis();
		checkDailyRollover(now);
		for (Period p : data.all()) {
			clock(p, now, idleAfterMs);
		}
		dirty = true;
	}

	private static void clock(Period p, long now, long idleAfterMs) {
		if (p.lastActivityMillis > 0 && idleAfterMs > 0 && now - p.lastActivityMillis > idleAfterMs) {
			p.pausedAccumulatedMillis += now - p.lastActivityMillis;
		}
		if (p.lastActivityMillis == 0) {
			// the clock starts at the first item, not at launch or reset
			p.periodStartMillis = now;
			p.pausedAccumulatedMillis = 0;
		}
		p.lastActivityMillis = now;
	}

	public synchronized void addDelta(String name, double amount, long idleAfterMs) {
		long now = System.currentTimeMillis();
		checkDailyRollover(now);
		for (Period p : data.all()) {
			clock(p, now, idleAfterMs);
			ItemCount ic = p.items.computeIfAbsent(name, k -> new ItemCount());
			ic.count = Math.max(0, ic.count + amount);
			ic.lastUpdatedAtMillis = now;
		}
		dirty = true;
	}

	public Map<String, ItemCount> items(Mode mode) {
		return period(mode).items;
	}

	public long activeMs(Mode mode, long idleAfterMs) {
		Period p = period(mode);
		if (p.lastActivityMillis == 0) {
			return 0;
		}
		long now = System.currentTimeMillis();
		long raw = now - p.periodStartMillis - p.pausedAccumulatedMillis;
		if (idleAfterMs > 0 && now - p.lastActivityMillis > idleAfterMs) {
			raw -= now - p.lastActivityMillis;
		}
		return Math.max(0, raw);
	}

	public boolean isPaused(Mode mode, long idleAfterMs) {
		Period p = period(mode);
		return idleAfterMs > 0 && p.lastActivityMillis > 0 && System.currentTimeMillis() - p.lastActivityMillis > idleAfterMs;
	}

	public synchronized void reset(Mode mode) {
		switch (mode) {
			case SESSION -> data.session = freshPeriod();
			case DAILY -> data.daily = freshPeriod();
			case TOTAL -> data.total = freshPeriod();
		}
		save();
	}

	private Period freshPeriod() {
		Period p = new Period();
		p.periodStartMillis = System.currentTimeMillis();
		return p;
	}

	private Period period(Mode mode) {
		return switch (mode) {
			case SESSION -> data.session;
			case DAILY -> data.daily;
			case TOTAL -> data.total;
		};
	}
}
