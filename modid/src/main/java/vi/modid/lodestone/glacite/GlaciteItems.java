package vi.modid.lodestone.glacite;

import java.util.Map;
import java.util.Set;

/**
 * Display name -> Bazaar product id, ported from Lodestone Profit Tracker's
 * {@code ItemIdMapping} (every id below was verified live against the real Bazaar
 * product list there). Deliberately scoped to just what Glacite Tunnels tracks --
 * Crystal Hollows/Sludge Tracker and Crimson Isle were explicitly excluded from this PR.
 */
public final class GlaciteItems {
	public static final Set<String> SACK_ITEMS = Set.of(
			"Hard Stone", "Enchanted Hard Stone",
			"Mithril", "Enchanted Mithril",
			"Titanium", "Enchanted Titanium",
			"Glacite", "Enchanted Glacite",
			"Umber", "Enchanted Umber",
			"Tungsten", "Enchanted Tungsten",
			"Glossy Gemstone",
			"Rough Ruby Gemstone", "Rough Amber Gemstone", "Rough Jade Gemstone",
			"Rough Amethyst Gemstone", "Rough Sapphire Gemstone", "Rough Topaz Gemstone",
			"Rough Aquamarine Gemstone", "Rough Citrine Gemstone", "Rough Onyx Gemstone",
			"Rough Peridot Gemstone", "Rough Jasper Gemstone", "Rough Opal Gemstone",
			"Flawed Ruby Gemstone", "Flawed Amber Gemstone", "Flawed Jade Gemstone",
			"Flawed Amethyst Gemstone", "Flawed Sapphire Gemstone", "Flawed Topaz Gemstone",
			"Flawed Aquamarine Gemstone", "Flawed Citrine Gemstone", "Flawed Onyx Gemstone",
			"Flawed Peridot Gemstone", "Flawed Jasper Gemstone", "Flawed Opal Gemstone",
			"Fine Ruby Gemstone", "Fine Amber Gemstone", "Fine Jade Gemstone",
			"Fine Amethyst Gemstone", "Fine Sapphire Gemstone", "Fine Topaz Gemstone",
			"Fine Aquamarine Gemstone", "Fine Citrine Gemstone", "Fine Onyx Gemstone",
			"Fine Peridot Gemstone", "Fine Jasper Gemstone", "Fine Opal Gemstone",
			"Suspicious Scrap", "Refined Mineral");

	/** Corpse-loot-only items (not sack items), confirmed live against the Bazaar product list. */
	public static final Set<String> CORPSE_ONLY_ITEMS = Set.of(
			"Glacite Amalgamation", "Refined Tungsten", "Refined Umber",
			"Glacite Jewel", "Tungsten Plate", "Umber Plate", "Mithril Plate");

	private static final Map<String, String> BAZAAR_IDS = Map.ofEntries(
			Map.entry("Hard Stone", "HARD_STONE"),
			Map.entry("Enchanted Hard Stone", "ENCHANTED_HARD_STONE"),
			Map.entry("Mithril", "MITHRIL_ORE"),
			Map.entry("Enchanted Mithril", "ENCHANTED_MITHRIL"),
			Map.entry("Titanium", "TITANIUM_ORE"),
			Map.entry("Enchanted Titanium", "ENCHANTED_TITANIUM"),
			Map.entry("Glacite", "GLACITE"),
			Map.entry("Enchanted Glacite", "ENCHANTED_GLACITE"),
			Map.entry("Umber", "UMBER"),
			Map.entry("Enchanted Umber", "ENCHANTED_UMBER"),
			Map.entry("Tungsten", "TUNGSTEN"),
			Map.entry("Enchanted Tungsten", "ENCHANTED_TUNGSTEN"),
			Map.entry("Glossy Gemstone", "GLOSSY_GEMSTONE"),
			Map.entry("Suspicious Scrap", "SUSPICIOUS_SCRAP"),
			Map.entry("Refined Mineral", "REFINED_MINERAL"),
			Map.entry("Glacite Amalgamation", "GLACITE_AMALGAMATION"),
			Map.entry("Refined Tungsten", "REFINED_TUNGSTEN"),
			Map.entry("Refined Umber", "REFINED_UMBER"),
			Map.entry("Tungsten Key", "TUNGSTEN_KEY"),
			Map.entry("Umber Key", "UMBER_KEY"),
			Map.entry("Skeleton Key", "SKELETON_KEY"),
			Map.entry("Glacite Jewel", "GLACITE_JEWEL"),
			Map.entry("Tungsten Plate", "TUNGSTEN_PLATE"),
			Map.entry("Umber Plate", "UMBER_PLATE"),
			Map.entry("Mithril Plate", "MITHRIL_PLATE"),
			// other Frozen Corpse drops (not all of them are sold on the Bazaar)
			Map.entry("Refined Mithril", "REFINED_MITHRIL"),
			Map.entry("Refined Titanium", "REFINED_TITANIUM"),
			Map.entry("Bejeweled Handle", "BEJEWELED_HANDLE"),
			Map.entry("Enchanted Book (Ice Cold I)", "ENCHANTMENT_ICE_COLD_1"),
			Map.entry("Dwarven O's Metallic Minis", "DWARVEN_OS_METALLIC_MINIS"),
			Map.entry("Frozen Scute", "FROZEN_SCUTE"),
			Map.entry("Shattered Locket", "SHATTERED_PENDANT"),
			Map.entry("Caged Wisp", "CAGED_WISP"),
			Map.entry("Frostbitten Dye", "DYE_FROSTBITTEN"),
			Map.entry("Goblin Egg", "GOBLIN_EGG"),
			Map.entry("Green Goblin Egg", "GOBLIN_EGG_GREEN"),
			Map.entry("Blue Goblin Egg", "GOBLIN_EGG_BLUE"),
			Map.entry("Red Goblin Egg", "GOBLIN_EGG_RED"),
			Map.entry("Yellow Goblin Egg", "GOBLIN_EGG_YELLOW"));

	private static final String[] GEM_TYPES = {
			"Ruby", "Amber", "Jade", "Amethyst", "Sapphire", "Topaz",
			"Aquamarine", "Citrine", "Onyx", "Peridot", "Jasper", "Opal"};
	private static final String[] GEM_TIERS = {"Rough", "Flawed", "Fine", "Flawless"};

	private GlaciteItems() {
	}

	public static String bazaarId(String displayName) {
		String direct = BAZAAR_IDS.get(displayName);
		if (direct != null) {
			return direct;
		}
		for (String tier : GEM_TIERS) {
			for (String type : GEM_TYPES) {
				if (displayName.equals(tier + " " + type + " Gemstone")) {
					return tier.toUpperCase(java.util.Locale.ROOT) + "_" + type.toUpperCase(java.util.Locale.ROOT) + "_GEM";
				}
			}
		}
		return null;
	}
}
