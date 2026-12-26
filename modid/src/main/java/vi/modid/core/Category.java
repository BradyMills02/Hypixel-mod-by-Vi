package vi.modid.core;

import java.util.List;

/**
 * Sidebar tabs. To add a subcategory (e.g. under Events), just list it in the constructor,
 * then give features that subcategory name.
 */
public enum Category {
    GENERAL("Mod Settings"),
    FARMING("Farming"),
    FISHING("Fishing"),
    MINING("Mining"),
    FORAGING("Foraging"),
    ENCHANTING_ALCHEMY("Enchanting & Alchemy"),
    HUNTING("Hunting"),
    COMBAT("Combat", "Slayers", "Kuudra"),
    DUNGEONS("Dungeons", "Run", "Map", "Party", "Boss", "Loot"),
    PRIVATE_ISLAND("Private Island", "Minions"),
    RIFT("Rift"),
    EVENTS("Events", "Diana", "Chocolate Factory", "Calendar"),
    SOCIAL("Social", "Party", "Chat", "Waypoints"),
    ITEMS_PETS("Items & Pets"),
    MISC("Misc"),
    /** Filled by {@link DevCard} with every feature's debug settings. Features don't go here themselves. */
    DEV("Dev");

    private final String displayName;
    private final List<String> subcategories;

    Category(String displayName, String... subcategories) {
        this.displayName = displayName;
        this.subcategories = List.of(subcategories);
    }

    public String displayName() { return displayName; }
    public List<String> subcategories() { return subcategories; }
}
