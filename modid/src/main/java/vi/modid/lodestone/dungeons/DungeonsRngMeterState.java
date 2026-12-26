package vi.modid.lodestone.dungeons;

import vi.modid.core.Profiles;
import vi.modid.core.SafeFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.slf4j.Logger;

/**
 * Persisted per-floor Catacombs RNG Meter state, ported from Lodestone Profit Tracker.
 * Keyed by Hypixel's own selection-message floor code ("M3"/"F7"). {@link
 * Entry#anchorPercent}/{@link Entry#requiredScore} calibrate a real percentage from a
 * real menu read ({@link DungeonsRngMeterMenuScanner}) -- the one real anchor this
 * feature has, since no chat line ever exposes either number for Catacombs. Every run's
 * own weighted score since the last anchor is kept in {@link Entry#runDeltasSinceAnchor}
 * so a later drop detection (not ported in this first pass, see the Feature's class doc)
 * could replay forward to reconstruct exactly which run crossed the required threshold.
 *
 * <p><b>Known cut from the original</b>: the Daemon Shard "Pity" attribute multiplier
 * (the original looks up the player's tracked "Pity" shard level to scale each run's
 * score slightly faster) isn't ported -- this repo's own shard-tracking data model
 * (`hunting.ShardOwnership`) is different enough that wiring it in needs its own look,
 * not guessed at here. Every run is scored at its raw, un-boosted amount for now.
 */
public final class DungeonsRngMeterState {
	private static final Gson GSON = new Gson();

	private Path file;
	private Logger logger;
	private Map<String, Entry> entries = new LinkedHashMap<>();

	public void init(Logger logger) {
		this.logger = logger;
		Profiles.store(() -> {}, this::load); // saved on every change
	}

	private void load() {
		file = Profiles.file("skyhub_lodestone_dungeons_rng_meter.json");
		entries = new LinkedHashMap<>();
		Map<String, Entry> loaded = SafeFiles.readJson(file, GSON,
				new TypeToken<LinkedHashMap<String, Entry>>() {
				}.getType(), logger);
		if (loaded != null) {
			loaded.values().removeIf(java.util.Objects::isNull);
			for (Entry e : loaded.values()) if (e.runDeltasSinceAnchor == null) e.runDeltasSinceAnchor = new ArrayList<>();
			entries = loaded;
			entries.values().removeIf(java.util.Objects::isNull);
		}
	}

	private void save() {
		try {
			SafeFiles.write(file, GSON.toJson(entries));
		} catch (IOException e) {
			logger.warn("Failed to save dungeons RNG meter state", e);
		}
	}

	/** Whichever active floor was touched most recently (selected, menu read, or run) -- there's no real "deselect" signal, so every floor ever selected stays active forever. */
	public Map.Entry<String, Entry> mostRecentActiveFloor() {
		Map.Entry<String, Entry> best = null;
		long bestMillis = -1;
		for (Map.Entry<String, Entry> mapEntry : entries.entrySet()) {
			Entry entry = mapEntry.getValue();
			if (!entry.active) {
				continue;
			}
			long touched = Math.max(entry.lastRunAtMillis, Math.max(entry.selectedAtMillis, entry.anchorAtMillis));
			if (touched > bestMillis) {
				bestMillis = touched;
				best = mapEntry;
			}
		}
		return best;
	}

	public Map<String, Entry> all() {
		return entries;
	}

	public void onSelected(String floorLabel, String itemName) {
		Entry entry = entries.computeIfAbsent(floorLabel, k -> new Entry());
		entry.itemName = itemName;
		entry.active = true;
		entry.selectedAtMillis = System.currentTimeMillis();
		entry.accumulatedScore = 0;
		entry.runsSinceSelected = 0;
		entry.anchorPercent = null;
		entry.anchorStoredScore = null;
		entry.requiredScore = null;
		entry.runDeltasSinceAnchor.clear();
		save();
	}

	public void onMenuRead(String floorLabel, String itemName, double percent, long storedScore, long requiredScore) {
		Entry entry = entries.computeIfAbsent(floorLabel, k -> new Entry());
		entry.itemName = itemName;
		entry.active = true;
		entry.anchorPercent = percent;
		entry.anchorStoredScore = storedScore;
		entry.requiredScore = requiredScore;
		entry.anchorAtMillis = System.currentTimeMillis();
		entry.accumulatedScore = 0;
		entry.runsSinceSelected = 0;
		entry.runDeltasSinceAnchor.clear();
		save();
	}

	/** Null until a real menu read has anchored this floor at least once. */
	public Double estimatedPercent(String floorLabel) {
		Entry entry = entries.get(floorLabel);
		if (entry == null || entry.anchorPercent == null || entry.requiredScore == null || entry.requiredScore == 0) {
			return null;
		}
		return entry.anchorPercent + (entry.accumulatedScore / entry.requiredScore) * 100.0;
	}

	/** Grade is the plain text Hypixel shows in parens ("S+", "S", "A", etc.) -- only S/S+ actually fill the meter. */
	public void onRunCompleted(String floorLabel, long score, String grade) {
		Entry entry = entries.get(floorLabel);
		if (entry == null || !entry.active) {
			return;
		}
		double weight = switch (grade) {
			case "S+" -> 1.0;
			case "S" -> 0.7;
			default -> 0.0;
		};
		if (weight > 0) {
			double delta = score * weight;
			entry.accumulatedScore += delta;
			entry.runDeltasSinceAnchor.add(delta);
		}
		entry.runsSinceSelected++;
		entry.lastRunAtMillis = System.currentTimeMillis();
		save();
	}

	public static final class Entry {
		public String itemName;
		public boolean active;
		public long selectedAtMillis;
		public double accumulatedScore;
		public int runsSinceSelected;
		public Double anchorPercent;
		public Long anchorStoredScore;
		public Long requiredScore;
		public long anchorAtMillis;
		public long lastRunAtMillis;
		public List<Double> runDeltasSinceAnchor = new ArrayList<>();
	}
}
