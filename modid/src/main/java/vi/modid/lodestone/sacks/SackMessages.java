package vi.modid.lodestone.sacks;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import vi.modid.skyblock.Text;

/**
 * Ported from Lodestone Profit Tracker. Reads a "[Sacks] +X items" message's hover text
 * (use {@link Text#allHoverText} to get it -- same utility the existing Mining Profit
 * Tracker already uses, not a second copy of that extraction logic).
 *
 * <p>What the lines mean (new, compacted, supercrafted, sold) is worked out by {@link SackLedger}.
 */
public final class SackMessages {
	/** Shown while a tracker waits: without this Hypixel setting no [Sacks] message is ever sent. */
	public static final List<String> SETTING_NEEDED = List.of("Sack Notifications must be on in", "SkyBlock's settings, under Chat Feedback");

	private static final Pattern ADDED_LINE = Pattern.compile("^\\s*\\+\\s*([\\d,]+)\\s+(.+?)\\s*(?:\\(.*\\))?\\s*$");
	private static final Pattern REMOVED_LINE = Pattern.compile("^\\s*-\\s*([\\d,]+)\\s+(.+?)\\s*(?:\\(.*\\))?\\s*$");
	private static final Pattern SUPERCRAFT = Pattern.compile("^You Supercrafted (.+?)(?: x([\\d,]+))?!$"); // no "x1" when it is one
	/** Items the Bazaar hands over: a filled buy order, an instant buy, or your own items back from a cancelled sell offer. */
	private static final List<Pattern> FROM_BAZAAR = List.of(
			Pattern.compile("^\\[Bazaar] Claimed ([\\d,]+)x (.+) worth [\\d,.]+[kMB]? coins bought for .+$"),
			Pattern.compile("^\\[Bazaar] Bought ([\\d,]+)x (.+) for [\\d,.]+[kMB]? coins!$"),
			Pattern.compile("^\\[Bazaar] Cancelled! Refunded ([\\d,]+)x (.+) from cancelling Sell Offer!$"));
	private static final Pattern LEADING_NON_LETTER = Pattern.compile("^[^\\p{L}]+");
	private static final Pattern TRAILING_NON_LETTER = Pattern.compile("[^\\p{L}]+$");

	private SackMessages() {
	}

	public static boolean isSacksMessage(String plainText) {
		return plainText != null && plainText.trim().startsWith("[Sacks]");
	}

	/** Strips a leading/trailing non-letter glyph (Hypixel decorates some lines with a rarity/separator icon) that plain trim() misses. */
	public static String normalizeName(String raw) {
		String s = LEADING_NON_LETTER.matcher(raw).replaceAll("");
		return TRAILING_NON_LETTER.matcher(s).replaceAll("").trim();
	}

	public static void forEachAddedItem(String hoverText, BiConsumer<String, Long> consumer) {
		for (String line : hoverText.split("\\R")) {
			Matcher m = ADDED_LINE.matcher(line);
			if (!m.matches()) {
				continue;
			}
			try {
				long amount = Long.parseLong(m.group(1).replace(",", ""));
				consumer.accept(normalizeName(m.group(2)), amount);
			} catch (NumberFormatException ignored) {
			}
		}
	}

	public static void forEachRemovedItem(String hoverText, BiConsumer<String, Long> consumer) {
		for (String line : hoverText.split("\\R")) {
			Matcher m = REMOVED_LINE.matcher(line);
			if (!m.matches()) {
				continue;
			}
			try {
				long amount = Long.parseLong(m.group(1).replace(",", ""));
				consumer.accept(normalizeName(m.group(2)), amount);
			} catch (NumberFormatException ignored) {
			}
		}
	}

	/** If this plain chat line says the Bazaar gave you items (which can go straight into your sacks), calls back with (displayName, amount). */
	public static void ifBazaarItems(String plainText, BiConsumer<String, Long> consumer) {
		String line = Text.strip(plainText);
		if (!line.startsWith("[Bazaar]")) {
			return;
		}
		for (Pattern p : FROM_BAZAAR) {
			Matcher m = p.matcher(line);
			if (m.matches()) {
				try {
					consumer.accept(normalizeName(m.group(2)), Long.parseLong(m.group(1).replace(",", "")));
				} catch (NumberFormatException ignored) {
				}
				return;
			}
		}
	}

	/** If this plain chat line is a Supercraft notification, calls back with (displayName, amount). */
	public static void ifSupercraftMessage(String plainText, BiConsumer<String, Long> consumer) {
		Matcher m = SUPERCRAFT.matcher(Text.strip(plainText));
		if (m.matches()) {
			try {
				consumer.accept(normalizeName(m.group(1)), m.group(2) == null ? 1 : Long.parseLong(m.group(2).replace(",", "")));
			} catch (NumberFormatException ignored) {
			}
		}
	}
}
