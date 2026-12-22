package vi.modid.lodestone.attributes;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;

import vi.modid.hunting.ShardOwnership;

/**
 * Updates one specific attribute's progress the instant the player actually siphons a shard into
 * it, without needing to reopen the Attribute Menu -- ported 1:1 from Lodestone Profit Tracker.
 * Real chat message this matches:
 * <pre>
 * +19 Lotus Trophy Attribute (Level 6) - 2 more to upgrade!
 * </pre>
 * "+19" is the exact number of shards just consumed in that one click (a bulk "syphon all" can
 * consume many at once), "(Level 6)" is the new level just reached. Deliberately does not
 * recompute {@link AttributeShardProgress.Entry#remainingToMax} from a per-level formula -- the
 * real per-level cost varies slightly between individual attributes even at the same rarity/level,
 * so remainingToMax is just decremented by the exact amount spent instead.
 *
 * <p>Only updates an attribute already known from a prior {@link AttributeMenuScanner} scan
 * (matched by display name, the only identifying info this message gives) -- can't create a brand
 * new entry from this message alone.
 */
public final class AttributeSiphonTracker {
	private static final Pattern SIPHON_PATTERN = Pattern.compile("\\+([\\d,]+) (.+) Attribute \\(Level (\\d+)\\).*");

	private static String lastLine = "";
	private static long lastLineAt;

	private AttributeSiphonTracker() {
	}

	public static void register(Logger logger) {
		vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
			String line = message.getString().trim();
			Matcher matcher = SIPHON_PATTERN.matcher(line);
			if (!matcher.matches()) {
				// the max level wording is unconfirmed: keep near misses in the log
				if (line.startsWith("+") && line.contains(" Attribute")) {
					logger.info("[AttributeShards] unread siphon line: {}", line);
				}
				return;
			}

			// the same line twice within two seconds is one siphon reported twice
			long now = System.currentTimeMillis();
			if (line.equals(lastLine) && now - lastLineAt < 2000) {
				return;
			}
			lastLine = line;
			lastLineAt = now;

			long amount = Long.parseLong(matcher.group(1).replace(",", ""));
			String displayName = matcher.group(2);
			int newLevel = Integer.parseInt(matcher.group(3));

			AttributeShardProgress.Entry entry = findByDisplayName(displayName);
			if (entry == null) {
				logger.info("[AttributeShards] siphoned +{} for \"{}\" but no existing entry recorded yet -- open the Attribute Menu once to discover it first", amount, displayName);
				return;
			}

			entry.level = newLevel;
			entry.remainingToMax = newLevel >= 10 ? 0 : Math.max(0, entry.remainingToMax - amount);
			AttributeShardProgress.save();
			lowerBox(entry, amount);
			logger.info("[AttributeShards] {} siphoned +{} -> level {}, {} remaining to max", displayName, amount, newLevel, entry.remainingToMax);
		});
	}

	/** Syphoned shards leave the Hunting Box. */
	private static void lowerBox(AttributeShardProgress.Entry entry, long amount) {
		for (var e : AttributeShardProgress.all().entrySet()) {
			if (e.getValue() == entry && ShardOwnership.known(e.getKey())) {
				// raising the syphoned count without a box count takes the same amount out of the box
				ShardOwnership.set(e.getKey(), ShardOwnership.get(e.getKey()).syphoned + (int) amount, null);
				ShardOwnership.saveIfDirty();
			}
		}
	}

	private static AttributeShardProgress.Entry findByDisplayName(String displayName) {
		for (AttributeShardProgress.Entry entry : AttributeShardProgress.all().values()) {
			if (displayName.equals(entry.displayName)) {
				return entry;
			}
		}
		return null;
	}
}
