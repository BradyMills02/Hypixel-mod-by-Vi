package vi.modid.lodestone.sacks;

import java.util.HashMap;
import java.util.Map;

/**
 * What an item is made of: the raw item at the bottom, and how many of those one is worth. "Enchanted Coal" is
 * (Coal, 160). Two items with the same raw item turn into each other when compacted or crafted.
 */
record ItemForm(String raw, long units) {
	private static final Map<String, Long> GEM_TIERS = Map.of("Rough", 1L, "Flawed", 80L, "Fine", 6_400L, "Flawless", 512_000L);

	/** How many raw items make one enchanted one, where it is not 160. */
	private static final Map<String, Long> PER_ENCHANTED = Map.of("Hard Stone", 576L, "Poppy", 576L, "Egg", 144L,
			"Ink Sac", 80L, "Prismarine Shard", 80L, "Prismarine Crystals", 80L, "Ender Pearl", 20L, "Ghast Tear", 5L);

	/** Items whose name does not follow "Enchanted X" (one step up) or "Enchanted X Block" (two steps up). */
	private static final Map<String, ItemForm> ODD_NAMES = new HashMap<>();

	static {
		odd(9, "Packed Ice", "Ice");
		odd(25_600, "Enchanted Packed Ice", "Ice", "Enchanted Glowstone", "Glowstone", "Enchanted Quartz Block", "Nether Quartz",
				"Enchanted Clay", "Clay", "Enchanted Slime Block", "Slimeball", "Whipped Magma Cream", "Magma Cream",
				"Enchanted Blaze Rod", "Blaze Rod", "Condensed Lily Pad", "Lily Pad", "Enchanted Wet Sponge", "Sponge",
				"Figstone", "Fig Log", "Mangcore", "Mangrove Log", "Helixis", "Helix Log", "Veilshroom Bunch", "Ruby Veilshroom",
				"Enchanted Golden Carrot", "Carrot", "Enchanted Baked Potato", "Potato", "Polished Pumpkin", "Pumpkin",
				"Enchanted Melon", "Melon Slice", "Enchanted Cookie", "Cocoa Beans", "Enchanted Cactus", "Cactus",
				"Enchanted Sugar Cane", "Sugar Cane", "Mutant Nether Wart", "Nether Wart", "Enchanted Hay Bale", "Wheat",
				"Box of Seeds", "Seeds", "Compacted Sunflower", "Sunflower", "Compacted Moonflower", "Moonflower",
				"Compacted Wild Rose", "Wild Rose");
		odd(160, "Enchanted Blaze Powder", "Blaze Rod", "Enchanted Cactus Green", "Cactus", "Enchanted Sugar", "Sugar Cane",
				"Enchanted Snow Block", "Snow", "Enchanted Rabbit Foot", "Rabbit's Foot", "Enchanted Wool", "White Wool",
				"Stuffed Chili Pepper", "Chili Pepper", "Hunk of Blue Ice", "Hunk of Ice", "Soulflow", "Soulflow");
		odd(1, "Raw Soulflow", "Soulflow");
		odd(60, "Enchanted Bread", "Wheat");
		odd(331_776, "Concentrated Stone", "Hard Stone");
		odd(20_736, "Super Enchanted Egg", "Egg");
		odd(12_800, "Enchanted Ink Puddle", "Ink Sac");
		odd(1_600, "Absolute Ender Pearl", "Ender Pearl");
		odd(125, "Silver Fang", "Ghast Tear");
		odd(80, "Silver Magmafish", "Magmafish", "Silver Lotus", "Lotus");
		odd(6_400, "Gold Magmafish", "Magmafish", "Gold Lotus", "Lotus");
		odd(128_000, "Diamond Magmafish", "Magmafish");
	}

	private static void odd(long units, String... namesAndRaws) {
		for (int i = 0; i < namesAndRaws.length; i += 2) {
			ODD_NAMES.put(namesAndRaws[i], new ItemForm(namesAndRaws[i + 1], units));
		}
	}

	static ItemForm of(String name) {
		ItemForm odd = ODD_NAMES.get(name);
		if (odd != null) {
			return odd;
		}
		String[] gem = name.split(" ", 2);
		if (name.endsWith(" Gemstone") && GEM_TIERS.containsKey(gem[0])) {
			return new ItemForm(gem[1], GEM_TIERS.get(gem[0]));
		}
		boolean enchanted = name.startsWith("Enchanted ");
		String base = enchanted ? name.substring("Enchanted ".length()) : name;
		boolean twoSteps = enchanted && (base.endsWith(" Block") || base.endsWith(" Cube") || base.startsWith("Cooked "));
		// "Iron Ingot", "Enchanted Iron Ingot" and "Enchanted Iron Block" are all Iron
		base = base.replaceFirst(" (Block|Cube)$", "").replaceFirst(" (Ingot|Dust|Lazuli|Ball)$", "").replaceFirst("^(Raw|Cooked) ", "");
		long step = PER_ENCHANTED.getOrDefault(base, 160L);
		return new ItemForm(base, twoSteps ? step * 160 : enchanted ? step : 1);
	}

	boolean isMadeFrom(ItemForm lower) {
		return raw.equals(lower.raw) && units > lower.units;
	}
}
