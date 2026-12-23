package vi.modid.lodestone.attributes;

import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.hunting.planner.PlayerStats;

/**
 * Auto-discovers Attribute siphon progress from the real Attribute Menu and shows it as
 * an extra tooltip line on shard items -- ported from Lodestone Profit Tracker. No
 * settings beyond enable/disable, which only controls the tooltip line: the menu scan, siphon
 * reading and stats also feed the Shard Planner, which is always on. All the real logic lives in {@link
 * AttributeShardProgress}/{@link AttributeMenuScanner}/{@link AttributeShardTooltip}.
 */
public class AttributeShardProgressFeature extends Feature {
	public static final Logger LOGGER = LoggerFactory.getLogger("skyhub-lodestone-attribute-shards");

	public AttributeShardProgressFeature() {
		super("attribute_shard_progress", "Attribute Shard Progress",
				"Hover any shard to see how many more it needs, once you have opened the Attribute Menu. Switching this "
						+ "off hides that line. Progress is still read and saved because the Shard Planner uses it. "
						+ "Ported from Lodestone Profit Tracker.",
				Category.HUNTING);
	}

	public void init(Path configDir) {
		AttributeShardProgress.load(configDir, LOGGER);
		// remembers Strength and Crit Damage for the Shard Planner while you play
		ClientTickEvents.END_CLIENT_TICK.register(PlayerStats::tick);
	}
}
