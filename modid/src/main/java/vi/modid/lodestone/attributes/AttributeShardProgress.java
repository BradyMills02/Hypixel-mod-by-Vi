package vi.modid.lodestone.attributes;

import vi.modid.core.Profiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.slf4j.Logger;

/**
 * Persisted siphon progress for every Hypixel Attribute, auto-discovered by scanning the
 * real Attribute Menu (see {@link AttributeMenuScanner}) -- ported 1:1 from Lodestone
 * Profit Tracker. No hardcoded "every shard in the game" list; entries only ever come
 * from actually opening that menu, keyed by the shard source's own stable ID (e.g. "C1",
 * "E39").
 *
 * <p><b>Total shards needed to max is determined by rarity</b>, confirmed against the
 * Hypixel wiki's per-level cost table. At level 0, "Syphon N shards to max!" already *is*
 * the full lifetime total -- the smaller "to level up"/"to unlock" number at any level is
 * always just the cost of the next single step, already counted inside "to max", not
 * additional on top of it.
 */
public final class AttributeShardProgress {
	private static final Gson GSON = new Gson();

	private static final Map<String, Long> RARITY_TOTALS = Map.of(
			"COMMON", 96L,
			"UNCOMMON", 64L,
			"RARE", 48L,
			"EPIC", 32L,
			"LEGENDARY", 24L);

	private static Path file;
	private static Logger logger;
	private static Map<String, Entry> entries = new LinkedHashMap<>();

	private AttributeShardProgress() {
	}

	public static void init(Logger log) {
		logger = log;
		Profiles.store(AttributeShardProgress::save, AttributeShardProgress::load);
	}

	private static void load() {
		file = Profiles.file("skyhub_lodestone_attribute_shards.json");
		entries = new LinkedHashMap<>();
		try {
			if (Files.exists(file)) {
				Map<String, Entry> loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
						new TypeToken<LinkedHashMap<String, Entry>>() {
						}.getType());
				if (loaded != null) {
					loaded.values().removeIf(java.util.Objects::isNull);
					entries = loaded;
				}
			}
		} catch (IOException | RuntimeException e) {
			logger.warn("Failed to load attribute shard progress, keeping a copy as .bad", e);
			try {
				Files.copy(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException copy) {
				logger.warn("Could not back up {}", file, copy);
			}
		}
	}

	public static void save() {
		try {
			// write beside the file, then swap, so a crash mid write cannot leave it half written
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(entries), StandardCharsets.UTF_8);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			logger.warn("Failed to save attribute shard progress", e);
		}
	}

	public static Map<String, Entry> all() {
		return entries;
	}

	/**
	 * Records/updates one attribute's current state from a real Attribute Menu scan.
	 * {@code atLevelZero} is true only when the attribute was observed still at level 0
	 * -- the one moment the true total is knowable directly, captured into {@link
	 * Entry#knownTotal} permanently the first time it happens and never recomputed
	 * afterward.
	 */
	public static boolean update(String id, String displayName, String category, String rarity,
			String sourceShardName, int level, Long toMax, boolean atLevelZero, String effect) {
		Entry entry = entries.computeIfAbsent(id, k -> new Entry());
		long remainingToMax;
		if (toMax != null) {
			remainingToMax = toMax;
		} else if (level >= 10) {
			remainingToMax = 0;
		} else if (entry.level == level && entry.remainingToMax > 0) {
			// no "to max" line below level 10 does not mean maxed: keep what we knew
			remainingToMax = entry.remainingToMax;
		} else {
			Long total = RARITY_TOTALS.get(rarity);
			remainingToMax = total == null ? 0
					: Math.max(1, total - vi.modid.hunting.ShardRarity.parse(rarity).shardsForLevel(level));
		}
		String text = effect.isEmpty() ? entry.effect : effect;
		if (displayName.equals(entry.displayName) && category.equals(entry.category) && rarity.equals(entry.rarity)
				&& sourceShardName.equals(entry.sourceShardName) && level == entry.level
				&& remainingToMax == entry.remainingToMax && java.util.Objects.equals(text, entry.effect)) {
			return false;
		}
		entry.displayName = displayName;
		entry.category = category;
		entry.rarity = rarity;
		entry.sourceShardName = sourceShardName;
		entry.level = level;
		entry.remainingToMax = remainingToMax;
		entry.effect = text;
		if (entry.knownTotal == null && atLevelZero && toMax != null) {
			entry.knownTotal = remainingToMax;
			logger.info("[AttributeShards] confirmed total for {} ({}): {} shards", displayName, id, entry.knownTotal);
		}
		return true;
	}

	public static final class Entry {
		public String displayName;
		public String category;
		public String rarity;
		public String sourceShardName;
		public int level;
		public long remainingToMax;
		public Long knownTotal;
		/** Effect lines from the Attribute Menu (value at the current level); null until scanned. */
		public String effect;

		/** A confirmed real catch at level 0 always wins; otherwise falls back to the rarity table. Null only for an unrecognized rarity string. */
		public Long totalForDisplay() {
			return knownTotal != null ? knownTotal : RARITY_TOTALS.get(rarity);
		}

		public Long siphonedSoFar() {
			Long total = totalForDisplay();
			return total != null ? total - remainingToMax : null;
		}
	}
}
