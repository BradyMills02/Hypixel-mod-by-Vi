package vi.modid.lodestone.attributes;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

/**
 * Auto-discovers every Attribute's current siphon progress by reading the real
 * Attribute Menu's own item tooltips whenever the player opens it -- ported 1:1 from
 * Lodestone Profit Tracker. No manual data entry; entries only ever come from actually
 * opening that menu.
 *
 * <p>Confirmed real tooltip shape per attribute slot:
 * <pre>
 * "Fog Elemental II"             -- display name + current level's roman numeral (omitted at level 0)
 * "Global"                       -- category
 * ...effect description lines (kept for the Shard Planner)...
 * "Source: Mist Shard (C2)"      -- shard name + stable ID, the persistence key
 * "Rarity: COMMON"
 * "Enabled: Yes"                 -- only present once unlocked (level &gt;= 1)
 * "Attribute Level: 2"           -- absent entirely at level 0 (see unlock line instead)
 * "Syphon 5 shards to level up!" -- absent once maxed
 * "Syphon 92 shards to max!"     -- remaining to level 10; "...more to max!" wording at level 0
 * </pre>
 * At level 0 the level line is replaced by {@code "Syphon 1 shard to unlock!"} -- combined
 * with the "more to max!" line, this is the one moment the true lifetime total is exactly
 * knowable (see {@link AttributeShardProgress}'s class doc).
 *
 * <p>Repeated-delayed-read: the screen-open event fires before the server's content
 * packet for that page arrives, and a player can page through fast enough that a single
 * delayed read isn't reliable either.
 */
public final class AttributeMenuScanner {
	private static final Pattern TITLE_PATTERN = Pattern.compile("\\(\\d+/\\d+\\) Attribute Menu");
	private static final Pattern SOURCE_PATTERN = Pattern.compile("Source: (.+) \\(([A-Z]\\d+)\\)");
	private static final Pattern RARITY_PATTERN = Pattern.compile("Rarity: (\\w+)");
	private static final Pattern LEVEL_PATTERN = Pattern.compile("Attribute Level: (\\d+)(?: \\(MAX!\\))?");
	private static final Pattern UNLOCK_PATTERN = Pattern.compile("Syphon ([\\d,]+) shards? to unlock!");
	private static final Pattern TO_MAX_PATTERN = Pattern.compile("Syphon ([\\d,]+) (?:shards? to max|more to max)!");
	private static final Pattern ROMAN_NUMERAL_SUFFIX = Pattern.compile("^(.*) (I{1,3}|IV|VI{0,3}|IX|X)$");

	private static final int REPEAT_TICKS = 10;
	private static final int REPEAT_COUNT = 6;

	private AttributeMenuScanner() {
	}

	public static void register(Logger logger) {
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}
			if (!TITLE_PATTERN.matcher(containerScreen.getTitle().getString()).matches()) {
				return;
			}
			scanAndRepeat(client, containerScreen, 0, logger);
		});
	}

	private static void scanAndRepeat(Minecraft client, AbstractContainerScreen<?> containerScreen, int repeatIndex, Logger logger) {
		scan(client, containerScreen, logger);
		if (repeatIndex >= REPEAT_COUNT) {
			return;
		}
		scheduleTicksLater(client, REPEAT_TICKS, () -> {
			if (client.gui.screen() != containerScreen) {
				return;
			}
			scanAndRepeat(client, containerScreen, repeatIndex + 1, logger);
		});
	}

	private static void scheduleTicksLater(Minecraft client, int ticksLeft, Runnable task) {
		client.schedule(() -> {
			if (ticksLeft > 0) {
				scheduleTicksLater(client, ticksLeft - 1, task);
			} else {
				task.run();
			}
		});
	}

	private static void scan(Minecraft client, AbstractContainerScreen<?> containerScreen, Logger logger) {
		Item.TooltipContext tooltipContext = client.level != null ? Item.TooltipContext.of(client.level) : Item.TooltipContext.EMPTY;
		boolean changed = false;
		for (Slot slot : containerScreen.getMenu().slots) {
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) {
				continue;
			}
			List<Component> tooltip = stack.getTooltipLines(tooltipContext, client.player, TooltipFlag.NORMAL);
			changed |= parseAttributeEntry(tooltip, logger);
		}
		if (changed) {
			AttributeShardProgress.save(); // once per scan, not once per item
		}
	}

	private static boolean parseAttributeEntry(List<Component> tooltip, Logger logger) {
		if (tooltip.isEmpty()) {
			return false;
		}

		String sourceShardName = null;
		String shardId = null;
		String rarity = null;
		Integer level = null;
		boolean atLevelZero = false;
		Long remainingToMax = null;
		StringBuilder effect = new StringBuilder();
		boolean inEffect = true;

		for (int i = 0; i < tooltip.size(); i++) {
			String text = tooltip.get(i).getString();

			Matcher sourceMatch = SOURCE_PATTERN.matcher(text);
			if (sourceMatch.matches()) {
				sourceShardName = sourceMatch.group(1);
				shardId = sourceMatch.group(2);
				inEffect = false;
				continue;
			}
			Matcher rarityMatch = RARITY_PATTERN.matcher(text);
			if (rarityMatch.matches()) {
				rarity = rarityMatch.group(1);
				continue;
			}
			Matcher levelMatch = LEVEL_PATTERN.matcher(text);
			if (levelMatch.matches()) {
				level = Integer.parseInt(levelMatch.group(1));
				continue;
			}
			Matcher unlockMatch = UNLOCK_PATTERN.matcher(text);
			if (unlockMatch.matches()) {
				atLevelZero = true;
				level = 0;
				continue;
			}
			Matcher toMaxMatch = TO_MAX_PATTERN.matcher(text);
			if (toMaxMatch.matches()) {
				remainingToMax = Long.parseLong(toMaxMatch.group(1).replace(",", ""));
				continue;
			}
			// the lines between the category and "Source:" describe the effect
			if (inEffect && i >= 2) {
				String clean = text.replaceAll("[^\\x20-\\x7e]", "").replaceAll(" {2,}", " ").trim();
				if (!clean.isEmpty()) {
					effect.append(effect.length() == 0 ? "" : " ").append(clean);
				}
			}
		}

		if (shardId == null || rarity == null || level == null) {
			return false;
		}

		String displayName = cleanDisplayName(tooltip.get(0).getString());
		String category = tooltip.size() > 1 ? tooltip.get(1).getString() : "";
		// if the "Source:" line was never seen we would have returned above, so the effect lines are complete
		boolean changed = AttributeShardProgress.update(shardId, displayName, category, rarity, sourceShardName, level,
				remainingToMax, atLevelZero, effect.toString());
		if (changed) {
			logger.info("[AttributeShards] {} ({}, {}): level {}, {} remaining to max", displayName, shardId, rarity,
					level, remainingToMax);
		}
		return changed;
	}

	/** Strips a trailing roman-numeral level suffix (e.g. "Fog Elemental II" -> "Fog Elemental"); absent at level 0. */
	private static String cleanDisplayName(String firstLine) {
		Matcher matcher = ROMAN_NUMERAL_SUFFIX.matcher(firstLine);
		return matcher.matches() ? matcher.group(1) : firstLine;
	}
}
