package vi.modid.lodestone.attributes;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;

import vi.modid.core.Feature;

/**
 * Appends a "Siphoned: X/Total (Y more to max)" line to the tooltip of any item whose own
 * tooltip reveals a recognized attribute shard ID -- ported 1:1 from Lodestone Profit
 * Tracker. Hypixel's own tooltip only ever shows shards *remaining*, never a cumulative
 * total; this is the whole value of {@link AttributeShardProgress}'s tracking.
 *
 * <p>Works on both tooltip shapes: an Attribute Menu icon ("Source: Grove Shard (C1)")
 * and a raw Hunting Box/inventory shard item ("COMMON WATER SHARD (ID C5)") -- whichever
 * one actually has a matching line gets the extra tooltip line, regardless of which
 * screen it's hovered in. Nothing is appended for a shard ID never recorded yet (the
 * player hasn't opened the Attribute Menu since installing, or that attribute hasn't
 * appeared on a page they've viewed) -- no guessing.
 */
public final class AttributeShardTooltip {
	private static final Pattern SOURCE_ID = Pattern.compile("Source: .+ \\(([A-Z]\\d+)\\)");
	private static final Pattern RAW_SHARD_ID = Pattern.compile(".*SHARD \\(ID ([A-Z]\\d+)\\).*");

	private AttributeShardTooltip() {
	}

	public static void register(Feature feature) {
		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (!feature.isEnabled()) {
				return;
			}
			String id = findShardId(lines);
			if (id == null) {
				return;
			}
			AttributeShardProgress.Entry entry = AttributeShardProgress.all().get(id);
			if (entry == null) {
				return;
			}

			Long siphoned = entry.siphonedSoFar();
			String text = siphoned != null
					? "Siphoned: " + siphoned + "/" + entry.totalForDisplay() + " (" + entry.remainingToMax + " more to max)"
					: "Siphoned: level " + entry.level + ", " + entry.remainingToMax + " more to max";
			lines.add(Component.literal(text).withStyle(ChatFormatting.DARK_PURPLE));
		});
	}

	private static String findShardId(List<Component> lines) {
		for (Component line : lines) {
			String text = line.getString();

			Matcher sourceMatch = SOURCE_ID.matcher(text);
			if (sourceMatch.matches()) {
				return sourceMatch.group(1);
			}
			Matcher rawMatch = RAW_SHARD_ID.matcher(text);
			if (rawMatch.matches()) {
				return rawMatch.group(1);
			}
		}
		return null;
	}
}
