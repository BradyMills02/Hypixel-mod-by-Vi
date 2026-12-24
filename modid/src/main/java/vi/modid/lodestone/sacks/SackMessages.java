package vi.modid.lodestone.sacks;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import vi.modid.skyblock.Text;

/**
 * Ported from Lodestone Profit Tracker. Reads a "[Sacks] +X items" message's hover text
 * (use {@link Text#allHoverText} to get it -- same utility the existing Mining Profit
 * Tracker already uses, not a second copy of that extraction logic).
 *
 * <p><b>Two real double-counting bugs this covers, both confirmed from real captures on
 * the original project</b>:
 * <ul>
 * <li><b>Supercrafting</b>: "You Supercrafted Enchanted Hard Stone x36!" arrives *before*
 * the matching "[Sacks] +36 Enchanted Hard Stone" line, which would otherwise count
 * already-tracked raw material as freshly mined again once it's crafted up. See {@link
 * PendingCraftOffsets}.</li>
 * <li><b>Personal Compactors / gemstone tier-up</b>: confirmed via two real screenshots
 * that compacting a gemstone tier (e.g. 640 Flawed Citrine Gemstone -> 8 Fine Citrine
 * Gemstone, the real 80:1 ratio) arrives as a *separate* "[Sacks]" message for the removal
 * than the one reporting the addition -- same-message pairing alone isn't enough; this
 * uses the same {@link PendingCraftOffsets} mechanism, converting an 80:1 ratio.</li>
 * </ul>
 */
public final class SackMessages {
	private static final Pattern ADDED_LINE = Pattern.compile("^\\s*\\+\\s*([\\d,]+)\\s+(.+?)\\s*(?:\\(.*\\))?\\s*$");
	private static final Pattern REMOVED_LINE = Pattern.compile("^\\s*-\\s*([\\d,]+)\\s+(.+?)\\s*(?:\\(.*\\))?\\s*$");
	private static final Pattern SUPERCRAFT = Pattern.compile("^You Supercrafted (.+?)(?: x([\\d,]+))?!$"); // no "x1" when it is one
	private static final Pattern LEADING_NON_LETTER = Pattern.compile("^[^\\p{L}]+");
	private static final Pattern TRAILING_NON_LETTER = Pattern.compile("[^\\p{L}]+$");

	private static final int GEM_TIER_RATIO = 80;
	private static final Set<String> GEM_TYPES = Set.of(
			"Ruby", "Amber", "Jade", "Amethyst", "Sapphire", "Topaz",
			"Aquamarine", "Citrine", "Onyx", "Peridot", "Jasper", "Opal");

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

	/** Rough/Flawed/Fine gemstone -> the next tier's display name (80 of a tier = 1 of the next). Null for Flawless or a non-gem name. */
	public static String nextGemTierFor(String displayName) {
		String[] parts = displayName.split(" ", 2);
		if (parts.length != 2) {
			return null;
		}
		String tier = parts[0];
		String rest = parts[1];
		if (!rest.startsWith("Citrine") && !isKnownGem(rest)) {
			return null;
		}
		return switch (tier) {
			case "Rough" -> "Flawed " + rest;
			case "Flawed" -> "Fine " + rest;
			case "Fine" -> "Flawless " + rest;
			default -> null;
		};
	}

	private static boolean isKnownGem(String rest) {
		for (String type : GEM_TYPES) {
			if (rest.startsWith(type + " Gemstone")) {
				return true;
			}
		}
		return false;
	}

	public static int gemTierRatio() {
		return GEM_TIER_RATIO;
	}

	/** "Enchanted X" -> "X" (the raw item an enchanted form is made from), else null. Used for the same-message ore/enchanted compaction check. */
	public static String rawNameFor(String enchantedName) {
		return enchantedName.startsWith("Enchanted ") ? enchantedName.substring("Enchanted ".length()) : null;
	}

	/** Every name mentioned on a removed (-) line in this hover text, for the same-message skip check. */
	public static Set<String> removedItemNames(String hoverText) {
		Set<String> out = new HashSet<>();
		forEachRemovedItem(hoverText, (name, amount) -> out.add(name));
		return out;
	}

	/** Every name mentioned on an added (+) line in this hover text. */
	public static Set<String> addedItemNames(String hoverText) {
		Set<String> out = new HashSet<>();
		forEachAddedItem(hoverText, (name, amount) -> out.add(name));
		return out;
	}
}
